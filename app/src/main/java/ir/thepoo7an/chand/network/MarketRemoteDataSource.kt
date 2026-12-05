package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import kotlin.math.abs

class MarketRemoteDataSource(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /**
     * Provider cooldown bookkeeping. The app's refresh pipeline passes [ProviderHealth.registry]; a
     * standalone transport (tests, one-off probes) leaves it `null` and is never suppressed by a cooldown
     * that another part of the process recorded.
     */
    private val health: ProviderHealthRegistry? = null,
    private val bitpinApi: BitpinMarketService = BitpinMarketService(client, health = health),
    private val wallexApi: WallexMarketService = WallexMarketService(client, health = health),
    private val nobitexApi: NobitexMarketService = NobitexMarketService(client, health = health),
    private val tgjuApi: TgjuMarketService = TgjuMarketService(client, health = health),
    /** How long one live refresh may wait before it publishes what it already has. */
    private val liveBudget: LiveFetchBudget = LiveFetchBudget(),
    /** Remembers sparklines, daily tables and FX rates between refreshes (see [LiveExtrasMemo]). */
    private val extrasMemo: LiveExtrasMemo = LiveExtrasMemo()
) : MarketDataSource {

    private val liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
    private val assetHistoryDeduplicator = InFlightRequestDeduplicator<String, AssetHistoryResult>()

    private val tgjuSlugs = TgjuMarketService.DEFAULT_SLUGS

    private fun effectiveTgjuSlugs(): Map<String, String> {
        val cfg = LiveConfigRegistry.currentConfig()
        val map = tgjuSlugs.toMutableMap()
        cfg.assetOverrides.forEach { ov ->
            if (!ov.tgjuKey.isNullOrBlank()) map[ov.id] = ov.tgjuKey
        }
        cfg.extraAssets.forEach { extra ->
            if (!extra.tgjuKey.isNullOrBlank()) map[extra.id] = extra.tgjuKey
        }
        return map
    }

    private fun isAssetDisabled(id: String, cfg: ir.thepoo7an.chand.model.RemoteAppConfig): Boolean {
        if (id == "USD") return false
        if (id in cfg.disabledAssetIds) return true
        return cfg.assetOverrides.firstOrNull { it.id == id }?.enabled == false
    }

    private fun applyAssetOverride(
        asset: MarketAsset,
        cfg: ir.thepoo7an.chand.model.RemoteAppConfig
    ): MarketAsset {
        val ov = cfg.assetOverrides.firstOrNull { it.id == asset.id } ?: return asset
        return asset.copy(
            symbol = ov.symbol ?: asset.symbol,
            nameFa = ov.nameFa ?: asset.nameFa,
            nameEn = ov.nameEn ?: asset.nameEn,
            badgeText = ov.badgeText ?: asset.badgeText,
            accentHex = ov.accentHex ?: asset.accentHex
        )
    }

    override suspend fun fetchLiveMarket(
        lastKnownUsdToman: Double?,
        cachedAssetsById: Map<String, MarketAsset>
    ): RemoteFetchResult = withContext(Dispatchers.IO) {
        val liveConfig = LiveConfigRegistry.currentConfig()
        val dedupeKey = "${lastKnownUsdToman ?: "none"}|${cachedAssetsById.size}|cfg${liveConfig.configVersion}"
        liveMarketDeduplicator.execute(dedupeKey) {
            try {
                coroutineScope {
                    val nowMillis = System.currentTimeMillis()
                    val startedNanos = System.nanoTime()
                    val quotesDeadlineNanos = startedNanos + liveBudget.quotesMillis * 1_000_000L
                    val extrasDeadlineNanos = startedNanos + liveBudget.extrasMillis * 1_000_000L
                    val nowSec = nowMillis / 1000L
                    val from24hSec = nowSec - 24L * 3600L

                val effectiveFiats = buildList {
                    MarketPriceMapper.SUPPORTED_FIATS.forEach { spec ->
                        if (!isAssetDisabled(spec.id, liveConfig)) {
                            val ov = liveConfig.assetOverrides.firstOrNull { it.id == spec.id }
                            add(
                                spec.copy(
                                    symbol = ov?.symbol ?: spec.symbol,
                                    nameFa = ov?.nameFa ?: spec.nameFa,
                                    nameEn = ov?.nameEn ?: spec.nameEn,
                                    badge = ov?.badgeText ?: spec.badge,
                                    accentHex = ov?.accentHex ?: spec.accentHex,
                                    tgjuKey = ov?.tgjuKey ?: spec.tgjuKey,
                                    fxCode = ov?.fxCode ?: spec.fxCode
                                )
                            )
                        }
                    }
                    liveConfig.extraAssets
                        .filter { it.category == AssetCategory.FIAT && !isAssetDisabled(it.id, liveConfig) }
                        .forEach { extra ->
                            if (none { it.id == extra.id }) {
                                add(
                                    MarketPriceMapper.FiatSpec(
                                        id = extra.id,
                                        symbol = extra.symbol,
                                        nameFa = extra.nameFa,
                                        nameEn = extra.nameEn,
                                        badge = extra.badgeText,
                                        accentHex = extra.accentHex,
                                        tgjuKey = extra.tgjuKey ?: "",
                                        fxCode = extra.fxCode ?: extra.symbol
                                    )
                                )
                            }
                        }
                }

                val effectiveCryptos = buildList {
                    MarketPriceMapper.SUPPORTED_CRYPTOS.forEach { spec ->
                        if (!isAssetDisabled(spec.id, liveConfig)) {
                            val ov = liveConfig.assetOverrides.firstOrNull { it.id == spec.id }
                            add(
                                spec.copy(
                                    nameFa = ov?.nameFa ?: spec.nameFa,
                                    nameEn = ov?.nameEn ?: spec.nameEn,
                                    badge = ov?.badgeText ?: spec.badge,
                                    accentHex = ov?.accentHex ?: spec.accentHex
                                )
                            )
                        }
                    }
                    liveConfig.extraAssets
                        .filter { it.category == AssetCategory.CRYPTO && !isAssetDisabled(it.id, liveConfig) }
                        .forEach { extra ->
                            if (none { it.id == extra.id }) {
                                add(
                                    MarketPriceMapper.CryptoSpec(
                                        id = extra.id,
                                        nameFa = extra.nameFa,
                                        nameEn = extra.nameEn,
                                        badge = extra.badgeText,
                                        accentHex = extra.accentHex
                                    )
                                )
                            }
                        }
                }

                // Iranian sources only (TGJU, Wallex, Bitpin, Nobitex): every price, change, sparkline and
                // cross-check comes from them. No foreign rate host is contacted.
                val tgjuDeferred = asyncWithinBudget { fetchTgjuQuotes(nowMillis) }
                val wallexDeferred = asyncWithinBudget { fetchWallexQuotes(nowMillis) }
                val bitpinDeferred = asyncWithinBudget { fetchBitpinQuotes(nowMillis) }
                // Nobitex USDT/Toman comes from the `usdt-rls` row of the one /market/stats call (its `latest` is
                // the same last trade the order book reports). The separate /v3/orderbook/USDTIRT call is gone:
                // it doubled the Nobitex requests per refresh, and Nobitex answers the USDTIRT order book and
                // UDF history with a 403 to non-Iranian IPs (verified 2026-12-04 while BTCIRT/ETHIRT and
                // /market/stats answered 200), which put the whole Nobitex provider - stats included - into the
                // 30-minute block.
                val nobitexStatsDeferred = asyncWithinBudget { nobitexApi.fetchMarketStats() }
                // Slow-moving inputs are remembered between refreshes (LiveExtrasMemo): a 15-30 s foreground
                // refresh then waits only for the quotes. An empty answer never replaces the last good series.
                val memoPrefix = "cfg${liveConfig.configVersion}|"
                val usdtSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-USDT",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("USDTTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { fetchNobitexUdf("USDTIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                    }
                }
                val btcSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-BTC",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("BTCTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { fetchNobitexUdf("BTCIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                    }
                }
                val ethSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-ETH",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("ETHTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { fetchNobitexUdf("ETHIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                    }
                }
                val tgjuUsdRecentDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}table-price_dollar_rl",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchTgjuTablePoints("price_dollar_rl", 7, AssetCategory.FIAT, TimeRange.D7)
                    }
                }
                val tgjuGoldRecentDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}table-geram18",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchTgjuTablePoints("geram18", 3, AssetCategory.GOLD, TimeRange.D7)
                    }
                }

                // Prices first: every quote source gets until the quotes deadline, and the sparkline/history
                // requests until the (later) extras deadline. A source still running then is cancelled and this
                // refresh publishes without it, exactly as if it had failed - so one slow or retrying endpoint
                // can no longer hold every new price back for tens of seconds.
                val tgjuAjax = tgjuDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "TGJU quotes")
                val wallex = wallexDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Wallex quotes")
                val bitpin = bitpinDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Bitpin quotes")
                val nobitexStats = nobitexStatsDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Nobitex stats")
                val nobitexUsdt: Pair<Double, Long>? = nobitexUsdtFromStats(nobitexStats)
                val usdtSpark = usdtSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "USDT sparkline").map { it.priceToman }
                val btcSpark = btcSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "BTC sparkline").map { it.priceToman }
                val ethSpark = ethSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "ETH sparkline").map { it.priceToman }
                val tgjuUsdRecent = tgjuUsdRecentDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "TGJU dollar table")
                val tgjuGoldRecent = tgjuGoldRecentDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "TGJU gold table")

                // Secondary TGJU fallback if ajax.json fails but summary-table-data responds
                val tgju = if (tgjuAjax.isNotEmpty()) {
                    tgjuAjax
                } else if (tgjuUsdRecent.isNotEmpty()) {
                    val lastPoint = tgjuUsdRecent.last()
                    val lastPrice = lastPoint.priceToman
                    val prevPrice = tgjuUsdRecent.getOrNull(tgjuUsdRecent.lastIndex - 1)?.priceToman ?: lastPrice
                    val diff = lastPrice - prevPrice
                    val pct = if (prevPrice > 0.0) (diff / prevPrice) * 100.0 else 0.0
                    mapOf(
                        "price_dollar_rl" to MarketPriceMapper.TgjuQuote(
                            priceToman = lastPrice,
                            openToman = prevPrice,
                            highToman = null,
                            lowToman = null,
                            changeToman = diff,
                            changePct = pct,
                            timestampMillis = lastPoint.timestampSec * 1000L
                        )
                    )
                } else {
                    emptyMap()
                }

                // Brent comes from TGJU's ajax.json (no extra request); it is the only oil source.
                val oilBatch = OilApiService.withTgjuBrent(OilApiService.EMPTY_BATCH, tgju)

                val activeSources = mutableListOf<String>()
                if (tgju.isNotEmpty()) activeSources.add("TGJU")
                if (wallex.isNotEmpty()) activeSources.add("Wallex")
                if (bitpin.isNotEmpty()) activeSources.add("Bitpin")
                if (nobitexUsdt != null || nobitexStats.isNotEmpty()) activeSources.add("Nobitex")
                if (oilBatch.quotesByProvider.isNotEmpty()) {
                    activeSources.addAll(oilBatch.quotesByProvider.keys.filterNot { it in activeSources })
                }

                if (activeSources.isEmpty()) {
                    return@coroutineScope RemoteFetchResult(
                        assets = emptyList(),
                        fetchedAtMillis = nowMillis,
                        sourceSummary = "",
                        freshness = DataFreshness.UNAVAILABLE,
                        rateBasis = TomanRateBasis.OFFLINE_REFERENCE
                    )
                }

                val tgjuFailed = tgju.isEmpty()
                val wallexFailed = wallex.isEmpty()
                val bitpinFailed = bitpin.isEmpty()
                val nobitexFailed = nobitexUsdt == null
                val nobitexStatsFailed = nobitexStats.isEmpty()

                val fetchDoneMillis = System.currentTimeMillis()
                val usdQuote = tgju["price_dollar_rl"]
                val tgjuUsdFallbackDelta = computeRecentTableDelta(
                    tgjuUsdRecent,
                    usdQuote?.priceToman ?: lastKnownUsdToman ?: MarketPriceMapper.DEFAULT_OFFLINE_USD_TOMAN
                )
                val cachedUsdTs = cachedAssetsById["USD"]
                    ?.let { it.sourceTimestampMillis.takeIf { ts -> ts > 0L } ?: it.updatedAtMillis }
                    ?: 0L

                val resolvedUsd = MarketPriceMapper.resolveFreeMarketUsd(
                    tgjuUsdQuote = usdQuote,
                    wallexUsdt = wallex["USDT"],
                    bitpinUsdt = bitpin["USDT"],
                    nobitexUsdtToman = nobitexUsdt?.first,
                    usdtSpark = usdtSpark,
                    tgjuTableFallbackDelta = tgjuUsdFallbackDelta,
                    lastKnownUsdToman = lastKnownUsdToman,
                    nowMillis = fetchDoneMillis,
                    nobitexTimestampMillis = nobitexUsdt?.second ?: 0L,
                    cachedUsdTimestampMillis = cachedUsdTs,
                    tgjuFailed = tgjuFailed,
                    wallexFailed = wallexFailed,
                    bitpinFailed = bitpinFailed,
                    nobitexFailed = nobitexFailed
                )

                val usdToman = resolvedUsd.usdToman
                val usdtToman = resolvedUsd.usdtToman
                val usdChangePct = resolvedUsd.usdChangePct
                val usdChangeToman = resolvedUsd.usdChangeToman
                val usdtChangePct = resolvedUsd.usdtChangePct

                // The dollar row never borrows the USDT curve: its sparkline is filled from the dollar's own
                // recorded observations (see PriceSampleStore) after this refresh.
                val usdRealSpark = emptyList<Double>()

                val assets = mutableListOf<MarketAsset>()

                val cachedUsdFetchMillis = cachedAssetsById["USD"]
                    ?.let { it.fetchedAtMillis.takeIf { ts -> ts > 0L } ?: it.updatedAtMillis }
                    ?: 0L
                val usdEffectiveFetchMillis = when (resolvedUsd.rateBasis) {
                    TomanRateBasis.CACHED_USD_ANCHOR -> cachedUsdFetchMillis
                    TomanRateBasis.OFFLINE_REFERENCE -> 0L
                    else -> fetchDoneMillis
                }

                assets.add(
                    MarketAsset(
                        id = "USD",
                        symbol = "USD",
                        nameFa = "دلار آمریکا",
                        nameEn = "US Dollar",
                        category = AssetCategory.FIAT,
                        badgeText = "🇺🇸",
                        accentHex = 0xFF10B981,
                        priceToman = usdToman,
                        priceUsd = 1.0,
                        change24hPercent = usdChangePct,
                        change24hToman = usdChangeToman,
                        high24hToman = usdQuote?.highToman?.takeIf { it > 0.0 }?.let { maxOf(it, usdToman) },
                        low24hToman = usdQuote?.lowToman?.takeIf { it > 0.0 }?.let { minOf(it, usdToman) },
                        sparkline = usdRealSpark,
                        sourceLabel = resolvedUsd.usdSourceLabel,
                        updatedAtMillis = usdEffectiveFetchMillis,
                        freshness = resolvedUsd.usdFreshness,
                        sourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
                        fetchedAtMillis = usdEffectiveFetchMillis,
                        disputed = resolvedUsd.usdDisputed,
                        singleSource = resolvedUsd.usdSingleSource,
                        isCalculatedPrice = resolvedUsd.usdIsCalculated,
                        candidates = resolvedUsd.usdCandidates
                    )
                )

                effectiveFiats.forEach { spec ->
                    val mapped = MarketPriceMapper.mapFiatAsset(
                        spec = spec,
                        usdToman = usdToman,
                        tgjuQuote = spec.tgjuKey.takeIf { it.isNotBlank() }?.let { tgju[it] },
                        nowMillis = fetchDoneMillis
                    ) ?: cachedAssetsById[spec.id]
                        // No TGJU quote this refresh: keep the last real price, marked CACHED.
                        ?.takeIf { it.category == AssetCategory.FIAT && it.priceToman > 0.0 && it.freshness != DataFreshness.UNAVAILABLE }
                        ?.copy(freshness = DataFreshness.CACHED)
                    mapped?.let { assets.add(it) }
                }

                val goldToken = resolveGoldTokenQuote(nobitexStats, bitpin)
                val mappedGolds = MarketPriceMapper.mapGoldAssets(
                    tgju = tgju,
                    usdToman = usdToman,
                    usdChangePct = usdChangePct,
                    usdBasisFreshness = resolvedUsd.usdFreshness,
                    usdSourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
                    paxgQuote = goldToken.first,
                    tgjuGoldRecent = tgjuGoldRecent,
                    cachedAssetsById = cachedAssetsById,
                    nowMillis = fetchDoneMillis,
                    computeTableDelta = ::computeRecentTableDelta,
                    tgjuFailed = tgjuFailed,
                    paxgSourceName = goldToken.second
                ).filterNot { isAssetDisabled(it.id, liveConfig) }
                    .map { applyAssetOverride(it, liveConfig) }
                assets.addAll(mappedGolds)

                // Support any dynamic extra Gold assets from remote config referencing TGJU
                liveConfig.extraAssets
                    .filter { it.category == AssetCategory.GOLD && !isAssetDisabled(it.id, liveConfig) && assets.none { existing -> existing.id == it.id } }
                    .forEach { extra ->
                        val q = extra.tgjuKey?.let { tgju[it] }
                        if (q != null && q.priceToman > 0.0) {
                            val ts = q.timestampMillis.coerceAtLeast(0L)
                            assets.add(
                                MarketAsset(
                                    id = extra.id,
                                    symbol = extra.symbol,
                                    nameFa = extra.nameFa,
                                    nameEn = extra.nameEn,
                                    category = AssetCategory.GOLD,
                                    badgeText = extra.badgeText,
                                    accentHex = extra.accentHex,
                                    priceToman = q.priceToman,
                                    priceUsd = if (usdToman > 0.0) q.priceToman / usdToman else null,
                                    change24hPercent = q.changePct,
                                    change24hToman = q.changeToman,
                                    high24hToman = q.highToman,
                                    low24hToman = q.lowToman,
                                    sparkline = emptyList(),
                                    sourceLabel = "TGJU",
                                    updatedAtMillis = fetchDoneMillis,
                                    freshness = MarketPriceMapper.deriveFreshness(
                                        category = AssetCategory.GOLD,
                                        fetchedThisRefresh = true,
                                        hasUsableValue = true,
                                        isCachedSource = false,
                                        sourceTimestampMillis = ts,
                                        nowMillis = fetchDoneMillis
                                    ),
                                    sourceTimestampMillis = ts,
                                    fetchedAtMillis = fetchDoneMillis,
                                    singleSource = true,
                                    isCalculatedPrice = false,
                                    candidates = listOf(
                                        SourceCandidateRecord(
                                            sourceName = "TGJU",
                                            priceToman = q.priceToman,
                                            rawPrice = q.priceToman,
                                            sourceTimestampMillis = ts,
                                            fetchedAtMillis = fetchDoneMillis,
                                            isPrimary = true,
                                            status = CandidateStatus.INCLUDED,
                                            exclusionReason = null
                                        )
                                    )
                                )
                            )
                        }
                    }

                // Each exchange's own USDT/Toman, only for the last-resort ASSET/TMN ÷ USDT/TMN dollar price.
                val usdtTomanBySource = buildMap {
                    wallex["USDT"]?.priceToman?.let { put("Wallex", it) }
                    bitpin["USDT"]?.priceToman?.let { put("Bitpin", it) }
                    (nobitexStats["USDT"]?.priceToman ?: nobitexUsdt?.first)?.let { put("Nobitex", it) }
                }
                val failedCryptoSources = buildList {
                    if (wallexFailed) add("Wallex")
                    if (bitpinFailed) add("Bitpin")
                    if (nobitexStatsFailed) add("Nobitex")
                }

                effectiveCryptos.forEach { spec ->
                    val sparkInput = when (spec.id) {
                        "USDT" -> usdtSpark
                        "BTC" -> btcSpark
                        "ETH" -> ethSpark
                        else -> emptyList()
                    }
                    val mapped = MarketPriceMapper.mapCryptoAsset(
                        spec = spec,
                        usdtToman = usdtToman,
                        usdtChangePct = usdtChangePct,
                        wallex = wallex[spec.id],
                        bitpin = bitpin[spec.id],
                        nobitexUsdtToman = nobitexUsdt?.first,
                        sparkInput = sparkInput,
                        nowMillis = fetchDoneMillis,
                        usdtBasisFreshness = resolvedUsd.usdtFreshness,
                        usdtSourceTimestampMillis = resolvedUsd.usdtSourceTimestampMillis,
                        nobitexTimestampMillis = nobitexUsdt?.second ?: 0L,
                        wallexFailed = wallexFailed,
                        bitpinFailed = bitpinFailed,
                        nobitexFailed = nobitexFailed,
                        usdtBasisSourceLabel = resolvedUsd.usdtSourceLabel,
                        usdtBasisIsCalculated = resolvedUsd.usdtIsCalculated,
                        usdtBasisCandidates = resolvedUsd.usdtCandidates,
                        nobitex = nobitexStats[spec.id],
                        nobitexStatsFailed = nobitexStatsFailed,
                        usdtTomanBySource = usdtTomanBySource
                    ) ?: CryptoPriceMapper.unavailableCryptoAsset(
                        // No Iranian exchange priced this asset this refresh: keep the row as cached /
                        // unavailable instead of letting it vanish from the list.
                        spec = spec,
                        cached = cachedAssetsById[spec.id],
                        nowMillis = fetchDoneMillis,
                        failedSources = failedCryptoSources
                    )
                    assets.add(mapped)
                }

                val effectiveOilSpecs = MarketPriceMapper.SUPPORTED_OILS
                    .filterNot { isAssetDisabled(it.id, liveConfig) }
                if (effectiveOilSpecs.isNotEmpty()) {
                    val mappedOils = MarketPriceMapper.mapOilAssets(
                        specs = effectiveOilSpecs,
                        batch = oilBatch,
                        usdToman = usdToman,
                        usdBasisFreshness = resolvedUsd.usdFreshness,
                        cachedAssetsById = cachedAssetsById,
                        nowMillis = fetchDoneMillis
                    ).map { applyAssetOverride(it, liveConfig) }
                    assets.addAll(mappedOils)
                }

                val resultFreshness = when {
                    assets.any { it.freshness == DataFreshness.LIVE } -> DataFreshness.LIVE
                    assets.any { it.freshness == DataFreshness.DELAYED } -> DataFreshness.DELAYED
                    resolvedUsd.rateBasis == TomanRateBasis.OFFLINE_REFERENCE -> DataFreshness.UNAVAILABLE
                    resolvedUsd.rateBasis == TomanRateBasis.CACHED_USD_ANCHOR -> DataFreshness.CACHED
                    assets.any { it.freshness == DataFreshness.CACHED } -> DataFreshness.CACHED
                    else -> DataFreshness.UNAVAILABLE
                }

                RemoteFetchResult(
                    assets = assets,
                    fetchedAtMillis = fetchDoneMillis,
                    sourceSummary = "${resolvedUsd.rateBasis.labelEn} • ${activeSources.joinToString(" • ")}",
                    freshness = resultFreshness,
                    rateBasis = resolvedUsd.rateBasis
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.e("Live market aggregation failed; returning an empty snapshot", t)
            RemoteFetchResult(
                assets = emptyList(),
                fetchedAtMillis = System.currentTimeMillis(),
                sourceSummary = "",
                freshness = DataFreshness.UNAVAILABLE,
                rateBasis = TomanRateBasis.OFFLINE_REFERENCE
            )
        }
        }
    }

    /**
     * The value of this request if it finishes by [deadlineNanos] (a [System.nanoTime] instant); otherwise
     * the request is cancelled and [fallback] - the same "nothing from this source" value a failure gives -
     * is used. A request that already finished is always used, even past the deadline. A provider request cut
     * short this way is recorded as [ProviderFailureKind.TIMEOUT].
     */
    private suspend fun <T> BudgetedCall<T>.awaitBy(deadlineNanos: Long, fallback: T, what: String): T {
        if (deferred.isCompleted) return deferred.await()
        val remainingMillis = (deadlineNanos - System.nanoTime()) / 1_000_000L
        val finished = if (remainingMillis > 0L) withTimeoutOrNull(remainingMillis) { Finished(deferred.await()) } else null
        if (finished != null) return finished.value
        // Marks the source's token first, so its in-flight provider requests record TIMEOUT (see
        // NetworkConfig.executeGetWithRetry); the refresh does not wait for them to unwind.
        cancelForBudget()
        AppLog.w("Live refresh: $what missed its ${liveBudget.quotesMillis}/${liveBudget.extrasMillis} ms budget; publishing without it")
        return fallback
    }

    /** Distinguishes "finished with null" from "timed out" for nullable results. */
    private class Finished<T>(val value: T)

    /**
     * Real price history from Iranian sources only, never invented:
     * - Currencies, gold and coins: TGJU. 24H = today's intraday ticks (`today-table-data`) at the times TGJU
     *   recorded them; 7D/1M/1Y = TGJU's daily table (closes, with the days' real highs/lows).
     * - Gold ounce (`XAU_OZ`, shown in Toman): TGJU `ons` (USD) times TGJU's dollar at the same time - the same
     *   way its live price is computed.
     * - Brent: TGJU `oil_brent` in USD per barrel.
     * - Crypto: Wallex UDF candles in Toman, else Nobitex. Each close is stamped at its bar's close time.
     * The asset's latest price is appended only when it is a real observation with its own source time, newer
     * than the last point. A series with too few points is returned as it is; the repository adds the
     * device's own recorded observations for 24H.
     */
    override suspend fun fetchAssetHistory(
        asset: MarketAsset,
        range: TimeRange
    ): AssetHistoryResult = withContext(Dispatchers.IO) {
        val dedupeKey = "${asset.id}|${range.name}"
        assetHistoryDeduplicator.execute(dedupeKey) {
            try {
                val nowMillis = System.currentTimeMillis()
                when {
                    asset.category == AssetCategory.OIL -> oilHistory(asset, range, nowMillis)
                    asset.category == AssetCategory.CRYPTO -> cryptoHistory(asset, range, nowMillis)
                    asset.id == "XAU_OZ" -> ounceHistory(asset, range, nowMillis)
                    asset.category == AssetCategory.GOLD || asset.category == AssetCategory.FIAT -> {
                        val slug = effectiveTgjuSlugs()[asset.id]
                        if (slug == null) emptyHistory() else tgjuHistory(asset, slug, range, nowMillis)
                    }
                    else -> emptyHistory()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLog.e("Asset history fetch failed for ${asset.id} (${range.name})", t)
                emptyHistory()
            }
        }
    }

    private fun emptyHistory() = AssetHistoryResult(points = emptyList(), sourceLabel = "", isRealData = false)

    /** TGJU history of one slug (currencies, gold, coins); see [fetchAssetHistory]. */
    private suspend fun tgjuHistory(
        asset: MarketAsset,
        slug: String,
        range: TimeRange,
        nowMillis: Long
    ): AssetHistoryResult {
        val nowSec = nowMillis / 1000L
        val latest = latestTgjuObservation(asset)
        if (range == TimeRange.H24) {
            val ticks = sessionTicks(slug, latest, nowMillis)
            val windowed = ticks.filter { it.timestampSec >= nowSec - range.lookbackSeconds }
            val points = appendObservation(windowed, latest)
            return AssetHistoryResult(points = points, sourceLabel = "TGJU", isRealData = points.isNotEmpty())
        }
        val series = tgjuApi.fetchTableSeries(slug, tgjuLengthFor(range), asset.category, range)
        if (series.points.isEmpty()) return emptyHistory()
        val points = appendObservation(series.points, latest, minGapSec = 3_600L)
        val appended = if (points.size > series.points.size) points.last().priceToman else null
        return AssetHistoryResult(
            points = points,
            sourceLabel = "TGJU",
            isRealData = true,
            dailyPoints = true,
            rangeHigh = listOfNotNull(series.highestHigh, appended).maxOrNull(),
            rangeLow = listOfNotNull(series.lowestLow, appended).minOrNull()
        )
    }

    /** Brent (USD per barrel) from TGJU `oil_brent`. */
    private suspend fun oilHistory(asset: MarketAsset, range: TimeRange, nowMillis: Long): AssetHistoryResult {
        if (asset.id !in OilApiService.TGJU_OIL_ASSET_IDS) return emptyHistory()
        val nowSec = nowMillis / 1000L
        val latest = latestTgjuObservation(asset, valueOf = { it.priceUsd })
        if (range == TimeRange.H24) {
            val ticks = sessionTicks(OilApiService.TGJU_BRENT_SLUG, latest, nowMillis)
            val points = appendObservation(ticks.filter { it.timestampSec >= nowSec - range.lookbackSeconds }, latest)
            return AssetHistoryResult(points = points, sourceLabel = "TGJU", isRealData = points.isNotEmpty())
        }
        val series = tgjuApi.fetchTableSeries(OilApiService.TGJU_BRENT_SLUG, tgjuLengthFor(range), AssetCategory.OIL, range)
        if (series.points.isEmpty()) return emptyHistory()
        return AssetHistoryResult(
            points = appendObservation(series.points, latest, minGapSec = 3_600L),
            sourceLabel = "TGJU",
            isRealData = true,
            dailyPoints = true,
            rangeHigh = series.highestHigh,
            rangeLow = series.lowestLow
        )
    }

    /**
     * The ounce in Toman: each TGJU `ons` point (USD) times the TGJU dollar in effect at that time (the last
     * dollar observation at or before it). Daily ranges join the two daily tables on the same date.
     */
    private suspend fun ounceHistory(asset: MarketAsset, range: TimeRange, nowMillis: Long) = coroutineScope {
        val nowSec = nowMillis / 1000L
        val onsSlug = effectiveTgjuSlugs()[asset.id] ?: "ons"
        if (range == TimeRange.H24) {
            val onsLatest = asset.candidates.firstOrNull { it.sourceName == "TGJU" && (it.rawPrice ?: 0.0) > 0.0 }
            val onsObservation = onsLatest?.let { rec ->
                val ts = rec.sourceTimestampMillis / 1000L
                if (ts > 0L) AssetHistoryPoint(ts, rec.rawPrice!!) else null
            }
            val onsDeferred = async { sessionTicks(onsSlug, onsObservation, nowMillis) }
            val usdTicksDeferred = async { tgjuApi.fetchTodayTicks("price_dollar_rl", nowMillis) }
            val usdDailyDeferred = async { tgjuApi.fetchTablePoints("price_dollar_rl", 7, AssetCategory.FIAT, TimeRange.D7) }
            val ons = onsDeferred.await().filter { it.timestampSec >= nowSec - range.lookbackSeconds }
            val usd = (usdDailyDeferred.await() + usdTicksDeferred.await()).sortedBy { it.timestampSec }
            val points = ons.mapNotNull { pt ->
                val usdAt = usd.lastOrNull { it.timestampSec <= pt.timestampSec }?.priceToman ?: return@mapNotNull null
                AssetHistoryPoint(pt.timestampSec, pt.priceToman * usdAt)
            }
            return@coroutineScope AssetHistoryResult(points = points, sourceLabel = "TGJU ons × USD", isRealData = points.isNotEmpty())
        }
        val length = tgjuLengthFor(range)
        val onsDeferred = async { tgjuApi.fetchTableSeries(onsSlug, length, AssetCategory.GOLD, range) }
        val usdDeferred = async { tgjuApi.fetchTablePoints("price_dollar_rl", length, AssetCategory.FIAT, range) }
        val ons = onsDeferred.await()
        val usdByTs = usdDeferred.await().associate { it.timestampSec to it.priceToman }
        val points = ons.points.mapNotNull { pt -> usdByTs[pt.timestampSec]?.let { AssetHistoryPoint(pt.timestampSec, pt.priceToman * it) } }
        if (points.isEmpty()) return@coroutineScope emptyHistory()
        AssetHistoryResult(points = points, sourceLabel = "TGJU ons × USD", isRealData = true, dailyPoints = true)
    }

    /** Crypto candles in Toman: Wallex, else Nobitex (Iranian exchanges only). */
    private suspend fun cryptoHistory(asset: MarketAsset, range: TimeRange, nowMillis: Long) = coroutineScope {
        val nowSec = nowMillis / 1000L
        val fromSec = nowSec - range.lookbackSeconds
        val wallexDeferred = async { wallexApi.fetchUdfSeries("${asset.symbol}TMN", range, fromSec, nowSec, asset.category) }
        val nobitexDeferred = async { nobitexApi.fetchUdfSeries("${asset.symbol}IRT", range, fromSec, nowSec, asset.category) }
        val wallex = wallexDeferred.await()
        val (series, label) = if (wallex.points.size >= 2) {
            nobitexDeferred.cancel()
            wallex to "Wallex"
        } else {
            nobitexDeferred.await() to "Nobitex"
        }
        if (series.points.isEmpty()) return@coroutineScope emptyHistory()
        AssetHistoryResult(
            points = series.points,
            sourceLabel = label,
            isRealData = true,
            dailyPoints = range == TimeRange.M1 || range == TimeRange.Y1,
            rangeHigh = series.highestHigh,
            rangeLow = series.lowestLow
        )
    }

    /**
     * The latest TGJU observation of [asset] as a chart point: TGJU's price with TGJU's own time. `null` when
     * the price did not come from TGJU this refresh or its time is unknown (a date-only weekend row).
     */
    private fun latestTgjuObservation(
        asset: MarketAsset,
        valueOf: (MarketAsset) -> Double? = { it.priceToman }
    ): AssetHistoryPoint? {
        if (asset.freshness == DataFreshness.UNAVAILABLE || asset.servedFromCacheAtMillis > 0L) return null
        val primary = asset.candidates.firstOrNull { it.isPrimary && it.status == ir.thepoo7an.chand.model.CandidateStatus.INCLUDED }
        if (primary != null && !primary.sourceName.equals("TGJU", ignoreCase = true)) return null
        val tsSec = asset.sourceTimestampMillis / 1000L
        val value = valueOf(asset)?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return if (tsSec > 0L) AssetHistoryPoint(tsSec, value) else null
    }

    /**
     * TGJU's intraday ticks for [slug], dated on the trading day they belong to. The rows carry only a clock
     * time; they are taken as today's unless the asset's latest TGJU observation is from an earlier day, and
     * they are dropped when the newest tick does not match that observation's price (then their date cannot
     * be known). Nothing is shifted, interpolated or guessed.
     */
    private suspend fun sessionTicks(
        slug: String,
        latest: AssetHistoryPoint?,
        nowMillis: Long
    ): List<AssetHistoryPoint> {
        val ticks = tgjuApi.fetchTodayTicks(slug, nowMillis)
        if (ticks.isEmpty()) return ticks
        val newest = ticks.last()
        if (latest == null) return ticks
        val diffPct = abs(newest.priceToman - latest.priceToman) / latest.priceToman * 100.0
        if (diffPct > TICK_MATCH_TOLERANCE_PCT) {
            AppLog.w("TGJU $slug intraday ticks do not end at the current quote; not drawn (date unknown)")
            return emptyList()
        }
        // The newest tick is the current quote; when that quote is from an earlier day the ticks are that day's.
        val shiftSec = sessionShiftSec(newest.timestampSec, latest.timestampSec)
        return if (shiftSec == 0L) ticks else ticks.map { it.copy(timestampSec = it.timestampSec - shiftSec) }
    }

    /**
     * Whole days between the date the ticks were stamped with (today) and the date of the matching quote:
     * the clock times are kept and only the calendar day is corrected. 0 when the quote is from today.
     */
    private fun sessionShiftSec(newestTickSec: Long, quoteSec: Long): Long {
        if (quoteSec <= 0L || quoteSec >= newestTickSec - 60L) return 0L
        val days = (newestTickSec - quoteSec + 60L) / 86_400L
        return days * 86_400L
    }

    /** [points] plus [observation] when that observation is newer than the last point by [minGapSec]. */
    private fun appendObservation(
        points: List<AssetHistoryPoint>,
        observation: AssetHistoryPoint?,
        minGapSec: Long = 1L
    ): List<AssetHistoryPoint> {
        if (observation == null) return points
        val lastTs = points.lastOrNull()?.timestampSec ?: 0L
        return if (observation.timestampSec >= lastTs + minGapSec) points + observation else points
    }

    private fun tgjuLengthFor(range: TimeRange): Int = TgjuMarketService.tableLengthFor(range)

    private suspend fun fetchTgjuQuotes(nowMillis: Long): Map<String, MarketPriceMapper.TgjuQuote> =
        tgjuApi.fetchQuotes(nowMillis)

    private suspend fun fetchTgjuTablePoints(
        slug: String,
        length: Int,
        category: AssetCategory = AssetCategory.FIAT,
        range: TimeRange = TimeRange.M1,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> = tgjuApi.fetchTablePoints(
        slug = slug,
        length = length,
        category = category,
        range = range,
        spikeThresholdPct = spikeThresholdPct
    )

    private suspend fun fetchWallexQuotes(nowMillis: Long): Map<String, ExchangeQuote> =
        wallexApi.fetchQuotes(nowMillis)

    private suspend fun fetchWallexUdfHistory(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> = wallexApi.fetchUdfHistory(
        symbol = symbol,
        range = range,
        fromSec = fromSec,
        toSec = toSec,
        category = category,
        spikeThresholdPct = spikeThresholdPct
    )

    private suspend fun fetchBitpinQuotes(nowMillis: Long): Map<String, ExchangeQuote> =
        bitpinApi.fetchQuotes(nowMillis)

    /**
     * The gold-token quote that corroborates TGJU's ounce, with its attribution: the first of Bitpin `PAXG`,
     * Nobitex `PAXG`, Bitpin `XAUT`, Nobitex `XAUT` (Iranian exchanges) with a USDT price in the plausible ounce
     * range. A quote is reduced to its USDT side so no Toman-side change can leak into the gold change.
     */
    private fun resolveGoldTokenQuote(
        nobitexStats: Map<String, ExchangeQuote>,
        bitpin: Map<String, ExchangeQuote>
    ): Pair<ExchangeQuote?, String> {
        val domestic = listOf(
            Triple("PAXG", "Bitpin", bitpin["PAXG"]),
            Triple("PAXG", "Nobitex", nobitexStats["PAXG"]),
            Triple("XAUT", "Bitpin", bitpin["XAUT"]),
            Triple("XAUT", "Nobitex", nobitexStats["XAUT"])
        )
        for ((token, exchange, candidate) in domestic) {
            val quote = candidate ?: continue
            val usd = quote.priceUsd?.takeIf { it.isFinite() && it in 1000.0..10_000.0 } ?: continue
            return ExchangeQuote(
                priceToman = null,
                priceUsd = usd,
                changePct = quote.usdChangePct ?: Double.NaN,
                highUsd = quote.highUsd,
                lowUsd = quote.lowUsd,
                timestampMillis = quote.timestampMillis,
                usdChangePct = quote.usdChangePct
            ) to GoldPriceMapper.domesticTokenSourceName(token, exchange)
        }
        return null to ""
    }


    private suspend fun fetchNobitexUdf(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> = nobitexApi.fetchUdfHistory(
        symbol = symbol,
        range = range,
        fromSec = fromSec,
        toSec = toSec,
        category = category,
        spikeThresholdPct = spikeThresholdPct
    )

    private fun computeRecentTableDelta(
        points: List<AssetHistoryPoint>,
        currentPrice: Double
    ): Pair<Double, Double>? {
        if (points.size < 2 || currentPrice <= 0.0) return null
        val prev = points[points.lastIndex - 1].priceToman
        val last = points.last().priceToman
        if (prev <= 0.0 || last <= 0.0) return null
        val ratio = currentPrice / last
        val normalizedPrev = if (ratio in 0.85..1.15) prev else return null
        val diff = currentPrice - normalizedPrev
        val pct = (diff / normalizedPrev) * 100.0
        return diff to pct
    }

    companion object {
        /** Largest gap (percent) between TGJU's newest intraday tick and its current quote for the ticks to be dated. */
        const val TICK_MATCH_TOLERANCE_PCT = 1.0

        /** Delegating shim; the parser lives in [TgjuMarketService.parseQuotesPayload]. */
        internal fun parseTgjuQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Map<String, MarketPriceMapper.TgjuQuote> = TgjuMarketService.parseQuotesPayload(raw, nowMillis)

        internal fun parseTgjuTimestampMillis(raw: String?): Long? =
            ProviderParsing.parseTgjuTimestampMillis(raw)

        /** Delegating shim; the rule lives in [TgjuMarketService.tableScaleForSlug]. */
        internal fun tgjuTableScaleForSlug(slug: String): Double = TgjuMarketService.tableScaleForSlug(slug)

        /** Delegating shim; the parser lives in [TgjuMarketService.parseTablePayload]. */
        internal fun parseTgjuTablePayload(
            raw: String,
            slug: String = "",
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = TgjuMarketService.parseTablePayload(raw, slug, spikeThresholdPct)

        private fun parseQuoteTimestampMillis(vararg objects: JSONObject?): Long =
            ProviderParsing.parseQuoteTimestampMillis(*objects)

        internal fun parseNumeric(raw: String?): Double? = ProviderParsing.parseNumeric(raw)

        /**
         * Nobitex's USDT/Toman `(priceToman, observedAtMillis)` from its `/market/stats` quotes: the `usdt-rls`
         * row (Rial / 10), stamped with the stats response time. `null` when the row is missing or not a price.
         */
        internal fun nobitexUsdtFromStats(stats: Map<String, ExchangeQuote>): Pair<Double, Long>? {
            val usdt = stats["USDT"] ?: return null
            val toman = usdt.priceToman?.takeIf { it.isFinite() && it > 0.0 } ?: return null
            return toman to usdt.timestampMillis.coerceAtLeast(0L)
        }
    }
}

/**
 * Time limits of one live refresh, measured from its start. Quote sources get [quotesMillis]; sparkline and
 * history requests get [extrasMillis]. A single FAST_QUOTE attempt times out at 9 s, so 12 s still allows one
 * quick retry after a fast failure while cutting the 2 x 9 s + backoff worst case; history requests used to
 * be able to run 3 x 15 s and serial spark fallbacks twice that.
 */
data class LiveFetchBudget(
    val quotesMillis: Long = DEFAULT_QUOTES_MILLIS,
    val extrasMillis: Long = DEFAULT_EXTRAS_MILLIS
) {
    init {
        require(quotesMillis > 0L && extrasMillis >= quotesMillis) { "extras budget must not end before quotes" }
    }

    companion object {
        const val DEFAULT_QUOTES_MILLIS = 12_000L
        const val DEFAULT_EXTRAS_MILLIS = 15_000L
    }
}

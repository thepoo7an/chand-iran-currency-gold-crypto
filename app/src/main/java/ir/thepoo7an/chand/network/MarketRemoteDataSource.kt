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
    private val financialApi: FinancialApiService = FinancialApiService(client),
    private val oilApi: OilApiService = OilApiService(client, health = health),
    private val bitpinApi: BitpinMarketService = BitpinMarketService(client, health = health),
    private val wallexApi: WallexMarketService = WallexMarketService(client, health = health),
    private val nobitexApi: NobitexMarketService = NobitexMarketService(client, health = health),
    private val binanceApi: BinanceMarketService = BinanceMarketService(client, health = health),
    private val coinGeckoApi: CoinGeckoMarketService = CoinGeckoMarketService(client, health = health),
    private val tgjuApi: TgjuMarketService = TgjuMarketService(client, health = health),
    /** How long one live refresh may wait before it publishes what it already has. */
    private val liveBudget: LiveFetchBudget = LiveFetchBudget(),
    /** Remembers sparklines, daily tables and FX rates between refreshes (see [LiveExtrasMemo]). */
    private val extrasMemo: LiveExtrasMemo = LiveExtrasMemo()
) : MarketDataSource {

    private val liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
    private val assetHistoryDeduplicator = InFlightRequestDeduplicator<String, AssetHistoryResult>()
    private val usdHistoryDeduplicator = InFlightRequestDeduplicator<String, Pair<List<AssetHistoryPoint>, String>>()

    private val tgjuSlugs = TgjuMarketService.DEFAULT_SLUGS

    private val coinGeckoIds = CoinGeckoMarketService.DEFAULT_COIN_IDS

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

    private fun effectiveCoinGeckoIds(): Map<String, String> {
        val cfg = LiveConfigRegistry.currentConfig()
        val map = coinGeckoIds.toMutableMap()
        cfg.assetOverrides.forEach { ov ->
            if (!ov.coinGeckoId.isNullOrBlank()) map[ov.id] = ov.coinGeckoId
        }
        cfg.extraAssets.forEach { extra ->
            if (!extra.coinGeckoId.isNullOrBlank()) map[extra.id] = extra.coinGeckoId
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

                val extraBinanceSymbols = effectiveCryptos
                    .filter { it.id != "USDT" }
                    .map { "${it.id}USDT" }

                // Iran first: the Iranian sources start first and are what the refresh waits for. The foreign
                // ones run alongside, but once the Iranian prices are in they only get a short grace
                // (LiveFetchBudget.foreignGraceMillis) - a filtered host must not hold the screen back.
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
                val binanceDeferred = asyncWithinBudget { fetchBinanceQuotes(nowMillis, extraBinanceSymbols) }
                // Slow-moving inputs are remembered between refreshes (LiveExtrasMemo): a 15-30 s foreground
                // refresh then waits only for the quotes, and a filtered foreign FX host is not asked every cycle.
                val memoPrefix = "cfg${liveConfig.configVersion}|"
                val fxSnapshotDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<FinancialApiService.SourcedFxSnapshot>(
                        key = "${memoPrefix}fx-latest",
                        ttlMillis = LiveExtrasMemo.FX_SNAPSHOT_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.consensusRates.isEmpty() && it.goldSpotXauCandidates.isEmpty() }
                    ) { financialApi.fetchLiveUsdRateSnapshot(nowMillis) }
                }
                // The live XAU spot is never remembered; only a failed lookup is, so a filtered host is skipped.
                val goldSpotDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<MarketPriceMapper.PriceCandidate?>(
                        key = "${memoPrefix}gold-spot",
                        ttlMillis = 0L,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it == null }
                    ) { financialApi.fetchLiveGoldSpotCandidate(nowMillis) }
                }
                val oilBatchDeferred = asyncWithinBudget { oilApi.fetchLiveOilQuotes(nowMillis) }

                val usdtSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-USDT",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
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
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("BTCTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { fetchNobitexUdf("BTCIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .ifEmpty { fetchBinanceKlines("BTCUSDT", TimeRange.H24, AssetCategory.CRYPTO) }
                    }
                }
                val ethSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-ETH",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("ETHTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { fetchNobitexUdf("ETHIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .ifEmpty { fetchBinanceKlines("ETHUSDT", TimeRange.H24, AssetCategory.CRYPTO) }
                    }
                }
                val from7dSec = nowSec - 7L * 24L * 3600L
                val fxHistorySymbols = effectiveFiats.map { it.fxCode }
                val multiFxHistoryDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<Map<String, List<Pair<Long, Double>>>>(
                        key = "${memoPrefix}fx-history|${fxHistorySymbols.sorted().joinToString(",")}",
                        ttlMillis = LiveExtrasMemo.FX_HISTORY_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        financialApi.fetchMultiCurrencyRange(
                            symbols = fxHistorySymbols,
                            fromSec = from7dSec,
                            toSec = nowSec,
                            range = TimeRange.D7
                        )
                    }
                }
                // Gold-token (PAXG/USDT) 24h shape: Binance when it answers, otherwise Nobitex, then Bitpin.
                val goldSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}spark-GOLD",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchGoldTokenUsdHistory(
                            TimeRange.H24,
                            from24hSec,
                            nowSec,
                            MarketValidationConfig.spikeThresholdPct(AssetCategory.GOLD, TimeRange.H24)
                        ).first
                    }
                }
                val tgjuUsdRecentDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}table-price_dollar_rl",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchTgjuTablePoints("price_dollar_rl", 7, AssetCategory.FIAT, TimeRange.D7)
                    }
                }
                val tgjuGoldRecentDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<AssetHistoryPoint>>(
                        key = "${memoPrefix}table-geram18",
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        ttlEmptyMillis = LiveExtrasMemo.EMPTY_TTL_MILLIS,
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
                // The Iranian quotes are in (or out of time). When they already carry the essentials - the
                // Tehran dollar and a USDT market - a foreign source still running gets only the grace;
                // otherwise (Iranian hosts unreachable, e.g. abroad) it keeps the whole quotes budget.
                val domesticDoneNanos = System.nanoTime()
                val domesticReady = tgjuAjax.isNotEmpty() &&
                    (wallex.isNotEmpty() || bitpin.isNotEmpty() || nobitexStats.isNotEmpty() || nobitexUsdt != null)
                val foreignQuotesDeadlineNanos =
                    liveBudget.foreignDeadlineNanos(quotesDeadlineNanos, domesticDoneNanos, domesticReady)
                val foreignExtrasDeadlineNanos = liveBudget.foreignDeadlineNanos(
                    extrasDeadlineNanos,
                    domesticDoneNanos,
                    domesticReady,
                    extraGraceMillis = liveBudget.extrasMillis - liveBudget.quotesMillis
                )
                val binance = binanceDeferred.awaitBy(foreignQuotesDeadlineNanos, emptyMap(), "Binance quotes")
                val fxSnapshot = fxSnapshotDeferred.awaitBy(
                    foreignQuotesDeadlineNanos,
                    FinancialApiService.SourcedFxSnapshot(
                        candidatesBySymbol = emptyMap(),
                        consensusRates = emptyMap(),
                        goldSpotXauCandidates = emptyList()
                    ),
                    "FX rates"
                )
                val liveGoldSpotCandidate = goldSpotDeferred.awaitBy(foreignQuotesDeadlineNanos, null, "gold spot")
                val foreignOilBatch = oilBatchDeferred.awaitBy(
                    foreignQuotesDeadlineNanos,
                    OilApiService.OilMarketBatch(
                        quotesByProvider = emptyMap(),
                        failedProviders = emptySet(),
                        configuredProviders = emptyList()
                    ),
                    "oil quotes"
                )

                val multiFxHistory = multiFxHistoryDeferred.awaitBy(foreignExtrasDeadlineNanos, emptyMap(), "FX history")
                val usdtSpark = usdtSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "USDT sparkline").map { it.priceToman }
                val btcSpark = btcSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "BTC sparkline").map { it.priceToman }
                val ethSpark = ethSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "ETH sparkline").map { it.priceToman }
                val goldSpark = goldSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "gold sparkline").map { it.priceToman }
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

                // TGJU's Brent (already in ajax.json) joins the foreign oil sources: on an Iranian IP it is
                // often the only one that answers.
                val oilBatch = OilApiService.withTgjuBrent(foreignOilBatch, tgju)

                val activeSources = mutableListOf<String>()
                if (tgju.isNotEmpty()) activeSources.add("TGJU")
                if (wallex.isNotEmpty()) activeSources.add("Wallex")
                if (bitpin.isNotEmpty()) activeSources.add("Bitpin")
                if (nobitexUsdt != null || nobitexStats.isNotEmpty()) activeSources.add("Nobitex")
                if (binance.isNotEmpty()) activeSources.add("Binance")
                if (liveGoldSpotCandidate != null) activeSources.add("GoldAPI")
                if (fxSnapshot.consensusRates.isNotEmpty() || fxSnapshot.goldSpotXauCandidates.isNotEmpty()) {
                    activeSources.add("FinancialFX")
                }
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
                val binanceFailed = binance.isEmpty()
                val goldApiFailed = liveGoldSpotCandidate == null
                val currencyApiFailed = "CurrencyAPI" in fxSnapshot.failedProviders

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

                val usdRealSpark = when {
                    usdtSpark.size >= 4 -> MarketPriceMapper.scaleSeriesToCurrent(usdtSpark, usdToman)
                    tgjuUsdRecent.size >= 2 -> tgjuUsdRecent.map { it.priceToman }
                    else -> emptyList()
                }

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
                    val fxSeries = multiFxHistory[spec.fxCode].orEmpty()
                    val currencySpark = if (fxSeries.size >= 3) {
                        fxSeries.map { (ts, fx) ->
                            val usdAnchor = if (tgjuUsdRecent.size >= 2) {
                                nearestValue(ts, tgjuUsdRecent)
                            } else {
                                usdToman
                            }
                            usdAnchor / fx.coerceAtLeast(0.0001)
                        }
                    } else {
                        emptyList()
                    }
                    val fxConsensus = fxSnapshot.consensusRates[spec.fxCode]
                    MarketPriceMapper.mapFiatAsset(
                        spec = spec,
                        usdToman = usdToman,
                        usdChangePct = usdChangePct,
                        tgjuQuote = spec.tgjuKey.takeIf { it.isNotBlank() }?.let { tgju[it] },
                        fxPerUsd = fxConsensus?.price,
                        usdtSpark = usdtSpark,
                        nowMillis = fetchDoneMillis,
                        currencySpark = currencySpark,
                        fxConsensus = fxConsensus,
                        usdBasisFreshness = resolvedUsd.usdFreshness,
                        usdSourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
                        tgjuFailed = tgjuFailed,
                        fxFailedProviders = fxSnapshot.failedProviders
                    )?.let { assets.add(it) }
                }

                val spotCandidates = mutableListOf<MarketPriceMapper.PriceCandidate>()
                if (liveGoldSpotCandidate != null) spotCandidates.add(liveGoldSpotCandidate)
                spotCandidates.addAll(fxSnapshot.goldSpotXauCandidates)

                val goldToken = resolveGoldTokenQuote(binance, nobitexStats, bitpin)
                val mappedGolds = MarketPriceMapper.mapGoldAssets(
                    tgju = tgju,
                    usdToman = usdToman,
                    usdChangePct = usdChangePct,
                    usdBasisFreshness = resolvedUsd.usdFreshness,
                    usdSourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
                    goldSpotCandidates = spotCandidates,
                    paxgQuote = goldToken.first,
                    tgjuGoldRecent = tgjuGoldRecent,
                    goldSpark = goldSpark,
                    usdtSpark = usdtSpark,
                    cachedAssetsById = cachedAssetsById,
                    nowMillis = fetchDoneMillis,
                    computeTableDelta = ::computeRecentTableDelta,
                    tgjuFailed = tgjuFailed,
                    binanceFailed = binanceFailed,
                    goldApiFailed = goldApiFailed,
                    currencyApiFailed = currencyApiFailed,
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
                                    sparkline = MarketPriceMapper.scaleSeriesToCurrent(goldSpark, q.priceToman),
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
                    if (binanceFailed) add("Binance")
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
                        binance = binance[spec.id],
                        nobitexUsdtToman = nobitexUsdt?.first,
                        sparkInput = sparkInput,
                        nowMillis = fetchDoneMillis,
                        usdtBasisFreshness = resolvedUsd.usdtFreshness,
                        usdtSourceTimestampMillis = resolvedUsd.usdtSourceTimestampMillis,
                        nobitexTimestampMillis = nobitexUsdt?.second ?: 0L,
                        wallexFailed = wallexFailed,
                        bitpinFailed = bitpinFailed,
                        binanceFailed = binanceFailed,
                        nobitexFailed = nobitexFailed,
                        usdtBasisSourceLabel = resolvedUsd.usdtSourceLabel,
                        usdtBasisIsCalculated = resolvedUsd.usdtIsCalculated,
                        usdtBasisCandidates = resolvedUsd.usdtCandidates,
                        nobitex = nobitexStats[spec.id],
                        nobitexStatsFailed = nobitexStatsFailed,
                        usdtTomanBySource = usdtTomanBySource
                    ) ?: CryptoPriceMapper.unavailableCryptoAsset(
                        // No provider priced this asset (TON while Binance is unreachable): keep the row as
                        // cached / unavailable instead of letting it vanish from the list.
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
     * Fetches 100% real historical data from TGJU, Wallex, Nobitex, Binance, CoinGecko, and Frankfurter.
     * Never invents synthetic sine waves.
     */
    override suspend fun fetchAssetHistory(
        asset: MarketAsset,
        range: TimeRange
    ): AssetHistoryResult = withContext(Dispatchers.IO) {
        val dedupeKey = "${asset.id}|${range.name}"
        assetHistoryDeduplicator.execute(dedupeKey) {
            try {
                coroutineScope {
                    val nowSec = System.currentTimeMillis() / 1000L
                    val fromSec = nowSec - range.lookbackSeconds

                val liveAppendPrice = if (asset.freshness != DataFreshness.UNAVAILABLE && asset.priceToman > 0.0) {
                    asset.priceToman
                } else {
                    0.0
                }

                // 0. GLOBAL CRUDE OIL (Brent / WTI in USD/barrel)
                if (asset.category == AssetCategory.OIL) {
                    val (oilPts, oilSrc) = oilApi.fetchOilHistory(asset.id, range, System.currentTimeMillis())
                    if (oilPts.size >= 3) {
                        val liveUsd = if (asset.freshness != DataFreshness.UNAVAILABLE &&
                            (asset.priceUsd ?: 0.0) > 0.0
                        ) {
                            asset.priceUsd!!
                        } else {
                            0.0
                        }
                        return@coroutineScope AssetHistoryResult(
                            points = appendLivePointIfNewer(oilPts, nowSec, liveUsd, scaleToLast = false),
                            sourceLabel = oilSrc,
                            isRealData = true
                        )
                    }
                    return@coroutineScope AssetHistoryResult(
                        points = emptyList(),
                        sourceLabel = "",
                        isRealData = false
                    )
                }

                // 1. CRYPTO ASSETS (Wallex TMN -> Nobitex IRT -> Binance USDT*USD -> CoinGecko*USD)
                if (asset.category == AssetCategory.CRYPTO) {
                    val wallexDeferred = async {
                        fetchWallexUdfHistory("${asset.symbol}TMN", range, fromSec, nowSec, asset.category)
                    }
                    val nobitexDeferred = async {
                        fetchNobitexUdf("${asset.symbol}IRT", range, fromSec, nowSec, asset.category)
                    }

                    val wallexPts = wallexDeferred.await()
                    if (wallexPts.size >= 4) {
                        return@coroutineScope AssetHistoryResult(
                            points = appendLivePointIfNewer(wallexPts, nowSec, liveAppendPrice, scaleToLast = false),
                            sourceLabel = "Wallex",
                            isRealData = true
                        )
                    }
                    val nobitexPts = nobitexDeferred.await()
                    if (nobitexPts.size >= 4) {
                        return@coroutineScope AssetHistoryResult(
                            points = appendLivePointIfNewer(nobitexPts, nowSec, liveAppendPrice, scaleToLast = false),
                            sourceLabel = "Nobitex",
                            isRealData = true
                        )
                    }

                    if (asset.symbol != "USDT") {
                        val binanceDeferred = async {
                            fetchBinanceKlines("${asset.symbol}USDT", range, asset.category)
                        }
                        val usdBaseDeferred = async { fetchUsdTomanHistory(range, fromSec, nowSec) }

                        var usdCurve = binanceDeferred.await()
                        var src = "Binance"
                        if (usdCurve.size < 4) {
                            val cgId = effectiveCoinGeckoIds()[asset.id]
                            if (cgId != null) {
                                usdCurve = fetchCoinGeckoHistory(cgId, range, asset.category)
                                src = "CoinGecko"
                            }
                        }
                        val (tmnCurve, tmnSrc) = usdBaseDeferred.await()
                        if (usdCurve.size >= 4 && tmnCurve.isNotEmpty()) {
                            val combined = combineUsdWithTomanHistory(
                                usdSeries = usdCurve,
                                tomanPerUsdSeries = tmnCurve,
                                category = asset.category,
                                range = range
                            )
                            if (combined.size >= 4) {
                                return@coroutineScope AssetHistoryResult(
                                    points = appendLivePointIfNewer(combined, nowSec, liveAppendPrice, scaleToLast = false),
                                    sourceLabel = "$src + $tmnSrc",
                                    isRealData = true
                                )
                            }
                        }
                    }
                }

                // 2. GOLD & COINS
                if (asset.category == AssetCategory.GOLD) {
                    if (asset.id == "XAU_OZ") {
                        val paxgDeferred = async {
                            fetchGoldTokenUsdHistory(range, fromSec, nowSec, spikeThresholdPct = 0.0)
                        }
                        val goldApiDeferred = async {
                            if (range != TimeRange.H24) {
                                financialApi.fetchGoldUsdHistory(fromSec, nowSec, range, spikeThresholdPct = 0.0)
                            } else {
                                emptyList()
                            }
                        }
                        val usdBaseDeferred = async { fetchUsdTomanHistory(range, fromSec, nowSec) }

                        val (paxgRaw, paxgLabel) = paxgDeferred.await()
                        val goldCdnRaw = goldApiDeferred.await()
                        val (usdPts, usdSrc) = usdBaseDeferred.await()
                        val (primaryRaw, corroboratingRaw, goldSrc) = if (paxgRaw.size >= 4) {
                            Triple(paxgRaw, goldCdnRaw, paxgLabel)
                        } else {
                            Triple(goldCdnRaw, paxgRaw, "GoldAPI")
                        }
                        val goldUsdPts = HistoryNormalizer.normalize(
                            points = primaryRaw,
                            category = AssetCategory.GOLD,
                            range = range,
                            corroborating = corroboratingRaw
                        )

                        if (goldUsdPts.size >= 3 && usdPts.isNotEmpty()) {
                            val combined = combineUsdWithTomanHistory(
                                usdSeries = goldUsdPts,
                                tomanPerUsdSeries = usdPts,
                                category = AssetCategory.GOLD,
                                range = range,
                                corroboratingUsdSeries = corroboratingRaw
                            )
                            if (combined.size >= 3) {
                                return@coroutineScope AssetHistoryResult(
                                    points = appendLiveUnlessUsdtBase(combined, nowSec, liveAppendPrice, usdSrc),
                                    sourceLabel = "$goldSrc + ${usdBaseLabel(usdSrc)}",
                                    isRealData = true
                                )
                            }
                        }
                    }

                    // Multi-day ranges (7D, 1M, 1Y) -> TGJU official Tehran Gold & Coin history table
                    val slug = effectiveTgjuSlugs()[asset.id]
                    if (range != TimeRange.H24 && slug != null) {
                        val tgjuPts = fetchTgjuTablePoints(slug, tgjuLengthFor(range), asset.category, range)
                        if (tgjuPts.size >= 3) {
                            return@coroutineScope AssetHistoryResult(
                                points = appendLivePointIfNewer(tgjuPts, nowSec, liveAppendPrice, scaleToLast = false),
                                sourceLabel = "TGJU",
                                isRealData = true
                            )
                        }
                    }

                    // 24H Gold or fallback -> combine global gold (PAXG or GoldAPI XAU) with real USD/TMN history
                    if (liveAppendPrice > 0.0 && asset.id in setOf("XAU_OZ", "GOLD_18K", "GOLD_24K", "GOLD_MESGHAL")) {
                        val paxgDeferred = async {
                            fetchGoldTokenUsdHistory(range, fromSec, nowSec, spikeThresholdPct = 0.0)
                        }
                        val goldApiDeferred = async {
                            if (range != TimeRange.H24) {
                                financialApi.fetchGoldUsdHistory(fromSec, nowSec, range, spikeThresholdPct = 0.0)
                            } else {
                                emptyList()
                            }
                        }
                        val usdBaseDeferred = async { fetchUsdTomanHistory(range, fromSec, nowSec) }
                        val (paxgRaw, paxgLabel) = paxgDeferred.await()
                        val goldCdnRaw = goldApiDeferred.await()
                        val (usdPts, usdSrc) = usdBaseDeferred.await()
                        val (primaryRaw, corroboratingRaw, goldSrc) = if (paxgRaw.size >= 4) {
                            Triple(paxgRaw, goldCdnRaw, paxgLabel)
                        } else {
                            Triple(goldCdnRaw, paxgRaw, "GoldAPI")
                        }
                        val goldUsdPts = HistoryNormalizer.normalize(
                            points = primaryRaw,
                            category = AssetCategory.GOLD,
                            range = range,
                            corroborating = corroboratingRaw
                        )

                        if (goldUsdPts.size >= 3 && usdPts.isNotEmpty()) {
                            val combined = combineUsdWithTomanHistory(
                                usdSeries = goldUsdPts,
                                tomanPerUsdSeries = usdPts,
                                category = AssetCategory.GOLD,
                                range = range,
                                corroboratingUsdSeries = corroboratingRaw
                            )
                            if (combined.size >= 3) {
                                val unitFactorVsXau = when (asset.id) {
                                    "GOLD_18K" -> (1.0 / MarketValidationConfig.TROY_OUNCE_GRAMS) *
                                        (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
                                    "GOLD_24K" -> 1.0 / MarketValidationConfig.TROY_OUNCE_GRAMS
                                    "GOLD_MESGHAL" -> (MarketValidationConfig.MESGHAL_18K_EQUIVALENT_GRAMS /
                                        MarketValidationConfig.TROY_OUNCE_GRAMS) *
                                        (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
                                    else -> 1.0
                                }
                                val unitConverted = if (unitFactorVsXau == 1.0) {
                                    combined
                                } else {
                                    combined.map { it.copy(priceToman = it.priceToman * unitFactorVsXau) }
                                }
                                return@coroutineScope AssetHistoryResult(
                                    points = appendLiveUnlessUsdtBase(unitConverted, nowSec, liveAppendPrice, usdSrc),
                                    sourceLabel = "$goldSrc + ${usdBaseLabel(usdSrc)}",
                                    isRealData = true
                                )
                            }
                        }
                    }

                    // Final real fallback for Gold on 24H -> last daily points from TGJU if available
                    if (slug != null) {
                        val tgjuPts = fetchTgjuTablePoints(slug, 7, asset.category, TimeRange.D7)
                        if (tgjuPts.size >= 2) {
                            return@coroutineScope AssetHistoryResult(
                                points = appendLivePointIfNewer(tgjuPts, nowSec, liveAppendPrice, scaleToLast = false),
                                sourceLabel = "TGJU Daily",
                                isRealData = true
                            )
                        }
                    }
                }

                // 3. FIAT CURRENCIES (USD, EUR, AED, GBP, KWD, TRY, SAR, IQD, ...)
                if (asset.category == AssetCategory.FIAT) {
                    val slug = effectiveTgjuSlugs()[asset.id]

                    // Multi-day ranges (7D, 1M, 1Y) -> TGJU official daily table first
                    if (range != TimeRange.H24 && slug != null) {
                        val tgjuPts = fetchTgjuTablePoints(slug, tgjuLengthFor(range), asset.category, range)
                        if (tgjuPts.size >= 3) {
                            return@coroutineScope AssetHistoryResult(
                                points = appendLivePointIfNewer(tgjuPts, nowSec, liveAppendPrice, scaleToLast = false),
                                sourceLabel = "TGJU",
                                isRealData = true
                            )
                        }
                    }

                    // Multi-provider FinancialApiService FX timeseries (Frankfurter ECB + CurrencyAPI for AED/KWD/SAR/IQD)
                    if (asset.symbol != "USD") {
                        val fxDeferred = async {
                            financialApi.fetchUsdToCurrencyHistory(asset.symbol, fromSec, nowSec, range)
                        }
                        val usdBaseDeferred = async { fetchUsdTomanHistory(range, fromSec, nowSec) }
                        val (fxPts, fxSrc) = fxDeferred.await()
                        val (usdPts, usdSrc) = usdBaseDeferred.await()
                        if (fxPts.isNotEmpty() && usdPts.size >= 3) {
                            val combined = combineTomanWithInverseFx(
                                usdTomanSeries = usdPts,
                                fxPerUsdSeries = fxPts,
                                category = asset.category,
                                range = range
                            )
                            if (combined.size >= 3) {
                                return@coroutineScope AssetHistoryResult(
                                    points = appendLiveUnlessUsdtBase(combined, nowSec, liveAppendPrice, usdSrc),
                                    sourceLabel = "$fxSrc + ${usdBaseLabel(usdSrc)}",
                                    isRealData = true
                                )
                            }
                        }
                    } else {
                        // 24H / fallback USD. TGJU has no intraday dollar series, so on 24H (or when the
                        // TGJU table fails) the only real candles are USDT/Toman from Wallex or Nobitex.
                        // Those are a different instrument: shown as they are, labelled as USDT, and
                        // never joined to the live free-market dollar price, which used to add a final
                        // jump the size of the USD/USDT spread to the chart.
                        val (usdPts, usdSrc) = fetchUsdTomanHistory(range, fromSec, nowSec)
                        if (usdPts.size >= 4) {
                            val usdtProxy = isUsdtProxySource(usdSrc)
                            return@coroutineScope AssetHistoryResult(
                                points = if (usdtProxy) {
                                    usdPts
                                } else {
                                    appendLivePointIfNewer(usdPts, nowSec, liveAppendPrice, scaleToLast = false)
                                },
                                sourceLabel = if (usdtProxy) usdtProxyLabel(usdSrc) else usdSrc,
                                isRealData = true
                            )
                        }
                    }

                    if (slug != null) {
                        val tgjuPts = fetchTgjuTablePoints(slug, 7, asset.category, TimeRange.D7)
                        if (tgjuPts.size >= 2) {
                            return@coroutineScope AssetHistoryResult(
                                points = appendLivePointIfNewer(tgjuPts, nowSec, liveAppendPrice, scaleToLast = false),
                                sourceLabel = "TGJU Daily",
                                isRealData = true
                            )
                        }
                    }
                }

                AssetHistoryResult(
                    points = emptyList(),
                    sourceLabel = "",
                    isRealData = false
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.e("Asset history fetch failed for ${asset.id} (${range.name})", t)
            AssetHistoryResult(
                points = emptyList(),
                sourceLabel = "",
                isRealData = false
            )
        }
        }
    }

    private suspend fun fetchUsdTomanHistory(
        range: TimeRange,
        fromSec: Long,
        nowSec: Long
    ): Pair<List<AssetHistoryPoint>, String> {
        val bucketKey = "${range.name}|${nowSec / 60L}"
        return usdHistoryDeduplicator.execute(bucketKey) {
            coroutineScope {
                if (range != TimeRange.H24) {
                    val tgjuPts = fetchTgjuTablePoints(
                        slug = "price_dollar_rl",
                        length = tgjuLengthFor(range),
                        category = AssetCategory.FIAT,
                        range = range
                    )
                    if (tgjuPts.size >= 3) {
                        return@coroutineScope tgjuPts to "TGJU"
                    }
                }
                val wallexPts = fetchWallexUdfHistory("USDTTMN", range, fromSec, nowSec, AssetCategory.FIAT)
                if (wallexPts.size >= 4) {
                    return@coroutineScope wallexPts to "Wallex"
                }
                val nobitexPts = fetchNobitexUdf("USDTIRT", range, fromSec, nowSec, AssetCategory.FIAT)
                if (nobitexPts.size >= 4) {
                    return@coroutineScope nobitexPts to "Nobitex"
                }
                emptyList<AssetHistoryPoint>() to ""
            }
        }
    }

    /** True when [fetchUsdTomanHistory] answered with USDT/Toman candles rather than the dollar itself. */
    private fun isUsdtProxySource(source: String): Boolean =
        source == "Wallex" || source == "Nobitex"

    /** "Wallex" -> "Wallex USDT": the chart says which instrument it actually draws. */
    private fun usdtProxyLabel(source: String): String = "$source USDT"

    /** Label for the Toman/USD base of a combined series: says "USDT" when the base is tether. */
    private fun usdBaseLabel(source: String): String =
        if (isUsdtProxySource(source)) usdtProxyLabel(source) else source

    /**
     * A series converted to Toman over a USDT base is a different instrument from the asset's live
     * price (free-market dollar or Tehran market gold), so the live price is not joined to its end:
     * that join drew a final jump the size of the USDT spread. TGJU-based series still get it.
     */
    private fun appendLiveUnlessUsdtBase(
        points: List<AssetHistoryPoint>,
        nowSec: Long,
        livePrice: Double,
        usdBaseSource: String
    ): List<AssetHistoryPoint> =
        if (isUsdtProxySource(usdBaseSource)) {
            points
        } else {
            appendLivePointIfNewer(points, nowSec, livePrice, scaleToLast = false)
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

    private suspend fun fetchBinanceQuotes(
        nowMillis: Long,
        extraSymbols: List<String> = emptyList()
    ): Map<String, ExchangeQuote> = binanceApi.fetchQuotes(nowMillis, extraSymbols)

    private suspend fun fetchBinanceKlines(
        symbol: String,
        range: TimeRange,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> = binanceApi.fetchKlines(
        symbol = symbol,
        range = range,
        category = category,
        spikeThresholdPct = spikeThresholdPct
    )

    private suspend fun fetchCoinGeckoHistory(
        coinId: String,
        range: TimeRange,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> = coinGeckoApi.fetchHistory(
        coinId = coinId,
        range = range,
        category = category,
        spikeThresholdPct = spikeThresholdPct
    )

    /**
     * The 24h/7D/… shape of the PAXG gold token in USD, as `(points, label)`.
     *
     * Binance `PAXGUSDT` is preferred when it has already answered; Nobitex `PAXGUSDT` UDF is requested at
     * the same time so a filtered Binance never holds the series back, and Bitpin `PAXG_USDT` candles are the
     * last resort. The label names the token and the exchange (`PAXG`, `PAXG (Nobitex)`, `PAXG (Bitpin)`):
     * a token tracks gold closely but is not spot gold. An empty list means no gold-shaped series exists;
     * callers must then show nothing rather than another market's curve.
     */
    private suspend fun fetchGoldTokenUsdHistory(
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        spikeThresholdPct: Double
    ): Pair<List<AssetHistoryPoint>, String> = coroutineScope {
        val binanceDeferred = async {
            fetchBinanceKlines("PAXGUSDT", range, AssetCategory.GOLD, spikeThresholdPct = spikeThresholdPct)
        }
        val nobitexDeferred = async {
            fetchNobitexUdf("PAXGUSDT", range, fromSec, toSec, AssetCategory.GOLD, spikeThresholdPct = spikeThresholdPct)
        }
        val nobitexPts = nobitexDeferred.await()
        if (nobitexPts.size >= 4) {
            // Use Binance only if it already finished; never wait on a possibly filtered host.
            if (binanceDeferred.isCompleted) {
                val binancePts = binanceDeferred.await()
                if (binancePts.size >= 4) return@coroutineScope binancePts to GOLD_TOKEN_BINANCE_LABEL
            } else {
                binanceDeferred.cancel()
            }
            return@coroutineScope nobitexPts to GoldPriceMapper.domesticTokenSourceName("PAXG", "Nobitex")
        }
        val binancePts = binanceDeferred.await()
        if (binancePts.size >= 4) return@coroutineScope binancePts to GOLD_TOKEN_BINANCE_LABEL
        val bitpinPts = bitpinApi.fetchCandles(
            symbol = "PAXG_USDT",
            range = range,
            fromSec = fromSec,
            toSec = toSec,
            category = AssetCategory.GOLD,
            spikeThresholdPct = spikeThresholdPct
        )
        if (bitpinPts.size >= 4) return@coroutineScope bitpinPts to GoldPriceMapper.domesticTokenSourceName("PAXG", "Bitpin")
        emptyList<AssetHistoryPoint>() to ""
    }

    /**
     * The gold-token quote used for the ounce's 24h change, high/low and as a spot candidate, with its
     * attribution: Binance `PAXG` when it answered; otherwise the first of Bitpin `PAXG`, Nobitex `PAXG`,
     * Bitpin `XAUT`, Nobitex `XAUT` with a USDT price in the plausible ounce range. A domestic quote is
     * reduced to its USDT side so no Toman-side change can leak into the gold change.
     */
    private fun resolveGoldTokenQuote(
        binance: Map<String, ExchangeQuote>,
        nobitexStats: Map<String, ExchangeQuote>,
        bitpin: Map<String, ExchangeQuote>
    ): Pair<ExchangeQuote?, String> {
        val binancePaxg = binance["PAXG"]
        if (binancePaxg?.priceUsd?.let { it.isFinite() && it in 1000.0..10_000.0 } == true) {
            return binancePaxg to GoldPriceMapper.BINANCE_PAXG_SOURCE
        }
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
        // Nothing usable: keep the Binance slot so the breakdown shows why the token is missing.
        return binancePaxg to GoldPriceMapper.BINANCE_PAXG_SOURCE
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

    private fun combineUsdWithTomanHistory(
        usdSeries: List<AssetHistoryPoint>,
        tomanPerUsdSeries: List<AssetHistoryPoint>,
        category: AssetCategory = AssetCategory.CRYPTO,
        range: TimeRange = TimeRange.M1,
        corroboratingUsdSeries: List<AssetHistoryPoint> = emptyList()
    ): List<AssetHistoryPoint> {
        val cleanUsd = HistoryNormalizer.normalize(
            points = usdSeries,
            category = category,
            range = range,
            corroborating = corroboratingUsdSeries
        )
        val cleanToman = HistoryNormalizer.normalize(
            points = tomanPerUsdSeries,
            category = AssetCategory.FIAT,
            range = range
        )
        if (cleanUsd.isEmpty() || cleanToman.isEmpty()) return emptyList()
        val combined = cleanUsd.map { pt ->
            val usdTmn = nearestValue(pt.timestampSec, cleanToman)
            AssetHistoryPoint(pt.timestampSec, pt.priceToman * usdTmn)
        }
        val cleanCorroboratingUsd = HistoryNormalizer.normalize(corroboratingUsdSeries, spikeThresholdPct = 0.0)
        val corroboratingCombined = cleanCorroboratingUsd.map { pt ->
            val usdTmn = nearestValue(pt.timestampSec, cleanToman)
            AssetHistoryPoint(pt.timestampSec, pt.priceToman * usdTmn)
        }
        return HistoryNormalizer.normalize(
            points = combined,
            category = category,
            range = range,
            corroborating = corroboratingCombined
        )
    }

    private fun combineTomanWithInverseFx(
        usdTomanSeries: List<AssetHistoryPoint>,
        fxPerUsdSeries: List<Pair<Long, Double>>,
        category: AssetCategory = AssetCategory.FIAT,
        range: TimeRange = TimeRange.M1
    ): List<AssetHistoryPoint> {
        val cleanUsd = HistoryNormalizer.normalize(
            points = usdTomanSeries,
            category = AssetCategory.FIAT,
            range = range
        )
        val fxPoints = HistoryNormalizer.normalize(
            points = fxPerUsdSeries.map { AssetHistoryPoint(it.first, it.second) },
            category = AssetCategory.FIAT,
            range = range
        )
        if (cleanUsd.isEmpty() || fxPoints.isEmpty()) return emptyList()
        val combined = cleanUsd.map { pt ->
            val fx = nearestValue(pt.timestampSec, fxPoints).coerceAtLeast(0.0001)
            AssetHistoryPoint(pt.timestampSec, pt.priceToman / fx)
        }
        return HistoryNormalizer.normalize(
            points = combined,
            category = category,
            range = range
        )
    }

    private fun nearestValue(targetSec: Long, series: List<AssetHistoryPoint>): Double {
        // Callers already guard against empty series; returning 0.0 keeps this total instead of
        // throwing from a forced unwrap deep inside a price calculation.
        if (series.isEmpty()) return 0.0
        if (series.size == 1) return series.first().priceToman
        var lo = 0
        var hi = series.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val ts = series[mid].timestampSec
            when {
                ts == targetSec -> return series[mid].priceToman
                ts < targetSec -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        val left = series.getOrNull(hi)
        val right = series.getOrNull(lo)
        return when {
            left == null -> right?.priceToman ?: series.first().priceToman
            right == null -> left.priceToman
            abs(targetSec - left.timestampSec) <= abs(right.timestampSec - targetSec) -> left.priceToman
            else -> right.priceToman
        }
    }

    private fun appendLivePointIfNewer(
        points: List<AssetHistoryPoint>,
        nowSec: Long,
        currentPrice: Double,
        scaleToLast: Boolean
    ): List<AssetHistoryPoint> {
        if (points.isEmpty() || currentPrice <= 0.0) return points
        val base = if (scaleToLast) scalePointsToCurrent(points, currentPrice) else points
        val lastTs = base.last().timestampSec
        return when {
            nowSec - lastTs > 600L -> base + AssetHistoryPoint(nowSec, currentPrice)
            scaleToLast -> base.dropLast(1) + AssetHistoryPoint(lastTs, currentPrice)
            else -> base
        }
    }

    private fun scalePointsToCurrent(
        points: List<AssetHistoryPoint>,
        targetCurrent: Double
    ): List<AssetHistoryPoint> {
        if (points.isEmpty() || targetCurrent <= 0.0) return points
        val lastPrice = points.last().priceToman
        if (lastPrice <= 0.0) return points
        val factor = targetCurrent / lastPrice
        return points.map { it.copy(priceToman = it.priceToman * factor) }
    }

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
        /** History label of the Binance PAXG series (kept short: it is combined with the USD base label). */
        const val GOLD_TOKEN_BINANCE_LABEL = "PAXG"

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

        /** Delegating shim; the parser lives in [BinanceMarketService.parseQuotesPayload]. */
        internal fun parseBinanceQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Map<String, ExchangeQuote> = BinanceMarketService.parseQuotesPayload(raw, nowMillis)

        private fun parseQuoteTimestampMillis(vararg objects: JSONObject?): Long =
            ProviderParsing.parseQuoteTimestampMillis(*objects)

        /** Delegating shim; the parser lives in [BinanceMarketService.parseKlinesPayload]. */
        internal fun parseBinanceKlinesPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = BinanceMarketService.parseKlinesPayload(raw, spikeThresholdPct)

        /** Delegating shim; the parser lives in [CoinGeckoMarketService.parseHistoryPayload]. */
        internal fun parseCoinGeckoHistoryPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = CoinGeckoMarketService.parseHistoryPayload(raw, spikeThresholdPct)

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
    val extrasMillis: Long = DEFAULT_EXTRAS_MILLIS,
    /**
     * How long a foreign source may still run once the Iranian quotes are in and already carry the
     * essentials (see [foreignDeadlineNanos]). Longer than [IranFirstPolicy.FOREIGN_CONNECT_TIMEOUT_MILLIS],
     * so a filtered host usually fails on its own (an UNREACHABLE strike that leads to its cooldown) before
     * the grace runs out; a reachable foreign API answers well within it.
     */
    val foreignGraceMillis: Long = DEFAULT_FOREIGN_GRACE_MILLIS
) {
    init {
        require(quotesMillis > 0L && extrasMillis >= quotesMillis) { "extras budget must not end before quotes" }
        require(foreignGraceMillis >= 0L) { "foreign grace must not be negative" }
    }

    /**
     * Deadline (a [System.nanoTime] instant) for a foreign source whose normal deadline is [deadlineNanos].
     * When [domesticReady] (the Iranian quotes finished at [domesticDoneNanos] with the essentials), it is
     * at most [foreignGraceMillis] + [extraGraceMillis] after that; never later than [deadlineNanos].
     */
    fun foreignDeadlineNanos(
        deadlineNanos: Long,
        domesticDoneNanos: Long,
        domesticReady: Boolean,
        extraGraceMillis: Long = 0L
    ): Long {
        if (!domesticReady) return deadlineNanos
        val graceNanos = (foreignGraceMillis + extraGraceMillis.coerceAtLeast(0L)) * 1_000_000L
        return minOf(deadlineNanos, domesticDoneNanos + graceNanos)
    }

    companion object {
        const val DEFAULT_QUOTES_MILLIS = 12_000L
        const val DEFAULT_EXTRAS_MILLIS = 15_000L
        const val DEFAULT_FOREIGN_GRACE_MILLIS = 3_500L
    }
}

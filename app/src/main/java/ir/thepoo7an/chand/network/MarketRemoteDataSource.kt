package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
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
    /** How long one live refresh may wait before it publishes what it already has. */
    private val liveBudget: LiveFetchBudget = LiveFetchBudget(),
    /** Remembers sparklines and slow extras between refreshes (see [LiveExtrasMemo]). */
    private val extrasMemo: LiveExtrasMemo = LiveExtrasMemo(),
    /**
     * Daily USD cross rates for the fiats that have no Iranian source (owner exception 2026-12-06; see
     * [ForeignFxCrossRateService]). USD itself never uses it.
     */
    fxApi: ForeignFxCrossRateService = ForeignFxCrossRateService(client, health = health),
    /**
     * TGJU — the Iranian aggregate reference that publishes the **CBI coins** (سکه امامی/بهار/نیم/ربع/گرمی)
     * that no Iranian exchange lists, and the live **Brent** benchmark in USD per barrel. One request serves
     * both: the coins live and as a daily archive, Brent live only.
     */
    private val tgjuApi: TgjuMarketService = TgjuMarketService(client, health = health),
    /**
     * Coalesces identical in-flight refreshes **across instances**: the widget sync builds its own data source
     * every 15 minutes, and without a shared default it could never join a foreground refresh (and neither
     * could two screens). See [ProcessScopedRefreshDedupers] for why that is safe.
     */
    private val liveMarketDeduplicator: InFlightRequestDeduplicator<String, RemoteFetchResult> =
        ProcessScopedRefreshDedupers.liveMarket,
    private val assetHistoryDeduplicator: InFlightRequestDeduplicator<String, AssetHistoryResult> =
        ProcessScopedRefreshDedupers.assetHistory
) : MarketDataSource {

    /** Cross rates for the derived fiats; see [FxCrossRateResolver]. */
    private val fx = FxCrossRateResolver(fxApi)

    private fun isAssetDisabled(id: String, cfg: ir.thepoo7an.chand.model.RemoteAppConfig): Boolean =
        AssetCatalog.isDisabled(id, cfg)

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
        // The user's own fiats join the config here, so every price path below (and the dedupe key) sees them.
        val liveConfig = UserCurrencyRegistry.withUserFiats(LiveConfigRegistry.currentConfig())
        val userFiatKey = UserCurrencyRegistry.codes().sorted().joinToString(",")
        val dedupeKey = "${lastKnownUsdToman ?: "none"}|${cachedAssetsById.size}|cfg${liveConfig.configVersion}|fiat$userFiatKey"
        liveMarketDeduplicator.execute(dedupeKey) {
            try {
                coroutineScope {
                    val nowMillis = System.currentTimeMillis()
                    val startedNanos = System.nanoTime()
                    val quotesDeadlineNanos = startedNanos + liveBudget.quotesMillis * 1_000_000L
                    val extrasDeadlineNanos = startedNanos + liveBudget.extrasMillis * 1_000_000L
                    val nowSec = nowMillis / 1000L
                    val from24hSec = nowSec - 24L * 3600L

                val effectiveFiats = AssetCatalog.fiats(liveConfig)
                val effectiveCryptos = AssetCatalog.cryptos(liveConfig)

                // Iranian exchanges only (Wallex, Bitpin, Nobitex): every USD, gold and crypto price, change,
                // sparkline and cross-check comes from them. The one exception (owner, 2026-12-06) is the daily
                // USD cross rate of the other fiats, below; it never touches the dollar itself.
                // The whole bundled catalog is asked for in the same request (one file serves every code), so the
                // table says which catalog currencies have a rate. The "fx:" keys never match an asset id.
                val fxCodeById = effectiveFiats.associate { it.id to it.fxCode.ifBlank { it.symbol } } +
                    UserFiatCatalog.all().associate { "fx:${it.code}" to it.code }
                val knownFx = fx.bestKnown(fxCodeById, cachedAssetsById, nowMillis)
                val fxDeferred = asyncWithinBudget { fx.resolve(fxCodeById, knownFx, nowMillis) }
                val tgjuEnabled = liveConfig.features.enableTgjuSource
                val tgjuBoardDeferred = if (tgjuEnabled) {
                    asyncWithinBudget { tgjuApi.fetchBoardQuotes(nowMillis) }
                } else {
                    null
                }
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
                val usdtSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<Double>>(
                        key = LiveExtrasMemo.sparklineKey(liveConfig.configVersion, "USDT"),
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("USDTTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { bitpinApi.fetchCandles("USDT_IRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .ifEmpty { fetchNobitexUdf("USDTIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .map { it.priceToman }
                    }
                }
                val btcSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<Double>>(
                        key = LiveExtrasMemo.sparklineKey(liveConfig.configVersion, "BTC"),
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("BTCTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { bitpinApi.fetchCandles("BTC_IRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .ifEmpty { fetchNobitexUdf("BTCIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .map { it.priceToman }
                    }
                }
                val ethSparkDeferred = asyncWithinBudget {
                    extrasMemo.getOrFetch<List<Double>>(
                        key = LiveExtrasMemo.sparklineKey(liveConfig.configVersion, "ETH"),
                        ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
                        keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
                        isEmpty = { it.isEmpty() }
                    ) {
                        fetchWallexUdfHistory("ETHTMN", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO)
                            .ifEmpty { bitpinApi.fetchCandles("ETH_IRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .ifEmpty { fetchNobitexUdf("ETHIRT", TimeRange.H24, from24hSec, nowSec, AssetCategory.CRYPTO) }
                            .map { it.priceToman }
                    }
                }
                // Prices first: every quote source gets until the quotes deadline, and the sparkline/history
                // requests until the (later) extras deadline. A source still running then is cancelled and this
                // refresh publishes without it, exactly as if it had failed - so one slow or retrying endpoint
                // can no longer hold every new price back for tens of seconds.
                val wallex = wallexDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Wallex quotes")
                val bitpin = bitpinDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Bitpin quotes")
                val nobitexStats = nobitexStatsDeferred.awaitBy(quotesDeadlineNanos, emptyMap(), "Nobitex stats")
                // The coin board is a **quote** source, so it is awaited with the quotes, not after the extras:
                // waiting for a slow sparkline or a hanging cross-rate mirror first would spend the quotes
                // deadline and cancel the coins before they were ever awaited (CI caught exactly that).
                val tgjuBoard = tgjuBoardDeferred?.awaitBy(
                    quotesDeadlineNanos,
                    TgjuMarketService.BoardQuotes(),
                    "TGJU board"
                ) ?: TgjuMarketService.BoardQuotes()
                val tgjuCoins = tgjuBoard.coins
                val nobitexUsdt: Pair<Double, Long>? = nobitexUsdtFromStats(nobitexStats)
                val usdtSpark = usdtSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "USDT sparkline")
                val btcSpark = btcSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "BTC sparkline")
                val ethSpark = ethSparkDeferred.awaitBy(extrasDeadlineNanos, emptyList(), "ETH sparkline")
                // A cross-rate fetch that misses the budget falls back to the table already known (memo/snapshot).
                val fxTable = fxDeferred.awaitBy(extrasDeadlineNanos, knownFx, "FX cross rates")
                fxTable?.let { UserCurrencyRegistry.setPricedCodes(it.unitsPerUsd.keys) }

                // Brent comes out of the same board. `responded` keeps a failed request apart from a payload
                // that simply had no `oil_brent` row, so the row is blamed on the provider only when it failed.
                val oilBatch = if (tgjuEnabled) {
                    OilApiService.batchOf(
                        providerName = ProviderHealth.TGJU,
                        quotes = tgjuBoard.oils,
                        responded = tgjuBoard.responded
                    )
                } else {
                    OilApiService.EMPTY_BATCH
                }
                val gathered = Gathered(
                    wallex = wallex,
                    bitpin = bitpin,
                    nobitexStats = nobitexStats,
                    nobitexUsdt = nobitexUsdt,
                    tgjuCoins = tgjuCoins,
                    usdtSpark = usdtSpark,
                    btcSpark = btcSpark,
                    ethSpark = ethSpark,
                    fxTable = fxTable,
                    oilBatch = oilBatch
                )

                val activeSources = mutableListOf<String>()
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

                val wallexFailed = wallex.isEmpty()
                val bitpinFailed = bitpin.isEmpty()
                val nobitexFailed = nobitexUsdt == null
                val nobitexStatsFailed = nobitexStats.isEmpty()

                val fetchDoneMillis = System.currentTimeMillis()
                val cachedUsdTs = cachedAssetsById["USD"]
                    ?.let { it.sourceTimestampMillis.takeIf { ts -> ts > 0L } ?: it.updatedAtMillis }
                    ?: 0L

                val resolvedUsd = MarketPriceMapper.resolveFreeMarketUsd(
                    wallexUsdt = wallex["USDT"],
                    bitpinUsdt = bitpin["USDT"],
                    nobitexUsdtToman = nobitexUsdt?.first,
                    usdtSpark = usdtSpark,
                    lastKnownUsdToman = lastKnownUsdToman,
                    nowMillis = fetchDoneMillis,
                    nobitexTimestampMillis = nobitexUsdt?.second ?: 0L,
                    cachedUsdTimestampMillis = cachedUsdTs,
                    wallexFailed = wallexFailed,
                    bitpinFailed = bitpinFailed,
                    nobitexFailed = nobitexFailed
                )

                val usdToman = resolvedUsd.usdToman

                // USD's live rate is derived from the Iranian free-market USDT/TMN median, so its
                // sparkline uses the real exchange USDT/TMN candle curve scaled to the current USD rate.
                val usdRealSpark = if (resolvedUsd.rateBasis == TomanRateBasis.USDT_FREE_MARKET_MEDIAN) {
                    MarketPriceMapper.scaleSeriesToCurrent(usdtSpark, usdToman)
                } else {
                    emptyList()
                }

                val assets = buildLiveAssets(
                    gathered = gathered,
                    resolvedUsd = resolvedUsd,
                    usdRealSpark = usdRealSpark,
                    effectiveFiats = effectiveFiats,
                    effectiveCryptos = effectiveCryptos,
                    cachedAssetsById = cachedAssetsById,
                    liveConfig = liveConfig,
                    fetchDoneMillis = fetchDoneMillis
                )

                val resultFreshness = when {
                    assets.any { it.freshness == DataFreshness.LIVE } -> DataFreshness.LIVE
                    assets.any { it.freshness == DataFreshness.DELAYED } -> DataFreshness.DELAYED
                    resolvedUsd.rateBasis == TomanRateBasis.OFFLINE_REFERENCE -> DataFreshness.UNAVAILABLE
                    resolvedUsd.rateBasis == TomanRateBasis.CACHED_USD_ANCHOR -> DataFreshness.CACHED
                    assets.any { it.freshness == DataFreshness.CACHED } -> DataFreshness.CACHED
                    else -> DataFreshness.UNAVAILABLE
                }

                if (assets.any { it.sourceLabel == FiatCrossRates.DERIVED_SOURCE_LABEL }) {
                    activeSources.add(FiatCrossRates.DERIVED_SOURCE_LABEL)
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
     * The rows one refresh publishes, from what the providers answered plus the cached row for anything they
     * did not: the dollar, the derived fiats, gold (with the TGJU coin override), crypto and oil.
     *
     * Nothing here touches the network or the clock; it is the mapping half of a refresh, kept apart from the
     * gathering half so a rule ("a fiat without a cross rate keeps its stored price, marked cached") can be
     * read without the fan-out above it.
     */
    private fun buildLiveAssets(
        gathered: Gathered,
        resolvedUsd: MarketPriceMapper.ResolvedUsdRate,
        usdRealSpark: List<Double>,
        effectiveFiats: List<MarketPriceMapper.FiatSpec>,
        effectiveCryptos: List<MarketPriceMapper.CryptoSpec>,
        cachedAssetsById: Map<String, MarketAsset>,
        liveConfig: ir.thepoo7an.chand.model.RemoteAppConfig,
        fetchDoneMillis: Long
    ): List<MarketAsset> {
        val usdToman = resolvedUsd.usdToman
        val usdtToman = resolvedUsd.usdtToman
        val usdChangePct = resolvedUsd.usdChangePct
        val usdChangeToman = resolvedUsd.usdChangeToman
        val usdtChangePct = resolvedUsd.usdtChangePct
        // A source that answered with nothing is a failed source, exactly as the refresh records it above.
        val wallexFailed = gathered.wallex.isEmpty()
        val bitpinFailed = gathered.bitpin.isEmpty()
        val nobitexFailed = gathered.nobitexUsdt == null
        val nobitexStatsFailed = gathered.nobitexStats.isEmpty()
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
                high24hToman = null,
                low24hToman = null,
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
            // Derived from the dollar and the daily cross rate; without a usable rate the row keeps its
            // last stored price, marked cached.
            val derived = gathered.fxTable?.let { table ->
                FiatPriceMapper.mapDerivedFiat(
                    spec = spec,
                    resolvedUsd = resolvedUsd,
                    table = table,
                    usdSpark = gathered.usdtSpark,
                    nowMillis = fetchDoneMillis,
                    usdFetchedAtMillis = usdEffectiveFetchMillis
                )
            }
            if (derived != null) {
                assets.add(derived)
                return@forEach
            }
            cachedAssetsById[spec.id]
                ?.takeIf { it.category == AssetCategory.FIAT && it.priceToman > 0.0 && it.freshness != DataFreshness.UNAVAILABLE }
                ?.copy(freshness = DataFreshness.CACHED)
                ?.let { assets.add(applyAssetOverride(it, liveConfig)) }
        }

        val goldToken = resolveGoldTokenQuote(gathered.nobitexStats, gathered.bitpin)
        val mappedGolds = MarketPriceMapper.mapGoldAssets(
            usdToman = usdToman,
            usdChangePct = usdChangePct,
            usdBasisFreshness = resolvedUsd.usdFreshness,
            usdSourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
            paxgQuote = goldToken.first,
            cachedAssetsById = cachedAssetsById,
            nowMillis = fetchDoneMillis,
            paxgSourceName = goldToken.second
        ).filterNot { isAssetDisabled(it.id, liveConfig) }
            .map { applyAssetOverride(it, liveConfig) }
        // Coins are not traded on any Iranian exchange, so the published TGJU market price replaces the
        // PAXG×weight derivation whenever it is present and plausible (see TgjuCoinOverrides).
        assets.addAll(TgjuCoinOverrides.apply(mappedGolds, gathered.tgjuCoins, fetchDoneMillis))

        // Each exchange's own USDT/Toman, only for the last-resort ASSET/TMN ÷ USDT/TMN dollar price.
        val usdtTomanBySource = buildMap {
            gathered.wallex["USDT"]?.priceToman?.let { put("Wallex", it) }
            gathered.bitpin["USDT"]?.priceToman?.let { put("Bitpin", it) }
            (gathered.nobitexStats["USDT"]?.priceToman ?: gathered.nobitexUsdt?.first)?.let { put("Nobitex", it) }
        }
        val failedCryptoSources = buildList {
            if (wallexFailed) add("Wallex")
            if (bitpinFailed) add("Bitpin")
            if (nobitexStatsFailed) add("Nobitex")
        }

        effectiveCryptos.forEach { spec ->
            val sparkInput = when (spec.id) {
                "USDT" -> gathered.usdtSpark
                "BTC" -> gathered.btcSpark
                "ETH" -> gathered.ethSpark
                else -> emptyList()
            }
            val mapped = MarketPriceMapper.mapCryptoAsset(
                spec = spec,
                usdtToman = usdtToman,
                usdtChangePct = usdtChangePct,
                wallex = gathered.wallex[spec.id],
                bitpin = gathered.bitpin[spec.id],
                nobitexUsdtToman = gathered.nobitexUsdt?.first,
                sparkInput = sparkInput,
                nowMillis = fetchDoneMillis,
                usdtBasisFreshness = resolvedUsd.usdtFreshness,
                usdtSourceTimestampMillis = resolvedUsd.usdtSourceTimestampMillis,
                nobitexTimestampMillis = gathered.nobitexUsdt?.second ?: 0L,
                wallexFailed = wallexFailed,
                bitpinFailed = bitpinFailed,
                nobitexFailed = nobitexFailed,
                usdtBasisSourceLabel = resolvedUsd.usdtSourceLabel,
                usdtBasisIsCalculated = resolvedUsd.usdtIsCalculated,
                usdtBasisCandidates = resolvedUsd.usdtCandidates,
                nobitex = gathered.nobitexStats[spec.id],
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
                batch = gathered.oilBatch,
                usdToman = usdToman,
                usdBasisFreshness = resolvedUsd.usdFreshness,
                cachedAssetsById = cachedAssetsById,
                nowMillis = fetchDoneMillis
            ).map { applyAssetOverride(it, liveConfig) }
            assets.addAll(mappedOils)
        }
        return assets
    }

    /** What one refresh got back from the providers, before any of it is mapped onto assets. */
    private class Gathered(
        val wallex: Map<String, ExchangeQuote>,
        val bitpin: Map<String, ExchangeQuote>,
        val nobitexStats: Map<String, ExchangeQuote>,
        val nobitexUsdt: Pair<Double, Long>?,
        val tgjuCoins: Map<String, TgjuMarketService.CoinQuote>,
        val usdtSpark: List<Double>,
        val btcSpark: List<Double>,
        val ethSpark: List<Double>,
        val fxTable: FxRateTable?,
        val oilBatch: OilApiService.OilMarketBatch
    )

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
     * Real price history from Iranian exchanges only, never invented:
     * - Crypto: Wallex UDF candles in Toman, else Bitpin IRT candles, else Nobitex. Each close is stamped
     *   at its bar's close time.
     * - USD: its live price is the Iranian free-market USDT/TMN median, so its history comes from the same
     *   exchange USDT/TMN candles, transparently attributed as `(USDT)`.
     * - Other fiats (EUR, AED, …): their price is derived from the dollar, so their history is the same
     *   USDT/TMN candles divided by the cross rate published for each candle's day (owner exception
     *   2026-12-06). A candle older than the oldest cross rate fetched is dropped, never invented.
     * - Gold coins (COIN_*): TGJU's daily archive, which is the only Iranian source that publishes them. It is
     *   daily, so a 24H request deliberately returns nothing and the repository keeps the recorded device
     *   samples for that range.
     * - Other asset classes have no remote history provider; the repository overlays any recorded device
     *   observations for 24H.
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
                    asset.category == AssetCategory.CRYPTO ->
                        tomanPairHistory(asset.symbol, asset.category, range, nowMillis)
                    asset.id == "USD" ->
                        tomanPairHistory("USDT", AssetCategory.FIAT, range, nowMillis, sourceSuffix = " (USDT)")
                    asset.category == AssetCategory.FIAT ->
                        derivedFiatHistory(asset, range, nowMillis)
                    asset.category == AssetCategory.GOLD &&
                        TgjuCoinOverrides.isTgjuAsset(asset.id) &&
                        LiveConfigRegistry.currentConfig().features.enableTgjuSource ->
                        tgjuCoinHistory(asset, range, nowMillis)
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

    /**
     * Gold coins: TGJU's daily archive. Fewer than two points is not a chart, so the caller's device samples
     * stay in place; the live quote is appended as the last point so the line ends on the price on screen.
     */
    private suspend fun tgjuCoinHistory(
        asset: MarketAsset,
        range: TimeRange,
        nowMillis: Long
    ): AssetHistoryResult {
        val points = runCatching { tgjuApi.fetchCoinSeries(asset.id, range, asset.category) }
            .getOrElse { emptyList() }
        if (points.size < 2) return emptyHistory()
        val ended = if (asset.priceToman > 0.0 && points.last().priceToman != asset.priceToman) {
            points + AssetHistoryPoint(nowMillis / 1000L, asset.priceToman)
        } else {
            points
        }
        return AssetHistoryResult(
            points = ended,
            sourceLabel = TgjuCoinOverrides.SOURCE_LABEL,
            isRealData = true
        )
    }

    // ------------------------------------------------------------------ derived fiat (cross rates)
    // The codes, the known table and the refresh live in FxCrossRateResolver; the history below uses them.

    /**
     * History of a derived fiat: the dollar's USDT/TMN candles (Wallex, else Bitpin, else Nobitex) divided by
     * the cross rate published for each candle's UTC day (weekly samples for 1Y). Days are fetched once per
     * process (see [FxCrossRateResolver]). Empty when the cross rates or the dollar history are unavailable.
     */
    private suspend fun derivedFiatHistory(asset: MarketAsset, range: TimeRange, nowMillis: Long): AssetHistoryResult {
        val code = fx.codeFor(asset)
        val wanted = fx.allFxCodes() + code
        val latest = fx.latestFor(code, wanted, nowMillis) ?: return emptyHistory()
        if (code !in latest.unitsPerUsd) return emptyHistory()
        val usd = tomanPairHistory("USDT", AssetCategory.FIAT, range, nowMillis)
        if (usd.points.size < 2) return emptyHistory()
        val latestDay = FiatCrossRates.epochDayOf(latest.date) ?: return emptyHistory()
        val firstDay = Math.floorDiv(usd.points.first().timestampSec, 86_400L)
        val step = if (range == TimeRange.Y1) 7L else 1L
        val days = buildList {
            var d = minOf(firstDay - 1L, latestDay)
            while (d < latestDay && size < MAX_HISTORY_FX_DAYS) {
                add(d)
                d += step
            }
        }
        val dated = fx.datedTables(days, wanted)
        val byDay = java.util.TreeMap<Long, Double>()
        (dated.filterNotNull() + latest).forEach { table ->
            val day = FiatCrossRates.epochDayOf(table.date) ?: return@forEach
            table.unitsPerUsd[code]?.let { byDay[day] = it }
        }
        val units = FiatCrossRates.quoteUnitsFor(code)
        val points = usd.points.mapNotNull { p ->
            val rate = byDay.floorEntry(Math.floorDiv(p.timestampSec, 86_400L))?.value ?: return@mapNotNull null
            FiatCrossRates.derivedToman(p.priceToman, rate, units)?.let { AssetHistoryPoint(p.timestampSec, it) }
        }
        if (points.size < 2) return emptyHistory()
        return AssetHistoryResult(
            points = points,
            sourceLabel = FiatCrossRates.DERIVED_SOURCE_LABEL,
            isRealData = true,
            dailyPoints = usd.dailyPoints,
            rangeHigh = points.maxOf { it.priceToman },
            rangeLow = points.minOf { it.priceToman }
        )
    }

    /** Exchange candles in Toman: Wallex, else Bitpin, else Nobitex (Iranian exchanges only). */
    private suspend fun tomanPairHistory(
        baseSymbol: String,
        category: AssetCategory,
        range: TimeRange,
        nowMillis: Long,
        sourceSuffix: String = ""
    ) = coroutineScope {
        val nowSec = nowMillis / 1000L
        val fromSec = nowSec - range.lookbackSeconds
        val wallexDeferred = async { wallexApi.fetchUdfSeries("${baseSymbol}TMN", range, fromSec, nowSec, category) }
        val bitpinDeferred = async { bitpinApi.fetchCandlesSeries("${baseSymbol}_IRT", range, fromSec, nowSec, category) }
        val wallex = wallexDeferred.await()
        val (series, provider) = if (wallex.points.size >= 2) {
            bitpinDeferred.cancel()
            wallex to "Wallex"
        } else {
            val bitpin = bitpinDeferred.await()
            if (bitpin.points.size >= 2) {
                bitpin to "Bitpin"
            } else {
                val nobitex = nobitexApi.fetchUdfSeries("${baseSymbol}IRT", range, fromSec, nowSec, category)
                if (nobitex.points.size >= 2) {
                    nobitex to "Nobitex"
                } else {
                    when {
                        wallex.points.isNotEmpty() -> wallex to "Wallex"
                        bitpin.points.isNotEmpty() -> bitpin to "Bitpin"
                        else -> nobitex to "Nobitex"
                    }
                }
            }
        }
        if (series.points.isEmpty()) return@coroutineScope emptyHistory()
        AssetHistoryResult(
            points = series.points,
            sourceLabel = "$provider$sourceSuffix",
            isRealData = true,
            dailyPoints = range == TimeRange.M1 || range == TimeRange.Y1,
            rangeHigh = series.highestHigh,
            rangeLow = series.lowestLow
        )
    }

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
     * The domestic gold-token quote for `XAU_OZ`, with its attribution: the first of Bitpin `PAXG`,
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

    companion object {
        internal fun parseNumeric(raw: String?): Double? = ProviderParsing.parseNumeric(raw)

        /** Most cross-rate days one chart may ask for (1M daily = 31, 1Y weekly = 53). */
        private const val MAX_HISTORY_FX_DAYS = 60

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

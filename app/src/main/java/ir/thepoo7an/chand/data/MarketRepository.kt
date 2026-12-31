package ir.thepoo7an.chand.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.alerts.PriceAlertNotifier
import ir.thepoo7an.chand.alerts.PriceAlertScheduler
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.AndroidApkPackageInspector
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.GoldUnitBenchmark
import ir.thepoo7an.chand.network.HistoryNormalizer
import ir.thepoo7an.chand.network.InFlightRequestDeduplicator
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.NetworkAvailability
import ir.thepoo7an.chand.network.PriceEvidence
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.RemoteConfigService
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.UserCurrencyRegistry
import ir.thepoo7an.chand.util.AppLog
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class MarketSyncResult(
    val assets: List<MarketAsset>,
    val updatedAtMillis: Long,
    val sourceSummary: String,
    val freshness: DataFreshness = DataFreshness.CACHED
) {
    val isLive: Boolean
        get() = freshness == DataFreshness.LIVE || freshness == DataFreshness.DELAYED
}

class MarketRepository(
    private val context: Context,
    private val prefsRepo: PreferencesRepository,
    private val remote: MarketDataSource = MarketRemoteDataSource(health = ProviderHealth.registry),
    private val updateService: AppUpdateService = AppUpdateService(
        apkInspector = AndroidApkPackageInspector(context)
    ),
    private val remoteConfigService: RemoteConfigService = RemoteConfigService(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    /** Cooldown bookkeeping shared with [remote]; `null` disables it for a standalone repository. */
    private val providerHealth: ProviderHealthRegistry? = ProviderHealth.registry,
    /** On-device USD/USDT pairs for the spread chart; written only from live refreshes. */
    val spreadStore: SpreadSampleStore = SpreadSampleStore { File(context.filesDir, "spread_samples.json") },
    /**
     * On-device record of the prices live refreshes published (source time + price per asset, last 26 hours):
     * the row sparklines of assets without a same-instrument source series, and the part of a 24H chart the
     * source's intraday data does not cover. Written only from live refreshes.
     */
    val priceSampleStore: PriceSampleStore = PriceSampleStore { File(context.filesDir, "price_samples.json") },
    /** Redraws every home-screen widget. Replaceable only so tests can observe when it runs. */
    private val widgetUpdater: suspend () -> Unit = { WidgetSyncCoordinator.updateAllWidgets(context) },
    /** Runs widget redraws the caller chose not to wait for; lives as long as the repository. */
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val historyCacheDir by lazy { File(context.filesDir, "history_cache").apply { mkdirs() } }
    private val refreshDeduplicator = InFlightRequestDeduplicator<String, MarketSyncResult>()
    private val historyDeduplicator = InFlightRequestDeduplicator<String, AssetHistoryResult>()

    val preferencesFlow: Flow<AppPreferences> = prefsRepo.preferencesFlow
    val remoteConfigFlow: Flow<RemoteAppConfig> = prefsRepo.remoteConfigFlow
    val priceAlertsFlow: Flow<List<PriceAlert>> = prefsRepo.priceAlertsFlow
    val portfolioHoldingsFlow: Flow<List<PortfolioHolding>> = prefsRepo.portfolioHoldingsFlow
    val providerHealthFlow: Flow<List<ProviderHealthRecord>> = prefsRepo.providerHealthFlow

    suspend fun loadCached(): CachedMarketSnapshot? = prefsRepo.loadCachedSnapshot()

    suspend fun hydrateLiveConfig(): RemoteAppConfig = prefsRepo.hydrateLiveConfig()

    /**
     * @param manualBypass true when the user asked for this refresh. Each provider that is cooling down
     * then gets exactly one bypass attempt (rate limited, at most one grant a minute); a second 403/451
     * restarts its window. The grant is issued *after* the persisted health is restored, so a tap works
     * even in a fresh process that has not learned about the cooldown yet.
     */
    /**
     * @param awaitWidgetUpdate false lets the caller (the on-screen list) get the new prices as soon as they
     * are saved, while the home-screen widgets redraw in the background. Workers keep the default true: they
     * must not report done before the widgets show the new prices. Inside a coalesced refresh the first
     * caller's choice applies.
     */
    suspend fun refreshMarket(manualBypass: Boolean = false, awaitWidgetUpdate: Boolean = true): MarketSyncResult =
        refreshDeduplicator.execute("refresh") {
            // The cycle bookkeeping lives inside the single-flight block: a caller that joins a refresh already
            // in flight must not wipe that cycle's per-cycle state (beginCycle) or settle it twice (finishCycle).
            providerHealth?.beginCycle()
            try {
                // One logical market cycle, whatever the number of HTTP calls under it (and one record for a
                // caller that only joined a cycle somebody else started, with zero calls of its own).
                TrafficContext.withOperation(
                    kind = TrafficOperationKind.MARKET_REFRESH,
                    origin = TrafficContext.origin()
                ) { _ ->
                    runRefreshCycle(manualBypass, awaitWidgetUpdate)
                }
            } finally {
                // Decide first whether these failures belong to the providers or to the connection, then persist
                // the settled picture, then drop whatever of this cycle's bypass grants was not spent - a grant
                // belongs to the tap that created it and must never be inherited by a background cycle.
                providerHealth?.finishCycle(deviceOnline = NetworkAvailability.isOnline(context))
                providerHealth?.clearManualAttempts()
                runCatching { providerHealth?.snapshot()?.let { prefsRepo.saveProviderHealth(it) } }
                    .onFailure { AppLog.w("Could not persist provider health", it) }
            }
        }

    /** One refresh cycle. Only [refreshMarket] calls it, inside its single-flight block. */
    private suspend fun runRefreshCycle(manualBypass: Boolean, awaitWidgetUpdate: Boolean): MarketSyncResult {
        NetworkTrafficRecorder.count(TrafficCounter.SNAPSHOT_REFRESH_EXECUTED, TrafficContext.origin())
        // The cooldown of a blocked provider must survive the process (the widget worker starts a
        // fresh one every 15 minutes), so the recorded health is reloaded at the start of every cycle
        // and written back after it - whatever the outcome. This stays inside the single-flight block
        // so a burst of concurrent refresh requests still performs exactly one cycle.
        runCatching { providerHealth?.restore(prefsRepo.loadProviderHealth()) }
            .onFailure { AppLog.w("Could not restore provider health", it) }
        if (manualBypass) {
            providerHealth?.grantManualAttempts()
        }
        prefsRepo.hydrateLiveConfig()
        // The user's added fiats must be known before the fetch builds its rows (see UserCurrencyRegistry).
        runCatching { UserCurrencyRegistry.setCodes(prefsRepo.getPreferences().userFiatCodes) }
            .onFailure { AppLog.w("Could not hydrate the user's fiats", it) }
        // Both holders are process-wide and are read where no coroutine is available (widget, alerts).
        runCatching { prefsRepo.hydrateDataSaverMode() }
            .onFailure { AppLog.w("Could not hydrate the data saver mode", it) }
        val cached = prefsRepo.loadCachedSnapshot()
        val cachedAssetsById = cached?.assets?.associateBy { it.id }.orEmpty()
        val lastKnownUsd = cachedAssetsById["USD"]?.priceToman?.takeIf { it > 1_000.0 }
        val result = remote.fetchLiveMarket(
            lastKnownUsdToman = lastKnownUsd,
            cachedAssetsById = cachedAssetsById
        )
        if (result.isLive && result.assets.isNotEmpty()) {
            return publishLiveSnapshot(result, cachedAssetsById, awaitWidgetUpdate)
        }

        if (result.freshness == DataFreshness.CACHED && result.assets.isNotEmpty()) {
            return MarketSyncResult(
                assets = result.assets,
                updatedAtMillis = result.fetchedAtMillis,
                sourceSummary = result.sourceSummary,
                freshness = DataFreshness.CACHED
            )
        }

        if (cached != null && cached.assets.isNotEmpty()) {
            return markStoredSnapshot(cached)
        }

        // Nothing live and no usable cache: count it, and roll back a remote config that keeps
        // failing so the built-in endpoints get a chance on the next refresh.
        val rolledBack = runCatching {
            prefsRepo.recordMarketRefreshOutcome(success = false)
        }.onFailure { AppLog.w("Could not record the market refresh failure", it) }.getOrDefault(false)
        if (rolledBack) {
            updateAllWidgets()
        }

        val fallback = MarketPriceMapper.offlineReferenceCatalog()
        return MarketSyncResult(
            assets = fallback.assets,
            updatedAtMillis = fallback.updatedAtMillis,
            sourceSummary = fallback.sourceSummary,
            freshness = DataFreshness.UNAVAILABLE
        )
    }

    /**
     * A live answer: check the gold and coin rows against the benchmark, record this refresh's observations,
     * give every row without a source series its own recorded 24h line, persist the snapshot, record the
     * spread pair, reset the live-config failure streak, then tell the alerts and repaint the widgets.
     */
    private suspend fun publishLiveSnapshot(
        result: RemoteFetchResult,
        cachedAssetsById: Map<String, MarketAsset>,
        awaitWidgetUpdate: Boolean
    ): MarketSyncResult {
        // Gold/coin quotes are cross-checked against the XAU/USD benchmark before anything is
        // published: a unit mix-up must be visible, never silently displayed as a real price.
        val checkedAssets = GoldUnitBenchmark.flagUnitMixups(result.assets)
            .map { it.copy(servedFromCacheAtMillis = 0L) }
        // Record what this refresh observed, then give every row without a source series its own recorded
        // 24h line. A row whose series could not be fetched keeps the line it showed (never blanked).
        val nowSec = clockMillis() / 1000L
        val samples = runCatching { priceSampleStore.record(checkedAssets, nowSec) }
            .onFailure { AppLog.w("Could not record price samples", it) }
            .getOrElse { priceSampleStore.cached().orEmpty() }
        val verifiedAssets = PriceSamplePolicy.withSparklines(checkedAssets, samples, cachedAssetsById, nowSec)
        val snapshot = CachedMarketSnapshot(
            assets = verifiedAssets,
            updatedAtMillis = result.fetchedAtMillis,
            sourceSummary = result.sourceSummary,
            freshness = result.freshness
        )
        prefsRepo.saveCachedSnapshot(snapshot)
        SpreadSamplePolicy.pairFrom(verifiedAssets, result.fetchedAtMillis)?.let { pair ->
            runCatching { spreadStore.record(pair, nowMillis = clockMillis()) }
                .onFailure { AppLog.w("Could not record the USD/USDT spread sample", it) }
    }
    // Any live snapshot proves the active (possibly remote) config still works.
    runCatching { prefsRepo.recordMarketRefreshOutcome(success = true) }
        .onFailure { AppLog.w("Could not reset the live-config failure streak", it) }
    evaluateAndNotifyAlerts(verifiedAssets)
    if (awaitWidgetUpdate) {
        updateAllWidgets()
    } else {
        // The snapshot is already saved, so a widget redraw started now reads these prices.
        backgroundScope.launch {
            runCatching { updateAllWidgets() }
                .onFailure { AppLog.w("Background widget update failed", it) }
        }
    }
    return MarketSyncResult(
        assets = verifiedAssets,
        updatedAtMillis = result.fetchedAtMillis,
        sourceSummary = result.sourceSummary,
        freshness = result.freshness
    )
    }

    /**
     * No live answer, but a stored snapshot worth showing: every row is marked as served from it, and the
     * quotes keep their own verdict - a stale quote must not become "CACHED" (which reads as "fine") and a
     * fresh-looking row must not be implied.
     */
    private fun markStoredSnapshot(cached: CachedMarketSnapshot): MarketSyncResult {
        val cachedMarked = cached.assets.map { asset ->
            // The quotes keep their own verdict; that this price was served from a stored snapshot is
            // recorded separately, so a stale quote cannot become "CACHED" (which reads as "fine") and
            // a fresh-looking row cannot be implied.
            val evidence = PriceEvidence.derive(
                asset = asset,
                nowMillis = clockMillis(),
                maxAgeMillis = MarketValidationConfig.liveMaxAgeMillisFor(asset.category),
                servedFromCacheAtMillis = cached.updatedAtMillis
            )
            asset.copy(
                freshness = evidence.status,
                servedFromCacheAtMillis = cached.updatedAtMillis
            )
    }
    return MarketSyncResult(
        assets = cachedMarked,
        updatedAtMillis = cached.updatedAtMillis,
        sourceSummary = cached.sourceSummary,
        freshness = DataFreshness.CACHED
    )
    }

    /**
     * The chart series of [asset] over [range].
     *
     * Reliability rules (the "charts disappear after the app was in the background" bug):
     * - a fresh series replaces the cached one only when it carries at least two real points;
     * - when the fetch fails, comes back empty, or is cancelled underneath this caller (a shared in-flight
     *   request another screen gave up on), the last good cached series is returned, whatever its age;
     * - for 24H, this device's own recorded observations ([priceSampleStore]) fill the hours the source's
     *   intraday data does not cover (crypto candles already cover the whole day and are used alone).
     */
    suspend fun fetchHistory(
        asset: MarketAsset,
        range: TimeRange,
        forceRefresh: Boolean = false,
        /**
         * `false` while the data saver holds a long-range chart back: only the cached series (whatever its
         * age) is returned and nothing is downloaded until the user asks for it.
         */
        allowNetwork: Boolean = true
    ): AssetHistoryResult = withContext(Dispatchers.IO) {
        val cacheFile = File(historyCacheDir, "${asset.id}_${range.name}.json")
        val ttlMillis = if (range == TimeRange.H24) HISTORY_H24_CACHE_TTL_MS else HISTORY_MULTI_DAY_CACHE_TTL_MS
        val nowMillis = clockMillis()
        val nowSec = nowMillis / 1000L
        val cached = readHistoryCache(cacheFile)?.takeIf { it.isRealData }?.let { c ->
            val normalized = HistoryNormalizer.normalize(points = c.points, category = asset.category, range = range)
            val cacheAgeMillis = nowMillis - c.cachedAtMillis
            val ranged = if (range == TimeRange.H24 && cacheAgeMillis > TimeRange.H24.lookbackSeconds * 1000L) {
                HistoryNormalizer.filterToRange(normalized, range, nowSec)
            } else {
                normalized
            }
            c.copy(points = ranged)
        }?.takeIf { it.points.size >= 2 }

        if (!allowNetwork) {
            return@withContext withRecordedSamples(
                asset,
                range,
                cached ?: AssetHistoryResult(points = emptyList(), sourceLabel = "", isRealData = false)
            )
        }

        if (!forceRefresh && cached != null) {
            val age = clockMillis() - cached.cachedAtMillis
            if (age in 0..ttlMillis) {
                NetworkTrafficRecorder.count(TrafficCounter.HISTORY_CACHE_HIT, TrafficContext.origin())
                return@withContext withRecordedSamples(asset, range, cached)
            }
        }

        NetworkTrafficRecorder.count(TrafficCounter.HISTORY_CACHE_MISS, TrafficContext.origin())
        val dedupeKey = "${asset.id}|${range.name}"
        val fresh: AssetHistoryResult? = try {
            TrafficContext.withOperation(
                kind = TrafficOperationKind.HISTORY_LOAD,
                origin = TrafficContext.origin()
            ) { _ ->
                historyDeduplicator.execute(dedupeKey) {
                    val freshRaw = remote.fetchAssetHistory(asset, range)
                    if (freshRaw.isRealData) {
                        freshRaw.copy(
                            points = HistoryNormalizer.normalize(
                                points = freshRaw.points,
                                category = asset.category,
                                range = range
                            )
                        )
                    } else {
                        freshRaw
                    }
                }
            }
        } catch (ce: CancellationException) {
            // Our own cancellation propagates; a shared request cancelled by its other waiter is a failure.
            currentCoroutineContext().ensureActive()
            AppLog.w("History request for ${asset.id} ${range.name} was cancelled underneath; using the last good series")
            null
        } catch (t: Throwable) {
            AppLog.w("History request for ${asset.id} ${range.name} failed; using the last good series", t)
            null
        }

        if (fresh != null && fresh.isRealData && fresh.points.size >= 2) {
            val toSave = fresh.copy(cachedAtMillis = clockMillis())
            writeHistoryCache(cacheFile, toSave)
            return@withContext withRecordedSamples(asset, range, toSave)
        }
        if (cached != null) {
            return@withContext withRecordedSamples(asset, range, cached)
        }
        withRecordedSamples(asset, range, fresh ?: AssetHistoryResult(points = emptyList(), sourceLabel = "", isRealData = false))
    }

    /** Adds this device's recorded observations to a 24H series (see [fetchHistory]). */
    private suspend fun withRecordedSamples(
        asset: MarketAsset,
        range: TimeRange,
        result: AssetHistoryResult
    ): AssetHistoryResult {
        if (range != TimeRange.H24) return result
        // Derived fiats (USD candles / daily cross rate) already cover the whole day, like the dollar itself.
        val derivedFx = result.sourceLabel == ir.thepoo7an.chand.network.FiatCrossRates.DERIVED_SOURCE_LABEL
        if ((asset.category == AssetCategory.CRYPTO || asset.id == "USD" || derivedFx) && result.points.size >= 2) return result
        val nowSec = clockMillis() / 1000L
        val samples = priceSampleStore.cached() ?: runCatching { priceSampleStore.load(nowSec) }.getOrDefault(emptyMap())
        val recorded = PriceSamplePolicy.pointsFor(samples, asset.id, nowSec)
        if (recorded.isEmpty()) return result
        val merged = PriceSamplePolicy.mergeIntoHistory(result.points, recorded)
        if (merged.size == result.points.size) return result
        return result.copy(
            points = merged,
            sourceLabel = if (result.points.isEmpty()) DEVICE_SAMPLES_LABEL else result.sourceLabel,
            isRealData = merged.isNotEmpty()
        )
    }

    private fun readHistoryCache(file: File): AssetHistoryResult? = runCatching {
        if (!file.exists()) return null
        json.decodeFromString<AssetHistoryResult>(file.readText())
    }.getOrNull()

    private fun writeHistoryCache(file: File, result: AssetHistoryResult) {
        runCatching { file.writeText(json.encodeToString(result)) }
    }

    suspend fun togglePin(assetId: String) {
        prefsRepo.togglePin(assetId)
        updateAllWidgets()
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        prefsRepo.setThemeMode(mode)
        updateAllWidgets()
    }

    suspend fun setLanguage(language: AppLanguage) {
        prefsRepo.setLanguage(language)
        updateAllWidgets()
    }

    suspend fun setUsePersianDigits(enabled: Boolean) {
        prefsRepo.setUsePersianDigits(enabled)
        updateAllWidgets()
    }

    suspend fun setIsGridView(isGrid: Boolean) = prefsRepo.setIsGridView(isGrid)

    suspend fun setRefreshInterval(seconds: Int) = prefsRepo.setRefreshInterval(seconds)

    suspend fun setWidgetTranslucent(enabled: Boolean) {
        prefsRepo.setWidgetTranslucent(enabled)
        updateAllWidgets()
    }

    suspend fun setWidgetOpacityPercent(percent: Int) {
        prefsRepo.setWidgetOpacityPercent(percent)
        updateAllWidgets()
    }

    suspend fun setWidgetHeroAssetId(assetId: String) {
        prefsRepo.setWidgetHeroAssetId(assetId)
        updateAllWidgets()
    }

    suspend fun setGithubRepoSlug(slug: String) {
        prefsRepo.setGithubRepoSlug(slug)
    }

    suspend fun setLiveConfigUrl(url: String) {
        prefsRepo.setLiveConfigUrl(url)
    }

    suspend fun setDismissedLiveNoticeId(id: String) {
        prefsRepo.setDismissedLiveNoticeId(id)
    }

    suspend fun setDismissedUpdateTag(tag: String) {
        prefsRepo.setDismissedUpdateTag(tag)
    }

    suspend fun setShowSupportCard(enabled: Boolean) {
        prefsRepo.setShowSupportCard(enabled)
    }

    suspend fun toggleComparisonAsset(assetId: String): Set<String> =
        prefsRepo.toggleComparisonAsset(assetId)

    suspend fun setHideUnpricedCategories(enabled: Boolean) {
        prefsRepo.setHideUnpricedCategories(enabled)
    }

    suspend fun setPortfolioHideBalances(hidden: Boolean) {
        prefsRepo.setPortfolioHideBalances(hidden)
    }

    suspend fun setGoldCalcDefaults(
        wage: String,
        profit: String,
        tax: String,
        is24K: Boolean
    ) {
        prefsRepo.setGoldCalcDefaults(wage, profit, tax, is24K)
    }

    suspend fun setWidgetInstanceAssets(appWidgetId: Int, assetIds: List<String>) {
        prefsRepo.setWidgetInstanceAssets(appWidgetId, assetIds)
        updateAllWidgets()
    }

    suspend fun clearWidgetInstanceAssets(appWidgetId: Int) {
        prefsRepo.clearWidgetInstanceAssets(appWidgetId)
        updateAllWidgets()
    }

    suspend fun getPortfolioHoldings(): List<PortfolioHolding> = prefsRepo.getPortfolioHoldings()

    suspend fun savePortfolioHoldings(holdings: List<PortfolioHolding>) {
        prefsRepo.savePortfolioHoldings(holdings)
    }

    /**
     * Stores the data saver setting and re-applies it to the periodic background jobs (an hour with
     * "always", 15 minutes otherwise; see [DataSaverPolicy.backgroundIntervalMinutes]).
     */
    suspend fun setDataSaverMode(mode: DataSaverMode) {
        prefsRepo.setDataSaverMode(mode)
        DataSaverModeHolder.lastKnown = mode
        runCatching { PriceAlertScheduler.syncSchedule(context, prefsRepo.getPriceAlerts(), mode) }
            .onFailure { AppLog.w("Could not reschedule price alerts for the data saver", it) }
        runCatching {
            if (WidgetSyncCoordinator.hasAnyActiveWidgets(context)) {
                WidgetSyncCoordinator.schedulePeriodicWidgetSync(context, mode)
            }
        }.onFailure { AppLog.w("Could not reschedule the widget refresh for the data saver", it) }
    }

    suspend fun getPriceAlerts(): List<PriceAlert> = prefsRepo.getPriceAlerts()

    suspend fun savePriceAlerts(alerts: List<PriceAlert>) {
        prefsRepo.savePriceAlerts(alerts)
        PriceAlertScheduler.syncSchedule(context, alerts)
    }

    fun syncAlertSchedule(alerts: List<PriceAlert>) {
        PriceAlertScheduler.syncSchedule(context, alerts)
    }

    suspend fun sendTestAlert(): Boolean {
        val prefs = prefsRepo.getPreferences()
        return PriceAlertNotifier.postTestNotification(context, prefs)
    }

    suspend fun setAlertQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        prefsRepo.setAlertQuietHours(enabled, startHour, endHour)
    }

    suspend fun setAlertsSnoozedUntil(untilMillis: Long) {
        prefsRepo.setAlertsSnoozedUntil(untilMillis)
    }

    suspend fun setPinnedIds(assetIds: Set<String>) {
        prefsRepo.setPinnedIds(assetIds)
    }

    /**
     * Adds a searchable fiat to the user's list and pins it, so it shows on the market screen at once.
     * Only codes in the bundled catalog are accepted; the registry is updated before the refresh runs.
     */
    suspend fun addUserFiat(code: String) {
        prefsRepo.setUserFiatCodes(prefsRepo.getPreferences().userFiatCodes + code.trim().uppercase())
        val codes = prefsRepo.getPreferences().userFiatCodes
        UserCurrencyRegistry.setCodes(codes)
        val accepted = UserCurrencyRegistry.clean(setOf(code))
        if (accepted.isNotEmpty()) {
            prefsRepo.setPinnedIds(prefsRepo.getPreferences().pinnedIds + accepted)
        }
    }

    private suspend fun evaluateAndNotifyAlerts(assets: List<MarketAsset>) {
        val alerts = runCatching { prefsRepo.getPriceAlerts() }.getOrDefault(emptyList())
        if (alerts.none { it.isEnabled }) return
        val nowMillis = clockMillis()
        val outcome = PriceAlertEvaluator.evaluate(alerts, assets, nowMillis)
        if (outcome.updatedAlerts != alerts) {
            prefsRepo.savePriceAlerts(outcome.updatedAlerts)
        }
        if (outcome.triggeredMatches.isNotEmpty()) {
            val prefs = prefsRepo.getPreferences()
            val suppressed = ir.thepoo7an.chand.alerts.AlertQuietHours.shouldSuppressNotification(
                nowMillis = nowMillis,
                quietHoursEnabled = prefs.alertQuietHoursEnabled,
                startHour = prefs.alertQuietStartHour,
                endHour = prefs.alertQuietEndHour,
                snoozedUntilMillis = prefs.alertsSnoozedUntilMillis
            )
            if (!suppressed) {
                val assetsById = assets.associateBy { it.id }
                outcome.triggeredMatches.forEach { match ->
                    PriceAlertNotifier.postAlertNotification(
                        context = context,
                        match = match,
                        asset = assetsById[match.alert.assetId],
                        prefs = prefs
                    )
                }
            }
        }
    }

    suspend fun syncLiveConfig(
        repoSlug: String,
        customUrl: String
    ): RemoteConfigSyncResult = TrafficContext.withOperation(
        kind = TrafficOperationKind.LIVE_CONFIG_SYNC,
        origin = TrafficOrigin.LIVE_CONFIG
    ) { _ ->
        prefsRepo.hydrateLiveConfig()
        val result = remoteConfigService.fetchLiveConfig(
            repoSlug = repoSlug,
            customConfigUrl = customUrl
        )
        if (result is RemoteConfigSyncResult.Applied) {
            val applied = prefsRepo.saveLiveConfig(result.config, result.syncedAtMillis)
            if (applied) {
                updateAllWidgets()
            } else {
                // Expired publications and versions that already caused a rollback are suppressed.
                return@withOperation RemoteConfigSyncResult.Error("config_suppressed")
            }
        }
        result
    }

    suspend fun resetLiveConfig() {
        prefsRepo.resetLiveConfig()
        updateAllWidgets()
    }

    suspend fun checkForUpdate(repoSlug: String): AppUpdateState =
        updateService.checkForUpdate(repoSlug)

    suspend fun downloadUpdateApk(
        info: AppUpdateInfo,
        destinationFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = updateService.downloadApk(
        downloadUrl = info.downloadUrl,
        destinationFile = destinationFile,
        expectedSizeBytes = info.matchedApkSizeBytes,
        expectedSha256 = info.expectedSha256,
        expectedPackageName = info.expectedPackageName,
        expectedVersionCode = info.latestVersionCode,
        currentVersionCode = info.currentVersionCode,
        onProgress = onProgress
    )

    private suspend fun updateAllWidgets() {
        widgetUpdater()
    }

    companion object {
        const val HISTORY_H24_CACHE_TTL_MS = 3L * 60L * 1000L

        /** Source label of a 24H series made only of this device's recorded observations. */
        const val DEVICE_SAMPLES_LABEL = "Device"
        const val HISTORY_MULTI_DAY_CACHE_TTL_MS = 20L * 60L * 1000L
    }
}

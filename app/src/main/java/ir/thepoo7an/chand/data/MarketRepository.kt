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
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.AndroidApkPackageInspector
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.network.AppUpdateState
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
import ir.thepoo7an.chand.util.AppLog
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CoroutineScope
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
                runRefreshCycle(manualBypass, awaitWidgetUpdate)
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
        val cached = prefsRepo.loadCachedSnapshot()
        val cachedAssetsById = cached?.assets?.associateBy { it.id }.orEmpty()
        val lastKnownUsd = cachedAssetsById["USD"]?.priceToman?.takeIf { it > 1_000.0 }
        val result = remote.fetchLiveMarket(
            lastKnownUsdToman = lastKnownUsd,
            cachedAssetsById = cachedAssetsById
        )
        if (result.isLive && result.assets.isNotEmpty()) {
            // Gold/coin quotes are cross-checked against the XAU/USD benchmark before anything is
            // published: a unit mix-up must be visible, never silently displayed as a real price.
            val verifiedAssets = GoldUnitBenchmark.flagUnitMixups(result.assets)
                .map { it.copy(servedFromCacheAtMillis = 0L) }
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

        if (result.freshness == DataFreshness.CACHED && result.assets.isNotEmpty()) {
            return MarketSyncResult(
                assets = result.assets,
                updatedAtMillis = result.fetchedAtMillis,
                sourceSummary = result.sourceSummary,
                freshness = DataFreshness.CACHED
            )
        }

        if (cached != null && cached.assets.isNotEmpty()) {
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

    suspend fun fetchHistory(
        asset: MarketAsset,
        range: TimeRange,
        forceRefresh: Boolean = false
    ): AssetHistoryResult = withContext(Dispatchers.IO) {
        val cacheFile = File(historyCacheDir, "${asset.id}_${range.name}.json")
        val ttlMillis = if (range == TimeRange.H24) HISTORY_H24_CACHE_TTL_MS else HISTORY_MULTI_DAY_CACHE_TTL_MS
        val cached = readHistoryCache(cacheFile)

        if (!forceRefresh && cached != null && cached.isRealData) {
            val normalizedCached = cached.copy(
                points = HistoryNormalizer.normalize(
                    points = cached.points,
                    category = asset.category,
                    range = range
                )
            )
            if (normalizedCached.points.size >= 2) {
                val age = clockMillis() - normalizedCached.cachedAtMillis
                if (age in 0..ttlMillis) {
                    return@withContext normalizedCached
                }
            }
        }

        val dedupeKey = "${asset.id}|${range.name}"
        historyDeduplicator.execute(dedupeKey) {
            val freshRaw = remote.fetchAssetHistory(asset, range)
            val fresh = if (freshRaw.isRealData) {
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
            if (fresh.isRealData && fresh.points.size >= 2) {
                val toSave = fresh.copy(cachedAtMillis = clockMillis())
                writeHistoryCache(cacheFile, toSave)
                return@execute toSave
            }

            if (cached != null && cached.isRealData) {
                val normalizedCached = cached.copy(
                    points = HistoryNormalizer.normalize(
                        points = cached.points,
                        category = asset.category,
                        range = range
                    )
                )
                if (normalizedCached.points.size >= 2) {
                    return@execute normalizedCached
                }
            }

            fresh
        }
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

    private suspend fun evaluateAndNotifyAlerts(assets: List<MarketAsset>) {
        val alerts = runCatching { prefsRepo.getPriceAlerts() }.getOrDefault(emptyList())
        if (alerts.none { it.isEnabled }) return
        val outcome = PriceAlertEvaluator.evaluate(alerts, assets, clockMillis())
        if (outcome.updatedAlerts != alerts) {
            prefsRepo.savePriceAlerts(outcome.updatedAlerts)
        }
        if (outcome.triggeredMatches.isNotEmpty()) {
            val prefs = prefsRepo.getPreferences()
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

    suspend fun syncLiveConfig(
        repoSlug: String,
        customUrl: String
    ): RemoteConfigSyncResult {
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
                return RemoteConfigSyncResult.Error("config_suppressed")
            }
        }
        return result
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
        const val HISTORY_MULTI_DAY_CACHE_TTL_MS = 20L * 60L * 1000L
    }
}

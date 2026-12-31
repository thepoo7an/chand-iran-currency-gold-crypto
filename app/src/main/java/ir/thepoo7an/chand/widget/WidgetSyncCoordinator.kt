package ir.thepoo7an.chand.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.data.SnapshotPolicy
import ir.thepoo7an.chand.network.GoldUnitBenchmark
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.network.AndroidNetworkCostSource
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.InFlightRequestDeduplicator
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.NetworkAvailability
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.UserCurrencyRegistry
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates instant widget & market updates whenever the device connects to the internet.
 * Uses a persistent default NetworkCallback while the process is alive, schedules a one-shot
 * `JobScheduler` task with NETWORK_TYPE_ANY while offline so Android wakes the widget sync the
 * moment connectivity returns, and keeps the 15-minute periodic refresh in a **persisted
 * WorkManager** job so it survives reboots.
 */
object WidgetSyncCoordinator {

    val CONNECTIVITY_JOB_ID: Int get() = WidgetSyncSchedule.CONNECTIVITY_JOB_ID
    val PERIODIC_WORK_NAME: String get() = WidgetSyncSchedule.PERIODIC_WORK_NAME
    internal val PERIODIC_SYNC_INTERVAL_MINUTES: Long
        get() = WidgetSyncSchedule.PERIODIC_SYNC_INTERVAL_MINUTES
    /**
     * Floor between two **successful** widget syncs.
     *
     * The platform delivers `APPWIDGET_UPDATE` once per provider and the app registers five of them, so a
     * single periodic alarm can arrive as five broadcasts within the same second; a screen-on, a
     * capability change or the periodic worker can land on top of that. Eight seconds was far too short
     * to absorb those bursts — each one re-ran a full multi-provider cycle over the radio. A minute keeps
     * the widget honest while collapsing the duplicates, and [SnapshotPolicy.shouldRunWidgetSync] adds the
     * snapshot brake on top. User actions call with `force = true` and are never delayed.
     */
    private const val MIN_SYNC_GAP_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncDeduplicator = InFlightRequestDeduplicator<String, Boolean>()
    private val lastSyncElapsedMs = AtomicLong(0L)
    /** Emitted when the device comes back from offline; the in-app polling loop collects it. */
    val networkRestoredEvents: SharedFlow<Long> get() = WidgetConnectivity.networkRestoredEvents

    fun isOnline(context: Context): Boolean = WidgetConnectivity.isOnline(context)

    fun registerConnectivityMonitor(context: Context) {
        WidgetConnectivity.register(context, connectivityListener)
    }

    /**
     * A genuine offline -> online transition forces a sync; a capability change on a network that was
     * already up only revalidates, and the data saver still gets its say on that one.
     */
    private val connectivityListener = object : WidgetConnectivity.Listener {
        override fun onConnected(appContext: Context, restoredFromOffline: Boolean) {
            scope.launch {
                val prefsRepo = PreferencesRepository(appContext)
                val snapshot = prefsRepo.loadCachedSnapshot()

                if (restoredFromOffline) {
                    syncWidgetsNow(appContext, force = true)
                } else if (
                    SnapshotPolicy.shouldRevalidate(snapshot?.updatedAtMillis, System.currentTimeMillis()) &&
                    // A capability change on mobile data is not a reason to spend it: the saver's hourly rule applies.
                    !shouldSkipBackgroundRefresh(appContext, prefsRepo, snapshot?.updatedAtMillis)
                ) {
                    syncWidgetsNow(appContext, force = false)
                }
            }
        }

        override fun onLost(appContext: Context) {
            schedulePendingConnectivitySync(appContext)
        }
    }

    /**
     * The data saver's rule for a background refresh (the periodic widget job, a capability change): `true`
     * when this run should leave the network alone because the saver is active and the prices are younger
     * than an hour. A manual refresh never asks. Never throws; when the setting cannot be read the run goes
     * ahead, as before the saver existed.
     */
    suspend fun shouldSkipBackgroundRefresh(
        context: Context,
        prefsRepo: PreferencesRepository = PreferencesRepository(context.applicationContext),
        lastSuccessfulRefreshMillis: Long? = null
    ): Boolean = runCatching {
        val mode = prefsRepo.getPreferences().dataSaverMode
        if (mode == DataSaverMode.OFF) return@runCatching false
        val last = lastSuccessfulRefreshMillis ?: prefsRepo.loadCachedSnapshot()?.updatedAtMillis
        DataSaverPolicy.shouldSkipBackgroundRefresh(
            mode = mode,
            cost = AndroidNetworkCostSource.read(context.applicationContext),
            lastSuccessfulRefreshMillis = last,
            nowMillis = System.currentTimeMillis()
        )
    }.onFailure {
        AppLog.w("Could not evaluate the data saver; refreshing as usual", it)
    }.getOrDefault(false)

    fun triggerAsyncWidgetSync(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        scope.launch {
            syncWidgetsNow(appContext, force = force)
        }
    }

    fun hydrateLiveConfigAsync(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val prefsRepo = PreferencesRepository(appContext)
            runCatching { prefsRepo.hydrateLiveConfig() }
            runCatching { UserCurrencyRegistry.setCodes(prefsRepo.getPreferences().userFiatCodes) }
            // The schedulers read DataSaverModeHolder synchronously, so it is filled here instead of as a
            // side effect of every preferences emission.
            runCatching { prefsRepo.hydrateDataSaverMode() }
        }
    }

    fun refreshWidgetsOnStartupIfNeeded(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val prefsRepo = PreferencesRepository(appContext)
            runCatching { prefsRepo.hydrateLiveConfig() }
            runCatching { prefsRepo.hydrateDataSaverMode() }
            if (!hasAnyActiveWidgets(appContext)) return@launch
            // Paint from cache first, then decide whether the cache is still worth trusting.
            updateAllWidgets(appContext)
            val snapshot = prefsRepo.loadCachedSnapshot()
            if (
                SnapshotPolicy.shouldRevalidate(snapshot?.updatedAtMillis, System.currentTimeMillis()) &&
                !shouldSkipBackgroundRefresh(appContext, prefsRepo, snapshot?.updatedAtMillis)
            ) {
                syncWidgetsNow(appContext, force = false)
            }
        }
    }

    suspend fun syncWidgetsNow(context: Context, force: Boolean = false): Boolean {
        val appContext = context.applicationContext
        if (!force && !isOnline(appContext)) {
            NetworkTrafficRecorder.count(TrafficCounter.WIDGET_SYNC_SKIPPED, TrafficOrigin.WIDGET_SYNC)
            WidgetConnectivity.markOffline()
            schedulePendingConnectivitySync(appContext)
            return false
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        if (!force && (nowElapsed - lastSyncElapsedMs.get()) < MIN_SYNC_GAP_MS) {
            NetworkTrafficRecorder.count(TrafficCounter.WIDGET_SYNC_SKIPPED, TrafficOrigin.WIDGET_SYNC)
            return true
        }

        // The widget sync fetches on its own (it does not go through MarketRepository), so this is where its
        // origin and its logical operation start. A caller that only joins a running sync gets a record with
        // zero calls of its own - which is exactly what happened.
        return TrafficContext.withOperation(
            kind = TrafficOperationKind.WIDGET_SYNC,
            origin = TrafficOrigin.WIDGET_SYNC
        ) { _ ->
        syncDeduplicator.execute("widget_sync") {
            // Hoisted out of the try: the failure path must be able to report the outcome too.
            val prefsRepo = PreferencesRepository(appContext)

            // Cache-first brake: when the persisted snapshot is younger than the soft TTL there is nothing
            // to fetch — repaint the widgets from it and leave the radio alone. Checked *before*
            // ProviderHealth.beginCycle() so a skipped cycle never touches cooldown bookkeeping, and
            // `lastSyncElapsedMs` is deliberately not advanced: it tracks real network syncs, so a repaint
            // can never delay the next genuine fetch.
            if (!force) {
                val freshest = runCatching { prefsRepo.loadCachedSnapshot() }.getOrNull()
                val shouldFetch = SnapshotPolicy.shouldRunWidgetSync(
                    force = false,
                    lastSyncElapsedMillis = lastSyncElapsedMs.get(),
                    nowElapsedMillis = SystemClock.elapsedRealtime(),
                    minGapMillis = MIN_SYNC_GAP_MS,
                    snapshotUpdatedAtMillis = freshest?.updatedAtMillis,
                    nowMillis = System.currentTimeMillis()
                )
                if (!shouldFetch) {
                    NetworkTrafficRecorder.count(TrafficCounter.WIDGET_SYNC_SKIPPED, TrafficOrigin.WIDGET_SYNC)
                    NetworkTrafficRecorder.count(TrafficCounter.SNAPSHOT_FRESH_SKIPPED, TrafficOrigin.WIDGET_SYNC)
                    updateAllWidgets(appContext)
                    return@execute true
                }
            }

            // This runs in a fresh process every 15 minutes, so the cooldown of a provider that refused
            // us must be reloaded before the cycle and written back after it - the same contract the
            // in-app refresh honours.
            runCatching { ProviderHealth.registry.restore(prefsRepo.loadProviderHealth()) }
                .onFailure { AppLog.w("Could not restore provider health for the widget sync", it) }
            ProviderHealth.registry.beginCycle()
            NetworkTrafficRecorder.count(TrafficCounter.WIDGET_SYNC_EXECUTED, TrafficOrigin.WIDGET_SYNC)
            try {
                // The live config first: it carries the version the memo keys are derived from, and the
                // sparkline seeding below has to use exactly the same keys the refresh will ask for.
                prefsRepo.hydrateLiveConfig()
                val cached = prefsRepo.loadCachedSnapshot()
                val cachedById = cached?.assets?.associateBy { it.id }.orEmpty()
                // This process is new, so the memo starts empty; hand it the 24h sparklines the snapshot we
                // just loaded already holds, or the cycle pays 1-3 network calls per symbol to redraw them.
                // See WidgetSparklineSeed for the (deliberately timid) age rule.
                val extrasMemo = LiveExtrasMemo().apply {
                    val seeds = WidgetSparklineSeed.plan(cached, System.currentTimeMillis())
                    for ((symbol, series) in seeds) {
                        seed(
                            key = LiveExtrasMemo.sparklineKey(
                                LiveConfigRegistry.currentConfig().configVersion,
                                symbol
                            ),
                            // The snapshot stores the same shape the mapper consumes (a price series), so
                            // nothing is converted and no timestamp is invented.
                            value = series,
                            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS
                        )
                    }
                }
                // Widgets read the same user-added fiats as the app; the registry is process-wide.
                runCatching { UserCurrencyRegistry.setCodes(PreferencesRepository(appContext).getPreferences().userFiatCodes) }
                val remote = MarketRemoteDataSource(
                    health = ProviderHealth.registry,
                    extrasMemo = extrasMemo
                )
                val lastUsd = cachedById["USD"]?.priceToman?.takeIf { it > 1_000.0 }
                val result = remote.fetchLiveMarket(
                    lastKnownUsdToman = lastUsd,
                    cachedAssetsById = cachedById
                )
                if (result.isLive && result.assets.isNotEmpty()) {
                    prefsRepo.saveCachedSnapshot(
                        CachedMarketSnapshot(
                            assets = GoldUnitBenchmark.flagUnitMixups(result.assets),
                            updatedAtMillis = result.fetchedAtMillis,
                            sourceSummary = result.sourceSummary,
                            freshness = result.freshness
                        )
                    )
                    lastSyncElapsedMs.set(SystemClock.elapsedRealtime())
                    cancelPendingConnectivitySync(appContext)
                    recordRefreshOutcome(prefsRepo, success = true)
                    updateAllWidgets(appContext)
                    true
                } else {
                    // A widget-only user never opens the app, so this path has to feed the same
                    // live-config self-healing counters the in-app refresh does.
                    val rolledBack = recordRefreshOutcome(prefsRepo, success = false)
                    schedulePendingConnectivitySync(appContext)
                    if (rolledBack) updateAllWidgets(appContext)
                    false
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLog.e("Widget sync failed; scheduling a connectivity retry", t)
                val rolledBack = recordRefreshOutcome(prefsRepo, success = false)
                schedulePendingConnectivitySync(appContext)
                if (rolledBack) updateAllWidgets(appContext)
                false
            } finally {
                ProviderHealth.registry.finishCycle(
                    deviceOnline = NetworkAvailability.isOnline(appContext)
                )
                runCatching { prefsRepo.saveProviderHealth(ProviderHealth.registry.snapshot()) }
                    .onFailure { AppLog.w("Could not persist provider health after the widget sync", it) }
            }
        }
        }
    }

    /**
     * Reports a widget-only refresh to the live-config failure streak. Returns `true` when this
     * failure tripped the self-healing rollback, so the caller can repaint with the default
     * endpoints. Never throws: a bookkeeping problem must not abort a widget sync.
     */
    private suspend fun recordRefreshOutcome(
        prefsRepo: PreferencesRepository,
        success: Boolean
    ): Boolean = runCatching {
        prefsRepo.recordMarketRefreshOutcome(success)
    }.onFailure {
        AppLog.w("Could not record the widget refresh outcome", it)
    }.getOrDefault(false)

    suspend fun hasAnyActiveWidgets(context: Context): Boolean =
        WidgetSyncSchedule.hasAnyActiveWidgets(context)

    fun schedulePendingConnectivitySync(context: Context) =
        WidgetSyncSchedule.schedulePendingConnectivitySync(context)

    fun cancelPendingConnectivitySync(context: Context) =
        WidgetSyncSchedule.cancelPendingConnectivitySync(context)

    fun schedulePeriodicWidgetSync(
        context: Context,
        dataSaverMode: DataSaverMode = DataSaverModeHolder.lastKnown
    ) = WidgetSyncSchedule.schedulePeriodicWidgetSync(context, dataSaverMode)

    fun cancelPeriodicWidgetSync(context: Context) =
        WidgetSyncSchedule.cancelPeriodicWidgetSync(context)

    fun ensurePeriodicSyncIfWidgetsExist(context: Context) =
        WidgetSyncSchedule.ensurePeriodicSyncIfWidgetsExist(context)

    suspend fun updateAllWidgets(context: Context) {
        val appContext = context.applicationContext
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
        val glanceManager = GlanceAppWidgetManager(appContext)

        WidgetBindings.all.forEach { binding ->
            val widget = binding.createWidget()
            val updatedIds = linkedSetOf<GlanceId>()

            if (appWidgetManager != null) {
                val boundIds = runCatching {
                    appWidgetManager.getAppWidgetIds(ComponentName(appContext, binding.receiverClass))
                }.getOrDefault(IntArray(0))

                for (appWidgetId in boundIds) {
                    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) continue
                    val glanceId = runCatching { glanceManager.getGlanceIdBy(appWidgetId) }.getOrNull()
                        ?: continue
                    updatedIds += glanceId
                    try {
                        widget.update(appContext, glanceId)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Guard against uninitialized WorkManager in isolated unit tests
                    }
                }
            }

            val knownGlanceIds = try {
                glanceManager.getGlanceIds(binding.widgetClass)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }

            if (knownGlanceIds.isEmpty() && updatedIds.isEmpty()) {
                try {
                    widget.updateAll(appContext)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
            } else {
                for (glanceId in knownGlanceIds) {
                    if (glanceId !in updatedIds) {
                        try {
                            widget.update(appContext, glanceId)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }

    fun listActiveWidgetInstances(context: Context): List<ir.thepoo7an.chand.ui.components.ActiveWidgetItem> {
        val appContext = context.applicationContext
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
            ?: return emptyList()
        val result = mutableListOf<ir.thepoo7an.chand.ui.components.ActiveWidgetItem>()
        val labelsByReceiver = mapOf(
            ChandSingleWidgetReceiver::class.java.name to ("ویجت تک‌نرخ" to "Hero Rate"),
            ChandWidgetReceiver::class.java.name to ("ویجت لیست" to "Watchlist"),
            ChandCryptoWidgetReceiver::class.java.name to ("ویجت رمزارز" to "Crypto"),
            ChandCompact2x1WidgetReceiver::class.java.name to ("نوار ۲×۱" to "2×1 Ticker"),
            ChandLockScreenWidgetReceiver::class.java.name to ("ویجت لاک‌اسکرین" to "Lock Screen"),
            ChandSamsungWideRowWidgetReceiver::class.java.name to ("نوار تمام‌عرض" to "Full-Width Row"),
            ChandSamsungPanelWidgetReceiver::class.java.name to ("پنل تمام‌عرض" to "Full-Width Panel")
        )
        WidgetBindings.all.forEach { binding ->
            val boundIds = runCatching {
                appWidgetManager.getAppWidgetIds(ComponentName(appContext, binding.receiverClass))
            }.getOrDefault(IntArray(0))
            val receiverName = binding.receiverClass.name
            val (labelFa, labelEn) = labelsByReceiver[receiverName] ?: ("ویجت" to "Widget")
            boundIds.forEach { id ->
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    result += ir.thepoo7an.chand.ui.components.ActiveWidgetItem(
                        appWidgetId = id,
                        receiverClassName = receiverName,
                        labelFa = labelFa,
                        labelEn = labelEn
                    )
                }
            }
        }
        return result
    }

    suspend fun updateWidgetById(context: Context, appWidgetId: Int) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val appContext = context.applicationContext
        val glanceManager = GlanceAppWidgetManager(appContext)
        val glanceId = runCatching { glanceManager.getGlanceIdBy(appWidgetId) }.getOrNull()
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
        val providerClass = runCatching {
            appWidgetManager?.getAppWidgetInfo(appWidgetId)?.provider?.className
        }.getOrNull()
        val binding = WidgetBindings.all.firstOrNull { it.receiverClass.name == providerClass }
        if (glanceId != null && binding != null) {
            runCatching { binding.createWidget().update(appContext, glanceId) }
        } else {
            updateAllWidgets(appContext)
        }
    }
}


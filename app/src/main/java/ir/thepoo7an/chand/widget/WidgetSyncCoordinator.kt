package ir.thepoo7an.chand.widget

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.glance.GlanceId
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.NetworkAvailability
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates instant widget & market updates whenever the device connects to the internet.
 * Uses a persistent default NetworkCallback while the process is alive, schedules a one-shot
 * `JobScheduler` task with NETWORK_TYPE_ANY while offline so Android wakes the widget sync the
 * moment connectivity returns, and keeps the 15-minute periodic refresh in a **persisted
 * WorkManager** job so it survives reboots.
 */
object WidgetSyncCoordinator {

    const val CONNECTIVITY_JOB_ID = 7401
    const val PERIODIC_WORK_NAME = "chand_widget_periodic_sync"
    /**
     * Background widget refresh period; 15 minutes is WorkManager's minimum periodic interval. The data
     * saver stretches it to an hour (see [schedulePeriodicWidgetSync] and [shouldSkipBackgroundRefresh]).
     */
    internal const val PERIODIC_SYNC_INTERVAL_MINUTES = DataSaverPolicy.NORMAL_BACKGROUND_INTERVAL_MINUTES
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

    private data class WidgetBinding(
        val receiverClass: Class<out GlanceAppWidgetReceiver>,
        val widgetClass: Class<out GlanceAppWidget>,
        val createWidget: () -> GlanceAppWidget
    )

    private val widgetBindings = listOf(
        WidgetBinding(
            ChandSingleWidgetReceiver::class.java,
            ChandSingleAssetWidget::class.java,
            ::ChandSingleAssetWidget
        ),
        WidgetBinding(
            ChandWidgetReceiver::class.java,
            ChandWideListWidget::class.java,
            ::ChandWideListWidget
        ),
        WidgetBinding(
            ChandCryptoWidgetReceiver::class.java,
            ChandCompactCryptoWidget::class.java,
            ::ChandCompactCryptoWidget
        ),
        WidgetBinding(
            ChandCompact2x1WidgetReceiver::class.java,
            ChandCompact2x1Widget::class.java,
            ::ChandCompact2x1Widget
        ),
        WidgetBinding(
            ChandLockScreenWidgetReceiver::class.java,
            ChandLockScreenWidget::class.java,
            ::ChandLockScreenWidget
        )
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncDeduplicator = InFlightRequestDeduplicator<String, Boolean>()
    private val lastSyncElapsedMs = AtomicLong(0L)
    private val monitorRegistered = AtomicBoolean(false)
    private val wasOffline = AtomicBoolean(false)

    private val _networkRestoredEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    val networkRestoredEvents: SharedFlow<Long> = _networkRestoredEvents.asSharedFlow()

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun registerConnectivityMonitor(context: Context) {
        if (!monitorRegistered.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return

        runCatching {
            wasOffline.set(!isOnline(appContext))
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handleNetworkConnected(appContext)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        handleNetworkConnected(appContext)
                    }
                }

                override fun onLost(network: Network) {
                    if (!isOnline(appContext)) {
                        wasOffline.set(true)
                        schedulePendingConnectivitySync(appContext)
                    }
                }
            })
        }
    }

    private fun handleNetworkConnected(appContext: Context) {
        val transitionedFromOffline = wasOffline.getAndSet(false)
        // Only announce a genuine offline -> online transition. Emitting on every capability
        // change made flaky networks trigger a refresh chain on the in-app polling loop.
        if (transitionedFromOffline) {
            _networkRestoredEvents.tryEmit(System.currentTimeMillis())
        }

        scope.launch {
            val prefsRepo = PreferencesRepository(appContext)
            val snapshot = prefsRepo.loadCachedSnapshot()

            if (transitionedFromOffline) {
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
            wasOffline.set(true)
            schedulePendingConnectivitySync(appContext)
            return false
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        if (!force && (nowElapsed - lastSyncElapsedMs.get()) < MIN_SYNC_GAP_MS) {
            return true
        }

        return syncDeduplicator.execute("widget_sync") {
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
            try {
                val remote = MarketRemoteDataSource(health = ProviderHealth.registry)
                prefsRepo.hydrateLiveConfig()
                val cached = prefsRepo.loadCachedSnapshot()
                val cachedById = cached?.assets?.associateBy { it.id }.orEmpty()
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

    suspend fun hasAnyActiveWidgets(context: Context): Boolean {
        val appContext = context.applicationContext
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
        if (appWidgetManager != null) {
            val hasBound = runCatching {
                widgetBindings.any { binding ->
                    appWidgetManager.getAppWidgetIds(ComponentName(appContext, binding.receiverClass)).isNotEmpty()
                }
            }.getOrDefault(false)
            if (hasBound) return true
        }

        val manager = GlanceAppWidgetManager(appContext)
        return runCatching {
            widgetBindings.any { binding ->
                manager.getGlanceIds(binding.widgetClass).isNotEmpty()
            }
        }.getOrDefault(false)
    }

    fun schedulePendingConnectivitySync(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        val existing = scheduler.getPendingJob(CONNECTIVITY_JOB_ID)
        if (existing != null) return

        val jobInfo = JobInfo.Builder(
            CONNECTIVITY_JOB_ID,
            ComponentName(context.applicationContext, WidgetConnectivityJobService::class.java)
        )
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(15_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build()

        runCatching { scheduler.schedule(jobInfo) }
    }

    fun cancelPendingConnectivitySync(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        runCatching { scheduler.cancel(CONNECTIVITY_JOB_ID) }
    }

    /**
     * Schedules the 15-minute background widget refresh through WorkManager so it is persisted
     * across reboots and app upgrades (`JobScheduler` with `setPersisted(false)` is not).
     * `ExistingPeriodicWorkPolicy.UPDATE` keeps the enqueued work (and its timing) but applies the
     * current period, so an install upgraded from the 30-minute schedule moves to 15 minutes instead
     * of keeping the old request forever (`KEEP` would). With the data saver set to "always" the period
     * is an hour ([DataSaverPolicy.backgroundIntervalMinutes]); "automatic" keeps 15 minutes and each run
     * skips the network on a metered connection until an hour has passed.
     */
    fun schedulePeriodicWidgetSync(
        context: Context,
        dataSaverMode: DataSaverMode = DataSaverModeHolder.lastKnown
    ) {
        val appContext = context.applicationContext
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<WidgetPeriodicSyncWorker>(
                DataSaverPolicy.backgroundIntervalMinutes(dataSaverMode),
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    fun cancelPeriodicWidgetSync(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }

    fun ensurePeriodicSyncIfWidgetsExist(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            if (hasAnyActiveWidgets(appContext)) {
                // Only the one key is read: the schedule needs the mode, not the whole settings blob.
                val mode = runCatching { PreferencesRepository(appContext).getDataSaverMode() }
                    .getOrDefault(DataSaverModeHolder.lastKnown)
                schedulePeriodicWidgetSync(appContext, mode)
            } else {
                cancelPeriodicWidgetSync(appContext)
            }
        }
    }

    suspend fun updateAllWidgets(context: Context) {
        val appContext = context.applicationContext
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
        val glanceManager = GlanceAppWidgetManager(appContext)

        widgetBindings.forEach { binding ->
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
}

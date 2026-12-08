package ir.thepoo7an.chand.widget

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.DataSaverPolicy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * When a widget sync is allowed to run: the persisted 15-minute periodic job (WorkManager, so it survives
 * reboots), the one-shot "wake me when the network is back" job (JobScheduler), and the decision whether a
 * widget is even placed.
 *
 * The third platform integration of the widget subsystem, after [WidgetConnectivity] (the callback) and the
 * sync itself. Nothing here fetches a price; the names it enqueues are what the workers do.
 */
internal object WidgetSyncSchedule {

    const val CONNECTIVITY_JOB_ID = 7401
    const val PERIODIC_WORK_NAME = "chand_widget_periodic_sync"
    /**
     * Background widget refresh period; 15 minutes is WorkManager's minimum periodic interval. The data
     * saver stretches it to an hour (see [schedulePeriodicWidgetSync] and [shouldSkipBackgroundRefresh]).
     */
    internal const val PERIODIC_SYNC_INTERVAL_MINUTES = DataSaverPolicy.NORMAL_BACKGROUND_INTERVAL_MINUTES

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun hasAnyActiveWidgets(context: Context): Boolean {
    val appContext = context.applicationContext
    val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
    if (appWidgetManager != null) {
        val hasBound = runCatching {
            WidgetBindings.all.any { binding ->
                appWidgetManager.getAppWidgetIds(ComponentName(appContext, binding.receiverClass)).isNotEmpty()
            }
        }.getOrDefault(false)
        if (hasBound) return true
    }

    val manager = GlanceAppWidgetManager(appContext)
    return runCatching {
        WidgetBindings.all.any { binding ->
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
}

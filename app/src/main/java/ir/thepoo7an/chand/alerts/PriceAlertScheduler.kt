package ir.thepoo7an.chand.alerts

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.DataSaverPolicy
import java.util.concurrent.TimeUnit

/**
 * Schedules or cancels the [PriceAlertWorker] periodic job: every 15 minutes, or hourly when the data saver is
 * set to "always" (see [DataSaverPolicy.backgroundIntervalMinutes]).
 * Never schedules background work unless at least one alert is enabled.
 */
object PriceAlertScheduler {

    const val WORK_NAME = "chand_price_alerts_periodic"
    /** 15 minutes is WorkManager's minimum periodic interval; the data saver can stretch it (see [schedule]). */
    const val CHECK_INTERVAL_MINUTES = DataSaverPolicy.NORMAL_BACKGROUND_INTERVAL_MINUTES

    fun syncSchedule(
        context: Context,
        alerts: List<PriceAlert>,
        dataSaverMode: DataSaverMode = DataSaverModeHolder.lastKnown
    ) {
        if (alerts.any { it.isEnabled }) {
            schedule(context, dataSaverMode)
        } else {
            cancel(context)
        }
    }

    fun schedule(context: Context, dataSaverMode: DataSaverMode = DataSaverModeHolder.lastKnown) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<PriceAlertWorker>(
                DataSaverPolicy.backgroundIntervalMinutes(dataSaverMode),
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                // An alert check is a full market refresh. Without an explicit backoff, WorkManager's
                // 30-second default retries a failing provider cycle again and again inside the same
                // Doze window; 15 minutes matches the widget worker so both batteries of background
                // work behave the same way.
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    fun cancel(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }
    }
}

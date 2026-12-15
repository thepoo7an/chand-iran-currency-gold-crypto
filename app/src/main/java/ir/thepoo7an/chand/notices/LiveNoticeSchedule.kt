package ir.thepoo7an.chand.notices

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules [LiveNoticeCheckWorker]: twice a day, network required.
 *
 * Deliberately slower than the 15-minute price jobs. A notice is an announcement, not a price: 12 hours is
 * fast enough for "please update" or "tell us what is missing", and it costs two small GETs a day of the
 * same file the app already fetches at startup. The work is enqueued with [ExistingPeriodicWorkPolicy.KEEP]
 * so repeated app starts never reset the schedule (a user who opens the app often would otherwise push the
 * periodic window forward forever and never be checked).
 */
object LiveNoticeSchedule {

    const val WORK_NAME = "chand_live_notice_check"

    /** Twice a day: long enough to be invisible on the battery, short enough for a timely announcement. */
    const val CHECK_INTERVAL_HOURS = 12L

    fun ensureScheduled(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<LiveNoticeCheckWorker>(
                CHECK_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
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

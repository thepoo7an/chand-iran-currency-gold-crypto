package ir.thepoo7an.chand.network.traffic.ledger.report

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.SystemClock
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import kotlinx.serialization.Serializable

/**
 * The ledger's own counters, as one JSON object: `traffic-stats.json` in a shared report, and the file the
 * debug-only ADB receiver writes (`app/src/debug`).
 *
 * One implementation, two callers. The debug receiver exists for a headless field run; the settings screen
 * exists for a normal user; both must produce the same object, or the numbers in a shared report and in an
 * `adb` pull could disagree. That is why this lives in `src/main` and the debug path only adds a trigger and
 * a file location.
 *
 * **Only counters.** Every field is a number, a boolean, a timestamp or a fixed sentence: there is no field
 * for a URL, a query, a host, a header, a cookie, a token or a body, and none is read from anywhere.
 *
 * **The counter caveat.** [TrafficLedgerStats] describes the *running process*. A report can be produced
 * right after a cold start, when the counters are zero while older day shards still hold data. That is why
 * [Stats.processUptimeMillis] and the [CAVEAT] sentence travel with the numbers: a zero here is
 * "this process has not written anything yet", not "nothing ever failed". The durable facts (how many
 * records exist, which seq holes the shards prove) live in `summary.json`.
 */
@Serializable
data class TrafficStatsSnapshot(
    val exportVersion: Int,
    val generatedAtMillis: Long,
    /** How long this process had been alive when the snapshot was taken; `-1` when the platform will not say. */
    val processUptimeMillis: Long,
    val applicationId: String,
    val debuggable: Boolean,
    /** `TrafficLedger.isRecording`: the ledger is installed in this process. */
    val recorderRunning: Boolean,
    val ledgerEnabled: Boolean,
    val retentionDays: Int,
    val maxTotalBytes: Long,
    val stats: Stats,
    val caveat: String
) {
    /** A flat copy of [TrafficLedgerStats]: every counter, named the same. */
    @Serializable
    data class Stats(
        val writtenRecords: Long,
        val failedWrites: Long,
        val droppedQueueFull: Long,
        val droppedSizeCap: Long,
        val rejectedDuplicates: Long,
        val prunedShards: Int,
        val lastSuccessfulWriteAtMillis: Long
    )

    companion object {

        /** Version of this snapshot *file*, independent of the ledger's own schema version. */
        const val EXPORT_VERSION = 1

        const val CAVEAT: String =
            "These counters belong to the current process only. If this snapshot was taken right after a " +
                "cold start, they are zero for a ledger that has just started, while older day shards " +
                "still hold the observation window. Read the shards (and the summary's sequence-hole " +
                "count) for what actually happened over time."

        /** One snapshot of [stats] for [context]'s app, stamped with [nowMillis]. */
        fun of(
            context: Context,
            stats: TrafficLedgerStats,
            recorderRunning: Boolean,
            nowMillis: Long
        ): TrafficStatsSnapshot {
            val application = context.applicationContext
            return TrafficStatsSnapshot(
                exportVersion = EXPORT_VERSION,
                generatedAtMillis = nowMillis,
                processUptimeMillis = processUptimeMillis(),
                applicationId = application.packageName,
                debuggable = (application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                recorderRunning = recorderRunning,
                ledgerEnabled = TrafficLedgerPolicy.ENABLED,
                retentionDays = TrafficLedgerPolicy.RETENTION_DAYS,
                maxTotalBytes = TrafficLedgerPolicy.MAX_TOTAL_BYTES,
                stats = Stats(
                    writtenRecords = stats.writtenRecords,
                    failedWrites = stats.failedWrites,
                    droppedQueueFull = stats.droppedQueueFull,
                    droppedSizeCap = stats.droppedSizeCap,
                    rejectedDuplicates = stats.rejectedDuplicates,
                    prunedShards = stats.prunedShards,
                    lastSuccessfulWriteAtMillis = stats.lastSuccessfulWriteAtMillis
                ),
                caveat = CAVEAT
            )
        }

        /**
         * How long this process has been alive, or `-1` when the platform will not say.
         *
         * This is what tells a reader whether the counters belong to a long-running process or to the cold
         * one a broadcast just started - the difference between "nothing failed in three days" and "nothing
         * has happened yet".
         */
        private fun processUptimeMillis(): Long = try {
            (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()).coerceAtLeast(0L)
        } catch (_: Throwable) {
            -1L
        }
    }
}

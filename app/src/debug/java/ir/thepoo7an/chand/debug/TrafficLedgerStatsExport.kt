package ir.thepoo7an.chand.debug

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.SystemClock
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerPolicy
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import ir.thepoo7an.chand.util.AppLog
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The debug-only snapshot of [ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger] statistics.
 *
 * S2 keeps its failure and drop counters **in memory** (`TrafficLedgerStats` is a `StateFlow`), which is
 * exactly right for the app and useless for a field test: after a restart those numbers are gone. This
 * class writes one snapshot to the app's own files directory so `adb` can pull it, and nothing else.
 *
 * **Debug source set only.** The whole class, the receiver that calls it and the manifest entry live in
 * `app/src/debug/`, which Gradle includes only in the `debug` build type. A release APK does not contain
 * this code, the receiver, or the component; the ledger and the network stack are untouched.
 *
 * **What it contains, and what it cannot contain.** Only counters, booleans, timestamps and the two
 * retention constants: there is no field for a URL, a query, a header, a cookie, a token or a body, and
 * none is read from anywhere. The file is written to `filesDir/debug-export/`, a directory the ledger
 * never looks at, so nothing here can be mistaken for a ledger shard or be deleted by retention.
 *
 * **The caveat that makes the numbers honest.** The counters belong to the *process*. A broadcast can
 * start a cold process, in which case the ledger has just started and every counter is zero while the day
 * shards still hold the field window. [TrafficStatsExport.processUptimeMillis] and
 * [TrafficStatsExport.caveat] are written into the file so nobody can read a fresh process's zeros as
 * "nothing failed".
 */
object TrafficLedgerStatsExport {

    /** Where the snapshots go: a sibling of `traffic_ledger/`, never inside it. */
    const val DIRECTORY_NAME = "debug-export"

    /** How many snapshots are kept; older ones are deleted, so a long test cannot fill the storage. */
    const val KEEP_SNAPSHOTS = 5

    const val FILE_PREFIX = "traffic-stats-"
    const val FILE_SUFFIX = ".json"

    /** Version of this export *file*, independent of the ledger's own schema version. */
    const val EXPORT_VERSION = 1

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * One snapshot. Every field is a number, a boolean or a fixed string - deliberately nothing that could
     * carry traffic content.
     */
    @Serializable
    data class TrafficStatsExport(
        val exportVersion: Int,
        val generatedAtMillis: Long,
        /** How long this process had been alive when the snapshot was taken (see the caveat). */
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
    }

    /**
     * Writes one snapshot and returns the file, or `null` when it could not be written.
     *
     * Never throws: this runs from a broadcast receiver, and a debug helper must not crash the process it
     * is inspecting. The write is atomic (temporary file, then rename), so a reader never sees half a
     * snapshot.
     */
    fun export(
        context: Context,
        stats: TrafficLedgerStats,
        recorderRunning: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): File? {
        return try {
            val directory = File(context.applicationContext.filesDir, DIRECTORY_NAME)
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
                AppLog.w("Traffic stats export: could not create ${directory.name}")
                return null
            }
            val snapshot = snapshot(context, stats, recorderRunning, nowMillis)
            val target = File(directory, "$FILE_PREFIX$nowMillis$FILE_SUFFIX")
            val temporary = File(directory, "$FILE_PREFIX$nowMillis.tmp")
            temporary.writeText(json.encodeToString(TrafficStatsExport.serializer(), snapshot))
            if (!temporary.renameTo(target)) {
                temporary.delete()
                AppLog.w("Traffic stats export: could not move the snapshot into place")
                return null
            }
            prune(directory, keep = target)
            target
        } catch (t: Throwable) {
            AppLog.w("Traffic stats export failed", t)
            null
        }
    }

    private fun snapshot(
        context: Context,
        stats: TrafficLedgerStats,
        recorderRunning: Boolean,
        nowMillis: Long
    ): TrafficStatsExport = TrafficStatsExport(
        exportVersion = EXPORT_VERSION,
        generatedAtMillis = nowMillis,
        processUptimeMillis = processUptimeMillis(),
        applicationId = context.applicationContext.packageName,
        debuggable = (context.applicationContext.applicationInfo.flags and
            ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        recorderRunning = recorderRunning,
        ledgerEnabled = TrafficLedgerPolicy.ENABLED,
        retentionDays = TrafficLedgerPolicy.RETENTION_DAYS,
        maxTotalBytes = TrafficLedgerPolicy.MAX_TOTAL_BYTES,
        stats = TrafficStatsExport.Stats(
            writtenRecords = stats.writtenRecords,
            failedWrites = stats.failedWrites,
            droppedQueueFull = stats.droppedQueueFull,
            droppedSizeCap = stats.droppedSizeCap,
            rejectedDuplicates = stats.rejectedDuplicates,
            prunedShards = stats.prunedShards,
            lastSuccessfulWriteAtMillis = stats.lastSuccessfulWriteAtMillis
        ),
        caveat = "These counters belong to the current process only. If this broadcast started a cold " +
            "process, they are zero for a ledger that has just started, while older day shards still " +
            "hold the observation window. Read the shards for the field numbers."
    )

    /**
     * How long this process has been alive, or `-1` when the platform will not say.
     *
     * This is the field that tells a reader whether the counters belong to a long-running process or to the
     * cold one this broadcast just started - the difference between "nothing failed in 48 hours" and
     * "nothing has happened yet".
     */
    private fun processUptimeMillis(): Long = try {
        (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()).coerceAtLeast(0L)
    } catch (t: Throwable) {
        -1L
    }

    /** Keeps the newest [KEEP_SNAPSHOTS] files, always including [keep]. */
    private fun prune(directory: File, keep: File) {
        val snapshots = directory.listFiles()
            ?.filter { it.isFile && it.name.startsWith(FILE_PREFIX) && it.name.endsWith(FILE_SUFFIX) }
            ?.sortedBy { it.name }
            .orEmpty()
        if (snapshots.size <= KEEP_SNAPSHOTS) return
        val surplus = snapshots.size - KEEP_SNAPSHOTS
        snapshots.asSequence()
            .filter { it != keep }
            .take(surplus)
            .forEach { it.delete() }
    }
}

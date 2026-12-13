package ir.thepoo7an.chand.debug

import android.content.Context
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStats
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficStatsSnapshot
import ir.thepoo7an.chand.util.AppLog
import java.io.File
import kotlinx.serialization.json.Json

/**
 * The debug-only file writer for a [TrafficStatsSnapshot], triggered over `adb` (see
 * [TrafficLedgerStatsReceiver]).
 *
 * The snapshot itself - every field, its meaning and its caveat - comes from
 * [ir.thepoo7an.chand.network.traffic.ledger.report.TrafficStatsSnapshot] in `src/main`, the same object the
 * production settings screen puts inside a shared report. Only the trigger and the destination are
 * debug-only: this class writes one file under `filesDir/debug-export/` so a headless field run can pull
 * the counters without opening the app.
 *
 * **Debug source set only.** Gradle includes `app/src/debug/` in the debug variants and nothing else, so a
 * release APK contains neither this class, nor the receiver, nor the component.
 *
 * **What it contains, and what it cannot contain.** Counters, booleans, timestamps and the retention
 * constants. There is no field for a URL, a query, a header, a cookie, a token or a body, and none is read.
 * The directory is a sibling of `traffic_ledger/`, so the ledger never sees these files and retention never
 * deletes them.
 */
object TrafficLedgerStatsExport {

    /** Where the snapshots go: a sibling of `traffic_ledger/`, never inside it. */
    const val DIRECTORY_NAME = "debug-export"

    /** How many snapshots are kept; older ones are deleted, so a long test cannot fill the storage. */
    const val KEEP_SNAPSHOTS = 5

    const val FILE_PREFIX = "traffic-stats-"
    const val FILE_SUFFIX = ".json"

    /** Version of this export *file*, from the shared snapshot definition. */
    const val EXPORT_VERSION = TrafficStatsSnapshot.EXPORT_VERSION

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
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
            val application = context.applicationContext
            val directory = File(application.filesDir, DIRECTORY_NAME)
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
                AppLog.w("Traffic stats export: could not create ${directory.name}")
                return null
            }
            val snapshot = TrafficStatsSnapshot.of(application, stats, recorderRunning, nowMillis)
            val target = File(directory, "$FILE_PREFIX$nowMillis$FILE_SUFFIX")
            val temporary = File(directory, "$FILE_PREFIX$nowMillis.tmp")
            temporary.writeText(json.encodeToString(TrafficStatsSnapshot.serializer(), snapshot))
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

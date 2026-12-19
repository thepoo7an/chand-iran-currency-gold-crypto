package ir.thepoo7an.chand.debug

import android.content.Context
import ir.thepoo7an.chand.util.AppLog
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Debug-only writer for one [ProviderProbe] run.
 *
 * A sibling of `traffic_ledger/` (under `filesDir/debug-export/`), so the ledger's retention never deletes it
 * and the ledger never sees it. The file holds provider ids, endpoint labels, outcomes, statuses, byte counts,
 * durations and failure families — **no payload, no price, no URL query beyond the documented public
 * parameters, no header**. The URL itself is not written: [ProviderProbe.Target.label] is.
 *
 * Versioned separately from the ledger and from the report archive, because it is a debug artefact with its own
 * reader (a human) rather than a contract.
 */
object ProviderProbeExport {

    /** Same directory the stats export uses, one level above the ledger. */
    const val DIRECTORY_NAME = "debug-export"

    /** How many probe runs are kept; older ones are deleted so a long field test cannot fill the storage. */
    const val KEEP_RUNS = 5

    const val FILE_PREFIX = "provider-probe-"
    const val FILE_SUFFIX = ".json"

    /** The shape of this file. Bumped only when a reader would misread an older file. */
    const val PROBE_VERSION = 1

    /** One run: when it happened, and what every endpoint answered. */
    @Serializable
    data class Run(
        val probeVersion: Int = PROBE_VERSION,
        val startedAtMillis: Long,
        val finishedAtMillis: Long,
        val results: List<ProviderProbe.Result>
    )

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = true
    }

    /** Writes [run] and prunes older files; returns the file, or `null` when nothing could be written. */
    fun export(
        context: Context,
        run: Run,
        directory: File = File(context.filesDir, DIRECTORY_NAME)
    ): File? {
        if (!directory.exists() && !directory.mkdirs()) {
            AppLog.w("Could not create the provider-probe directory")
            return null
        }
        val file = File(directory, "$FILE_PREFIX${run.finishedAtMillis}$FILE_SUFFIX")
        return try {
            file.writeText(json.encodeToString(run))
            prune(directory)
            file
        } catch (t: Throwable) {
            AppLog.w("Provider probe export failed", t)
            file.delete()
            null
        }
    }

    /**
     * Keeps the newest [KEEP_RUNS] files; a failure here is cosmetic and never fails the export.
     *
     * The timestamp in the name is a fixed-width epoch-millisecond value, so sorting by name is sorting by time
     * (and unlike `lastModified` it cannot be confused by two runs written inside the same filesystem tick).
     */
    private fun prune(directory: File) {
        runCatching {
            val runs = directory.listFiles { f -> f.name.startsWith(FILE_PREFIX) && f.name.endsWith(FILE_SUFFIX) }
                ?.sortedByDescending { it.name }
                .orEmpty()
            runs.drop(KEEP_RUNS).forEach { it.delete() }
        }
    }
}

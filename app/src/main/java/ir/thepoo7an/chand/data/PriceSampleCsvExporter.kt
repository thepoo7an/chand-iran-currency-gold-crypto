package ir.thepoo7an.chand.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Writes [PriceSampleCsv] into the app's own cache and hands back the file, so the caller can put it in the
 * share sheet. Nothing leaves the device unless the user picks a target there.
 *
 * The file goes to `cache/traffic-reports/`, the only directory the diagnostics [androidx.core.content
 * .FileProvider] exposes (see `traffic_report_paths.xml`): a new authority would mean another manifest entry
 * for the same "share one file the user asked for" job.
 */
object PriceSampleCsvExporter {

    /** `price-samples-20261220-1337Z.csv`, UTC, so a folder of exports sorts by time. */
    fun fileName(nowMillis: Long): String {
        val formatter = SimpleDateFormat("yyyyMMdd-HHmm'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return "price-samples-${formatter.format(Date(nowMillis))}.csv"
    }

    /**
     * Writes the CSV for [samples] and returns it, or null when there is nothing to export (an empty header
     * alone would look like a broken export) or when the write failed.
     */
    fun export(
        context: Context,
        samples: Map<String, List<PriceSample>>,
        nowMillis: Long = System.currentTimeMillis()
    ): File? {
        val hasRows = samples.values.any { list ->
            list.any { it.timestampSec > 0L && it.price.isFinite() && it.price > 0.0 }
        }
        if (!hasRows) return null

        return runCatching {
            val directory = File(context.cacheDir, DIRECTORY)
            directory.mkdirs()
            val file = File(directory, fileName(nowMillis))
            file.writeText(PriceSampleCsv.encode(samples), Charsets.UTF_8)
            file
        }.getOrNull()
    }

    private const val DIRECTORY = "traffic-reports"
}

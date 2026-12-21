package ir.thepoo7an.chand.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * CSV form of [PriceSampleStore]: the prices this device itself observed, one row per sample.
 *
 * Nothing is invented here - a row exists only if the store has a sample for it, and a sample the store would
 * not accept (non-finite or non-positive price, no source timestamp) cannot appear. Sorting is fixed
 * (asset id, then time) so two exports of the same store are byte-identical, which makes the file diffable and
 * testable.
 */
object PriceSampleCsv {

    const val MIME_TYPE: String = "text/csv"

    const val HEADER: String = "assetId,timestampSec,utcTime,price"

    /**
     * [samples] keyed by asset id, exactly as [PriceSampleStore.load] returns it.
     *
     * The `utcTime` column is `yyyy-MM-dd'T'HH:mm:ss'Z'` in UTC, produced with [SimpleDateFormat] rather than
     * `java.time` so it works on every supported API level without desugaring.
     */
    fun encode(samples: Map<String, List<PriceSample>>): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return buildString {
            appendLine(HEADER)
            samples.keys.sorted().forEach { assetId ->
                samples.getValue(assetId)
                    .asSequence()
                    .filter { it.timestampSec > 0L && it.price.isFinite() && it.price > 0.0 }
                    .sortedBy { it.timestampSec }
                    .forEach { sample ->
                        append(escape(assetId)).append(',')
                        append(sample.timestampSec).append(',')
                        append(formatter.format(Date(sample.timestampSec * 1000L))).append(',')
                        append(sample.price)
                        append('\n')
                    }
            }
        }
    }

    /** Asset ids are short and normally plain, but a comma or quote must not break the columns. */
    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}

package ir.thepoo7an.chand.network

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * One home for the payload helpers every provider needs, so an extracted provider service never
 * has to depend back on the aggregator it was split out of.
 *
 * These three helpers were lifted verbatim from `MarketRemoteDataSource` while it is being split
 * one provider per change; the aggregator keeps thin delegating shims so the remaining providers
 * keep compiling until their turn comes.
 */
internal object ProviderParsing {

    /** Iran's wall clock since daylight saving ended in 2022: UTC+03:30 all year. */
    const val TEHRAN_FIXED_OFFSET: String = "GMT+03:30"


    /**
     * Parses a numeric field that providers are generous about: HTML fragments and thousands
     * separators are tolerated, Persian/Arabic digits and typographic minus signs are normalised,
     * and non-numbers come back as `null` instead of `0.0` (a zero price is never invented).
     */
    fun parseNumeric(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val noHtml = raw.replace(Regex("<[^>]*>"), " ")
        val ascii = StringBuilder(noHtml.length)
        for (ch in noHtml) {
            ascii.append(
                when (ch) {
                    in '۰'..'۹' -> ('0' + (ch - '۰'))
                    in '٠'..'٩' -> ('0' + (ch - '٠'))
                    '−', '–' -> '-'
                    ',', '٬', ' ', '\u00A0' -> continue
                    else -> ch
                }
            )
        }
        val match = Regex("-?\\d+(?:\\.\\d+)?").find(ascii.toString()) ?: return null
        return match.value.toDoubleOrNull()
    }

    /**
     * Parses the Tehran-local timestamps TGJU publishes (`yyyy-MM-dd HH:mm[:ss]`).
     *
     * A calendar date is rejected instead of being read as midnight: [SourceTimestampParsing.isDateOnly]
     * is the single place that decides what "date only" means, and an invented 00:00 would claim an
     * observation that the provider never published.
     *
     * The zone is the fixed offset [TEHRAN_FIXED_OFFSET] (UTC+03:30), not the `Asia/Tehran` tz rule: Iran
     * stopped daylight saving in 2022, and a device whose tz database predates that (minSdk 24 devices without
     * tzdata updates) would read every summer timestamp an hour off, which made live TGJU quotes look an hour
     * old and so "delayed". Every timestamp TGJU serves today is after the change.
     */
    fun parseTgjuTimestampMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        if (SourceTimestampParsing.isDateOnly(raw)) return null
        val trimmed = raw.trim()
        val tz = TimeZone.getTimeZone(TEHRAN_FIXED_OFFSET)
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy/MM/dd HH:mm:ss")
        for (pattern in patterns) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply { timeZone = tz }
            val parsed = runCatching { sdf.parse(trimmed)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return null
    }

    /**
     * Source timestamp of a quote: epoch seconds or millis, an ISO-8601 string, or a TGJU-style
     * local timestamp, looked up through the keys providers actually use. Returns `0L` — "unknown"
     * — rather than pretending the quote is freshly fetched.
     */
    fun parseQuoteTimestampMillis(vararg objects: JSONObject?): Long {
        val candidateKeys =
            listOf("updated_at", "updatedAt", "lastUpdate", "last_update", "timestamp", "ts", "time")
        for (obj in objects) {
            if (obj == null) continue
            for (key in candidateKeys) {
                if (!obj.has(key) || obj.isNull(key)) continue
                val rawVal = obj.opt(key) ?: continue
                when (rawVal) {
                    is Number -> {
                        val num = rawVal.toLong()
                        if (num > 0L) {
                            return if (num < 10_000_000_000L) num * 1000L else num
                        }
                    }
                    is String -> {
                        val trimmed = rawVal.trim()
                        if (trimmed.isEmpty()) continue
                        // A date is not an instant: report it as unknown rather than as 00:00.
                        if (SourceTimestampParsing.isDateOnly(trimmed)) continue
                        val numeric = trimmed.toLongOrNull()
                        if (numeric != null && numeric > 0L) {
                            return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
                        }
                        FinancialApiService.parseIsoTimestampMillis(trimmed)?.let { return it }
                        parseTgjuTimestampMillis(trimmed)?.let { return it }
                    }
                }
            }
        }
        return 0L
    }
}

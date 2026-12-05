package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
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
                        parseIsoTimestampMillis(trimmed)?.let { return it }
                        parseTgjuTimestampMillis(trimmed)?.let { return it }
                    }
                }
            }
        }
        return 0L
    }

    /** An ISO-8601 instant (`2026-12-04T07:34:12Z`, offsets and fractions allowed) or `yyyy-MM-dd HH:mm:ss` UTC. */
    fun parseIsoTimestampMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val normalized = raw.trim()
            .replace(Regex("\\.\\d+"), "")
            .replace("Z", "+0000")
            .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd HH:mm:ss")
        for (pattern in patterns) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val parsed = runCatching { sdf.parse(normalized)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return null
    }

    /** Length of one UDF bar for a resolution string (`60`, `240`, `D`, `1D`), in seconds; 0 when unknown. */
    fun udfBarSeconds(resolution: String): Long = when (resolution.trim().uppercase(Locale.US)) {
        "1" -> 60L
        "5" -> 300L
        "15" -> 900L
        "30" -> 1_800L
        "60" -> 3_600L
        "120" -> 7_200L
        "180" -> 10_800L
        "240" -> 14_400L
        "D", "1D" -> 86_400L
        "W", "1W" -> 604_800L
        else -> 0L
    }

    /**
     * Parses a UDF payload (`{"s":"ok","t":[…],"o":[…],"h":[…],"l":[…],"c":[…]}`) for a chart.
     *
     * Each close is stamped at the time it was observed: the end of its bar (`t` is the bar's **open** time),
     * and the still-open last bar at [fetchedAtSec] (its close is the last trade up to that moment). The
     * [UdfSeries.highestHigh] / [UdfSeries.lowestLow] are the real extremes of the bars (`h` / `l`), so a range
     * high is the highest trade the exchange recorded, not the highest close. Prices are divided by [divisor].
     */
    fun parseUdfSeries(
        raw: String,
        divisor: Double,
        barSeconds: Long,
        fetchedAtSec: Long,
        spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
    ): UdfSeries = runCatching {
        val obj = JSONObject(raw)
        if (obj.optString("s") != "ok" || divisor <= 0.0) return UdfSeries.EMPTY
        val tArr = obj.optJSONArray("t") ?: return UdfSeries.EMPTY
        val cArr = obj.optJSONArray("c") ?: return UdfSeries.EMPTY
        val hArr = obj.optJSONArray("h")
        val lArr = obj.optJSONArray("l")
        val count = minOf(tArr.length(), cArr.length())
        val points = ArrayList<AssetHistoryPoint>(count)
        var highest: Double? = null
        var lowest: Double? = null
        for (i in 0 until count) {
            val openSec = tArr.optLong(i)
            val close = parseNumeric(cArr.optString(i)) ?: cArr.optDouble(i, -1.0)
            if (openSec <= 0L || !close.isFinite() || close <= 0.0) continue
            val closeSec = if (barSeconds > 0L && fetchedAtSec > 0L) {
                minOf(openSec + barSeconds, fetchedAtSec).coerceAtLeast(openSec)
            } else {
                openSec
            }
            points.add(AssetHistoryPoint(closeSec, close / divisor))
            val h = hArr?.let { parseNumeric(it.optString(i)) ?: it.optDouble(i, -1.0) }
            if (h != null && h.isFinite() && h > 0.0) highest = maxOf(highest ?: h, h)
            val l = lArr?.let { parseNumeric(it.optString(i)) ?: it.optDouble(i, -1.0) }
            if (l != null && l.isFinite() && l > 0.0) lowest = minOf(lowest ?: l, l)
        }
        val normalized = HistoryNormalizer.normalize(points, spikeThresholdPct = spikeThresholdPct)
        if (normalized.isEmpty()) return UdfSeries.EMPTY
        val closeMax = normalized.maxOf { it.priceToman }
        val closeMin = normalized.minOf { it.priceToman }
        UdfSeries(
            points = normalized,
            highestHigh = maxOf(closeMax, (highest ?: closeMax * divisor) / divisor),
            lowestLow = minOf(closeMin, (lowest ?: closeMin * divisor) / divisor)
        )
    }.getOrDefault(UdfSeries.EMPTY)

    /** The UDF resolution a [TimeRange] asks for on Wallex / Nobitex. */
    fun udfResolutionFor(range: TimeRange): String = range.nobitexResolution
}

/** A UDF chart series with the real bar extremes (see [ProviderParsing.parseUdfSeries]). */
data class UdfSeries(
    val points: List<AssetHistoryPoint>,
    val highestHigh: Double?,
    val lowestLow: Double?
) {
    companion object {
        val EMPTY = UdfSeries(emptyList(), null, null)
    }
}

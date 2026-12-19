package ir.thepoo7an.chand.network

import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.Locale

/**
 * Daily USD cross rates for the fiat currencies that have no Iranian market source (EUR, AED, GBP, …).
 *
 * Owner decision 2026-12-06 - an explicit, narrow exception to "no foreign price sources": the dollar
 * stays exactly as it is (USDT free-market consensus of Wallex / Bitpin / Nobitex), and every other
 * fiat is **derived** as `USD (Toman) × USD-per-unit`, with the cross rate taken from a foreign
 * reference that does not filter or refuse Iranian IPs. Gold, coins, Brent and crypto never use this.
 *
 * Source: the CC0 `fawazahmed0/exchange-api` dataset (daily, ~340 currencies including AFN / IQD /
 * KWD / SAR / AED, one dated file per day, no key, no rate limit), served from two independent
 * mirrors:
 * - primary: jsDelivr (`cdn.jsdelivr.net`, the npm package; multi-CDN). jsDelivr is also the host of the
 *   signed live config; OONI measured it reachable from Iranian networks (477 of 493 measurements OK,
 *   0 confirmed blocks, 2026-09-01..2026-12-05).
 * - fallback: Cloudflare Pages (`<date>.currency-api.pages.dev`), the dataset author's documented
 *   fallback, built from the GitHub repository instead of npm.
 *
 * Both hosts are foreign: [IranFirstPolicy] keeps their short timeouts and no-retry-when-unreachable
 * rule, and they are tracked providers ([PROVIDER_PRIMARY], [PROVIDER_FALLBACK]) with the foreign
 * two-strike cooldown. A failure of the primary falls through to the fallback, then to the cross
 * rates remembered in the last snapshot (see [FiatCrossRates.tableFromCachedAssets]).
 */
class ForeignFxCrossRateService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null,
    private val primaryUrlTemplate: String = PRIMARY_URL_TEMPLATE,
    private val fallbackUrlTemplate: String = FALLBACK_URL_TEMPLATE,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    /**
     * The USD table for [date] (`latest` or `yyyy-MM-dd`), primary mirror first, then the fallback.
     * Only the [wanted] currency codes are kept. `null` when neither mirror produced a usable table.
     *
     * @param tracked whether the request belongs to the live refresh pipeline (records provider health).
     *   Chart history requests pass `false`: a missing dated file is not an outage.
     */
    suspend fun fetchUsdTable(
        date: String = LATEST,
        wanted: Set<String>,
        tracked: Boolean = true
    ): FxRateTable? {
        if (!isValidDateToken(date)) return null
        val mirrors = listOf(
            PROVIDER_PRIMARY to primaryUrlTemplate,
            PROVIDER_FALLBACK to fallbackUrlTemplate
        )
        for ((providerId, template) in mirrors) {
            val table = fetchFrom(providerId, template.replace("{date}", date), wanted, tracked)
            if (table != null) {
                // An explicit date must come back as that date (a mirror may serve its newest file instead).
                if (date != LATEST && table.date != date) continue
                return table
            }
        }
        return null
    }

    private suspend fun fetchFrom(
        providerId: String,
        url: String,
        wanted: Set<String>,
        tracked: Boolean
    ): FxRateTable? {
        val trackedHealth = if (tracked) health else null
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = if (tracked) providerId else null,
                health = trackedHealth
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return null
        }
        val table = FiatCrossRates.parseUsdTable(raw, wanted, providerId, fetchedAtMillis = clock())
        trackedHealth?.recordParsedPayload(providerId, raw, usable = table != null)
        return table
    }

    companion object {
        const val LATEST = "latest"

        /** Provider ids as the breakdown / outage sheets show them. */
        const val PROVIDER_PRIMARY = "Global FX (jsDelivr)"
        const val PROVIDER_FALLBACK = "Global FX (Cloudflare)"

        /** The only foreign hosts allowed for fiat cross rates (see IranFirstPolicy and docs/iran-first.md). */
        const val PRIMARY_HOST = "cdn.jsdelivr.net"
        const val FALLBACK_HOST_SUFFIX = "currency-api.pages.dev"

        const val PRIMARY_URL_TEMPLATE =
            "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@{date}/v1/currencies/usd.min.json"
        const val FALLBACK_URL_TEMPLATE =
            "https://{date}.currency-api.pages.dev/v1/currencies/usd.min.json"

        private val DATE_TOKEN = Regex("""^(latest|\d{4}-\d{2}-\d{2})$""")

        fun isValidDateToken(date: String): Boolean = DATE_TOKEN.matches(date)
    }
}

/**
 * One day's cross rates: [unitsPerUsd] maps an upper-case ISO code to how many units one US dollar buys,
 * exactly as published for [date] (`yyyy-MM-dd`, the dataset's own day). [previous] is the day before,
 * when known, for the 24h change.
 */
data class FxRateTable(
    val date: String,
    val unitsPerUsd: Map<String, Double>,
    val providerId: String,
    val fetchedAtMillis: Long,
    val previous: FxRateTable? = null
) {
    /** UTC midnight of [date], or `0` when the date does not parse. */
    val dateMillis: Long get() = FiatCrossRates.epochDayOf(date)?.let { it * FiatCrossRates.DAY_MILLIS } ?: 0L
}

/**
 * Pure helpers for the derived fiat prices: parsing, the derivation math, freshness and the snapshot
 * cache. No network here, so every rule is unit-testable.
 */
object FiatCrossRates {

    const val DAY_MILLIS: Long = 24L * 60L * 60L * 1000L

    /**
     * Source label of every derived fiat row. One stable label (not one per mirror), so the sources sheet
     * groups all derived currencies in one row; the breakdown sheet names the mirror that answered.
     * `ui.strings.ProviderLabels` maps it to «محاسبه‌شده از دلار و نرخ جهانی».
     */
    const val DERIVED_SOURCE_LABEL = "USD × Global FX"

    /** Prefix of the cross-rate candidate's `detail`; the breakdown sheet shows it as `X/USD`. */
    const val DETAIL_PREFIX = "fx="

    /** Cross rates change once a day: a table younger than this is not fetched again. */
    const val REFRESH_INTERVAL_MILLIS: Long = 3L * 60L * 60L * 1000L

    /** A published day older than this makes the derived price DELAYED instead of following USD. */
    const val MAX_FRESH_RATE_AGE_MILLIS: Long = 3L * DAY_MILLIS

    /** Remembered cross rates older than this are not used at all (the row falls back to its cached price). */
    const val MAX_CACHED_RATE_AGE_MILLIS: Long = 14L * DAY_MILLIS

    /** A day-over-day move larger than this is treated as a broken value, not as a market move. */
    const val MAX_DAILY_MOVE_FRACTION: Double = 0.25

    /**
     * How many units of a currency one displayed price refers to. Every fiat row is shown per **one**
     * unit (JPY and IQD included, as before), so the map is empty; it exists so a per-100 quote can never
     * silently be shown per one.
     */
    val QUOTE_UNITS: Map<String, Int> = emptyMap()

    fun quoteUnitsFor(code: String): Int = QUOTE_UNITS[code.uppercase(Locale.US)]?.coerceAtLeast(1) ?: 1

    /**
     * Price in Toman of [quoteUnits] units of a currency whose rate is [unitsPerUsd] per dollar:
     * `usdToman / unitsPerUsd × quoteUnits`. `null` for any non-positive / non-finite input.
     */
    fun derivedToman(usdToman: Double, unitsPerUsd: Double, quoteUnits: Int = 1): Double? {
        if (!usdToman.isFinite() || usdToman <= 0.0) return null
        if (!unitsPerUsd.isFinite() || unitsPerUsd <= 0.0) return null
        val value = usdToman / unitsPerUsd * quoteUnits.coerceAtLeast(1)
        return value.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * 24h change of the derived price in percent: the dollar's own change combined with the currency's
     * move against the dollar between the previous and the current table. With no previous rate the
     * cross part is unknown and only [usdChangePct] is returned.
     */
    fun combinedChangePct(usdChangePct: Double, unitsPerUsd: Double, previousUnitsPerUsd: Double?): Double {
        val usd = if (usdChangePct.isFinite()) usdChangePct else 0.0
        val prev = previousUnitsPerUsd?.takeIf { it.isFinite() && it > 0.0 } ?: return usd
        if (!unitsPerUsd.isFinite() || unitsPerUsd <= 0.0) return usd
        val crossPct = (prev / unitsPerUsd - 1.0) * 100.0
        return ((1.0 + usd / 100.0) * (1.0 + crossPct / 100.0) - 1.0) * 100.0
    }

    /** False when the move from [previousUnitsPerUsd] to [unitsPerUsd] is too large to be real. */
    fun isPlausibleMove(unitsPerUsd: Double, previousUnitsPerUsd: Double?): Boolean {
        val prev = previousUnitsPerUsd?.takeIf { it.isFinite() && it > 0.0 } ?: return true
        if (!unitsPerUsd.isFinite() || unitsPerUsd <= 0.0) return false
        return kotlin.math.abs(unitsPerUsd / prev - 1.0) <= MAX_DAILY_MOVE_FRACTION
    }

    /**
     * Parses `{"date":"2026-12-05","usd":{"eur":0.92,…}}`, keeping only [wanted] codes (upper-cased).
     * `null` for a payload without a valid date, without the `usd` object, or without any wanted rate.
     */
    fun parseUsdTable(raw: String, wanted: Set<String>, providerId: String, fetchedAtMillis: Long): FxRateTable? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val date = root.optString("date").trim()
        if (epochDayOf(date) == null) return null
        val usd = root.optJSONObject("usd") ?: return null
        val wantedUpper = wanted.map { it.uppercase(Locale.US) }.toSet()
        val rates = buildMap {
            wantedUpper.forEach { code ->
                val key = code.lowercase(Locale.US)
                if (!usd.has(key)) return@forEach
                val value = usd.optDouble(key, Double.NaN)
                if (value.isFinite() && value > 0.0) put(code, value)
            }
        }
        if (rates.isEmpty()) return null
        return FxRateTable(date = date, unitsPerUsd = rates, providerId = providerId, fetchedAtMillis = fetchedAtMillis)
    }

    /** `yyyy-MM-dd` -> days since 1970-01-01 (proleptic Gregorian); `null` when it is not a real date. */
    fun epochDayOf(date: String): Long? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(date.trim()) ?: return null
        val y = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val d = m.groupValues[3].toInt()
        if (mo !in 1..12 || d !in 1..31) return null
        val day = daysFromCivil(y, mo, d)
        // Round-trip rejects 2026-02-31 and the like.
        return if (dateOfEpochDay(day) == date.trim()) day else null
    }

    /** Days since 1970-01-01 -> `yyyy-MM-dd`. */
    fun dateOfEpochDay(epochDay: Long): String {
        val z = epochDay + 719_468L
        val era = (if (z >= 0) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        var y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = if (mp < 10L) mp + 3L else mp - 9L
        if (m <= 2L) y += 1L
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    /** UTC calendar date of [epochSec]. */
    fun dateOfEpochSecond(epochSec: Long): String = dateOfEpochDay(Math.floorDiv(epochSec, 86_400L))

    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val mp = (month + 9) % 12
        val doy = (153L * mp + 2L) / 5L + day - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    /** Whether [table] is young enough that no new fetch is needed. */
    fun isFreshEnough(table: FxRateTable?, nowMillis: Long): Boolean {
        val t = table ?: return false
        val age = nowMillis - t.fetchedAtMillis
        return age in 0L until REFRESH_INTERVAL_MILLIS
    }

    // ------------------------------------------------------------------ snapshot cache

    /** Candidate `detail` that carries the cross rate (and the previous day's) through the snapshot. */
    fun encodeDetail(unitsPerUsd: Double, previousUnitsPerUsd: Double?, previousDate: String?): String = buildString {
        append(DETAIL_PREFIX).append(unitsPerUsd)
        if (previousUnitsPerUsd != null && previousDate != null) {
            append(";prev=").append(previousUnitsPerUsd).append(";prevDate=").append(previousDate)
        }
    }

    internal data class DecodedDetail(val unitsPerUsd: Double, val previousUnitsPerUsd: Double?, val previousDate: String?)

    internal fun decodeDetail(detail: String): DecodedDetail? {
        if (!detail.startsWith(DETAIL_PREFIX)) return null
        val parts = detail.split(';').associate { part ->
            val i = part.indexOf('=')
            if (i <= 0) "" to "" else part.substring(0, i) to part.substring(i + 1)
        }
        val rate = parts["fx"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val prev = parts["prev"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        val prevDate = parts["prevDate"]?.takeIf { epochDayOf(it) != null }
        return DecodedDetail(rate, prev, prevDate)
    }

    /**
     * Rebuilds the last cross-rate table from the fiat rows of the stored snapshot: each derived row keeps
     * its cross-rate candidate (`detail = fx=…`, `sourceTimestampRaw` = the published day, `fetchedAtMillis`
     * = when it was downloaded). Rows from different days are not mixed: the newest day wins. `null` when
     * nothing usable (or nothing younger than [MAX_CACHED_RATE_AGE_MILLIS]) is stored.
     */
    fun tableFromCachedAssets(
        cachedAssetsById: Map<String, ir.thepoo7an.chand.model.MarketAsset>,
        codeById: Map<String, String>,
        nowMillis: Long
    ): FxRateTable? {
        data class Row(val code: String, val date: String, val provider: String, val fetchedAt: Long, val decoded: DecodedDetail)
        val rows = codeById.mapNotNull { (id, code) ->
            val asset = cachedAssetsById[id] ?: return@mapNotNull null
            val rec = asset.candidates.firstOrNull { it.detail.startsWith(DETAIL_PREFIX) } ?: return@mapNotNull null
            val decoded = decodeDetail(rec.detail) ?: return@mapNotNull null
            val date = rec.sourceTimestampRaw.trim().takeIf { epochDayOf(it) != null } ?: return@mapNotNull null
            Row(code.uppercase(Locale.US), date, rec.sourceName, rec.fetchedAtMillis, decoded)
        }
        if (rows.isEmpty()) return null
        val newestDate = rows.maxOf { it.date }
        val sameDay = rows.filter { it.date == newestDate }
        val dateMillis = (epochDayOf(newestDate) ?: return null) * DAY_MILLIS
        if (nowMillis - dateMillis > MAX_CACHED_RATE_AGE_MILLIS) return null
        val prevRows = sameDay.filter { it.decoded.previousUnitsPerUsd != null && it.decoded.previousDate != null }
        val prevDate = prevRows.mapNotNull { it.decoded.previousDate }.maxOrNull()
        val previous = prevDate?.let { pd ->
            val prevUnits = buildMap {
                prevRows.forEach { row ->
                    val prevVal = row.decoded.previousUnitsPerUsd
                    if (row.decoded.previousDate == pd && prevVal != null) {
                        put(row.code, prevVal)
                    }
                }
            }
            FxRateTable(
                date = pd,
                unitsPerUsd = prevUnits,
                providerId = sameDay.first().provider,
                fetchedAtMillis = sameDay.minOf { it.fetchedAt }
            )
        }
        return FxRateTable(
            date = newestDate,
            unitsPerUsd = sameDay.associate { it.code to it.decoded.unitsPerUsd },
            providerId = sameDay.first().provider,
            fetchedAtMillis = sameDay.minOf { it.fetchedAt },
            previous = previous
        )
    }
}

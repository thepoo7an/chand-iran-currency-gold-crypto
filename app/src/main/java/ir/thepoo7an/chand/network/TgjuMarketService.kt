package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * TGJU (Tehran free market) — the last provider split out of `MarketRemoteDataSource`, one provider
 * per change (see `docs/provider-split.md`).
 *
 * - Quotes: `https://call5.tgju.org/ajax.json?t={ts}` (live config `tgjuAjaxUrl`, which may carry a
 *   `{ts}` placeholder). Every entry under `current` with a positive price becomes a
 *   [MarketPriceMapper.TgjuQuote] keyed by its TGJU slug (`price_dollar_rl`, `geram18`, …). Rial
 *   values are converted to Toman (/10); the direction field `dt` signs the change.
 * - Daily table: `https://api.tgju.org/v1/market/indicator/summary-table-data/{slug}?length={length}&t={ts}`
 *   (live config `tgjuTableUrlTemplate`, accepting `{slug}`, `{length}` and `{ts}`). Each row's close
 *   is scaled by [tableScaleForSlug] and stamped at 17:00 Tehran on its Gregorian date.
 *
 * Failure semantics match the rest of the network layer: a timeout, an HTTP error (including the
 * Cloudflare 403 TGJU sometimes answers) or a malformed payload degrades to an empty map / empty
 * list, never to a zero price. A quote without its own `ts` reports `0L` (unknown) — the fetch time
 * is never used as proof of a market observation.
 *
 * Contract fixtures: `app/src/test/resources/fixtures/tgju/{ajax,summary_table}.json`.
 */
class TgjuMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null,
    /**
     * Where the endpoint overrides come from. The app reads the live config each call; a contract
     * test passes a fixed config so a test elsewhere resetting the global registry can't race it.
     */
    private val endpoints: () -> RemoteEndpointsConfig = { LiveConfigRegistry.currentConfig().endpoints }
) {

    /**
     * Live quotes keyed by TGJU slug. An empty map means "TGJU gave us nothing usable"; the
     * aggregator treats that as a failed provider and tries the daily table next.
     *
     * [nowMillis] only busts caches in the URL and is passed to the parser; it is never a quote's
     * timestamp.
     */
    suspend fun fetchQuotes(nowMillis: Long = System.currentTimeMillis()): Map<String, MarketPriceMapper.TgjuQuote> {
        val url = endpoints().tgjuAjaxUrl
            .ifBlank { "$DEFAULT_AJAX_URL?t=$nowMillis" }
            .replace("{ts}", nowMillis.toString())
        val raw = get(url, NetworkConfig.RequestProfile.FAST_QUOTE) ?: return emptyMap()
        return parseQuotesPayload(raw, nowMillis).also { quotes ->
            health?.recordParsedPayload(ProviderHealth.TGJU, raw, usable = quotes.isNotEmpty())
        }
    }

    /**
     * Daily closes for [slug], oldest first, in Toman (or USD for `ons`). An empty list means
     * "TGJU has nothing for this series"; the caller decides whether to fall back.
     */
    suspend fun fetchTablePoints(
        slug: String,
        length: Int,
        category: AssetCategory = AssetCategory.FIAT,
        range: TimeRange = TimeRange.M1,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range),
        nowMillis: Long = System.currentTimeMillis()
    ): List<AssetHistoryPoint> {
        val template = endpoints().tgjuTableUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{slug}", slug)
                .replace("{length}", length.toString())
                .replace("{ts}", nowMillis.toString())
        } else {
            "$DEFAULT_TABLE_URL/$slug?length=$length&t=$nowMillis"
        }
        val raw = get(url, NetworkConfig.RequestProfile.HISTORY) ?: return emptyList()
        return parseTablePayload(raw, slug = slug, spikeThresholdPct = spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.TGJU, raw, usable = points.isNotEmpty())
        }
    }

    private suspend fun get(url: String, profile: NetworkConfig.RequestProfile): String? =
        when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = profile,
                providerId = ProviderHealth.TGJU,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> null
        }

    companion object {
        const val DEFAULT_AJAX_URL = "https://call5.tgju.org/ajax.json"
        const val DEFAULT_TABLE_URL = "https://api.tgju.org/v1/market/indicator/summary-table-data"

        /** Built-in app asset id → TGJU slug. Live config overrides and extra assets add to it. */
        val DEFAULT_SLUGS: Map<String, String> = mapOf(
            "USD" to "price_dollar_rl",
            "EUR" to "price_eur",
            "AED" to "price_aed",
            "GBP" to "price_gbp",
            "KWD" to "price_kwd",
            "TRY" to "price_try",
            "CAD" to "price_cad",
            "CHF" to "price_chf",
            "CNY" to "price_cny",
            "AUD" to "price_aud",
            "JPY" to "price_jpy",
            "SAR" to "price_sar",
            "IQD" to "price_iqd",
            "AFN" to "price_afn",
            "GOLD_18K" to "geram18",
            "GOLD_24K" to "geram24",
            "GOLD_MESGHAL" to "mesghal",
            "COIN_BAHAR" to "sekeb",
            "COIN_EMAMI" to "sekee",
            "COIN_HALF" to "nim",
            "COIN_QUARTER" to "rob",
            "COIN_GERAMI" to "gerami",
            "XAU_OZ" to "ons"
        )

        /** Table rows asked for per range; unchanged from the aggregator's inline table. */
        fun tableLengthFor(range: TimeRange): Int = when (range) {
            TimeRange.H24 -> 7
            TimeRange.D7 -> 14
            TimeRange.M1 -> 35
            TimeRange.Y1 -> 370
        }

        /** Factor from a table row's raw close to the app's unit for [slug]. */
        fun tableScaleForSlug(slug: String): Double = when (slug.trim().lowercase(Locale.US)) {
            "price_jpy" -> 0.001   // TGJU quotes Rials per 100 JPY -> /1000 = Toman per 1 JPY
            "ons" -> 1.0           // Global ounce spot in USD
            else -> 0.1            // Standard TGJU Tehran quotes in Rials per 1 unit -> /10 = Toman
        }

        /**
         * Parses an `ajax.json` object. Entries with a zero or non-numeric `p` are skipped. A missing
         * `ts` reports `0L` (unknown); [nowMillis] is deliberately not used as a source timestamp.
         */
        @Suppress("UNUSED_PARAMETER")
        fun parseQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Map<String, MarketPriceMapper.TgjuQuote> = runCatching {
            val root = JSONObject(raw)
            val current = root.optJSONObject("current") ?: return emptyMap()
            val map = mutableMapOf<String, MarketPriceMapper.TgjuQuote>()
            val keys = current.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = current.optJSONObject(k) ?: continue
                val priceRial = ProviderParsing.parseNumeric(obj.optString("p")) ?: continue
                if (priceRial <= 0.0) continue
                val openRial = ProviderParsing.parseNumeric(obj.optString("o"))?.takeIf { it > 0.0 }
                val highRial = ProviderParsing.parseNumeric(obj.optString("h"))?.takeIf { it > 0.0 }
                val lowRial = ProviderParsing.parseNumeric(obj.optString("l"))?.takeIf { it > 0.0 }
                var diffRial = ProviderParsing.parseNumeric(obj.optString("d")) ?: 0.0
                var dp = ProviderParsing.parseNumeric(obj.optString("dp")) ?: 0.0
                val dt = obj.optString("dt")
                val sign = if (dt == "low") -1.0 else 1.0

                if (dp > 0.0) dp *= sign
                if (diffRial > 0.0) diffRial *= sign

                if (abs(diffRial) < 0.01 && openRial != null && openRial > 0.0 && abs(priceRial - openRial) > 0.5) {
                    diffRial = priceRial - openRial
                }
                if (abs(dp) < 0.001 && abs(diffRial) > 0.5 && priceRial > diffRial) {
                    val prev = priceRial - diffRial
                    if (prev > 0.0) dp = (diffRial / prev) * 100.0
                }
                if (abs(diffRial) < 0.01 && abs(dp) > 0.001) {
                    val prev = priceRial / (1.0 + dp / 100.0)
                    diffRial = priceRial - prev
                }

                // A row TGJU did not update today shows a calendar date in `t` (e.g. "۱۲ آذر") and a synthetic
                // clock time in `ts` ("2026-12-03 00:00:00"; very old rows 14:00 or 17:00). That time was never
                // observed, so the quote is reported as date-only instead of "observed at 00:00".
                val rawTs = tgjuObservationTimestamp(obj)
                val quoteTs = ProviderParsing.parseTgjuTimestampMillis(rawTs) ?: 0L

                map[k] = MarketPriceMapper.TgjuQuote(
                    priceToman = priceRial / 10.0,
                    openToman = openRial?.let { it / 10.0 },
                    highToman = highRial?.let { it / 10.0 },
                    lowToman = lowRial?.let { it / 10.0 },
                    changeToman = diffRial / 10.0,
                    changePct = dp,
                    timestampMillis = quoteTs,
                    rawTimestamp = rawTs.trim()
                )
            }
            map
        }.getOrDefault(emptyMap())

        /**
         * The observation timestamp of an `ajax.json` row: its `ts`, or only the date part of `ts` when the row's
         * display time (`t_en`, else `t`) carries no clock time. TGJU shows a date there for every row that was
         * not updated today (weekends, holidays, before the market opens) and fills `ts` with a made-up time of
         * day (verified on the live feed 2026-12-04: 232 rows `"2026-12-03 00:00:00"` with `t` = `"۱۲ آذر"`, while
         * every row updated today has `t` = `"HH:MM:SS"` equal to the time in `ts`). A row without `t`/`t_en`
         * keeps its `ts` as published.
         */
        fun tgjuObservationTimestamp(obj: JSONObject): String {
            val ts = obj.optString("ts").trim()
            if (ts.isEmpty()) return ts
            val shown = obj.optString("t_en").trim().ifEmpty { obj.optString("t").trim() }
            if (shown.isEmpty() || shown.contains(':')) return ts
            return ts.substringBefore(' ').trim()
        }

        /**
         * Parses a `summary-table-data` object: rows `[open, low, high, close, change, percent,
         * gregorianDate, jalaliDate]`. The close (falling back to column 0) is scaled for [slug] and
         * stamped at 17:00 Tehran on the Gregorian date; rows with no usable close or date are dropped.
         */
        fun parseTablePayload(
            raw: String,
            slug: String = "",
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = runCatching {
            val root = JSONObject(raw)
            val dataArr = root.optJSONArray("data") ?: return emptyList()
            val sdfSlash = SimpleDateFormat("yyyy/MM/dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tehran")
            }
            val sdfDash = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tehran")
            }
            val unitScale = tableScaleForSlug(slug)

            val parsed = ArrayList<AssetHistoryPoint>(dataArr.length())
            for (i in 0 until dataArr.length()) {
                val row = dataArr.optJSONArray(i) ?: continue
                if (row.length() < 7) continue
                val closeRaw = ProviderParsing.parseNumeric(row.optString(3))
                    ?: ProviderParsing.parseNumeric(row.optString(0))
                    ?: continue
                if (closeRaw <= 0.0) continue

                val dateStr = row.optString(6).trim().substringBefore(" ")
                val parsedDate = runCatching {
                    if (dateStr.contains("/")) sdfSlash.parse(dateStr) else sdfDash.parse(dateStr)
                }.getOrNull() ?: continue

                // Set to afternoon Tehran close (17:00) for clean ordering
                val tsSec = (parsedDate.time / 1000L) + 17L * 3600L
                parsed.add(AssetHistoryPoint(tsSec, closeRaw * unitScale))
            }

            HistoryNormalizer.normalize(parsed, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

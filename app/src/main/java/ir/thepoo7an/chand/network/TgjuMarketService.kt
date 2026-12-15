package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * TGJU (تی‌جی‌جی‌یو) — the Iranian price reference the app used before it moved to exchange-only quotes, brought
 * back for the two things no Iranian exchange quotes: the **CBI gold coins** and the **Brent crude benchmark**.
 *
 * Why coins need it: everything else on the board is a traded pair on an Iranian exchange (Wallex, Bitpin,
 * Nobitex), but the CBI coins (سکه امامی/بهار/نیم/ربع/گرمی) are not listed on any of them — the app derived them
 * from the gold token (PAXG/XAUT) times a weight, which is a *theoretical* price with no market premium and no
 * history of its own. TGJU publishes the real Tehran coin market, live and as a daily archive.
 *
 * Why oil needs it: the same live board carries the Brent benchmark as `oil_brent`, in **USD per barrel**. That is
 * the one row here that is *not* Rials, so it gets its own parser ([parseOilQuote]) and its own unit instead of
 * the coin conversion — the app's oil row had no live source at all before this.
 *
 * - **Live**: `https://call5.tgju.org/ajax.json?t={ts}` — one request for the whole board, keyed by slug
 *   (`sekee`, `sekeb`, `nim`, `rob`, `gerami`). Prices are **Rials** and are converted to Toman here (`/10`), so
 *   no caller has to remember the unit. `dt = "low"` marks a fall, which is why `dp`/`d` are signed by hand.
 * - **History**: `https://api.tgju.org/v1/market/indicator/summary-table-data/{slug}?length={length}&t={ts}` —
 *   the same endpoint the archive table on tgju.org uses; each row is a **daily** open/low/high/close. Rows are
 *   dated in the Jalali calendar for `lang=fa`, and the close is placed at 17:00 Tehran so a daily chart orders
 *   cleanly. Intraday granularity is not offered by this endpoint, so [fetchCoinSeries] deliberately returns
 *   nothing for [TimeRange.H24] and the caller keeps the on-device sample chart for that range.
 *
 * Failure semantics match the other provider services: an unreachable, blocked or malformed payload yields an
 * empty map / list, never a zero price. The provider is tracked in [ProviderHealth] like the exchanges, so a
 * Cloudflare block puts TGJU into the same 30-minute cooldown instead of costing a request every cycle.
 *
 * Both endpoints are undocumented and TGJU is an aggregator. They are used read-only, with the app's own
 * User-Agent, and every value is attributed to "TGJU" wherever it is shown.
 */
class TgjuMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null
) {

    /**
     * One live coin quote, already in Toman.
     *
     * [sourceTimestampMillis] is TGJU's own observation instant when it parses (`0` when the feed published a
     * date-only value), and [sourceTimestampRaw] keeps the published string verbatim so a report can tell a real
     * instant from an invented one.
     */
    data class CoinQuote(
        val priceToman: Double,
        val changeToman: Double = 0.0,
        val changePct: Double = 0.0,
        val highToman: Double? = null,
        val lowToman: Double? = null,
        val sourceTimestampMillis: Long = 0L,
        val sourceTimestampRaw: String = ""
    )

    /**
     * What one `ajax.json` request yields: the coin quotes, the Brent quote, and whether the feed answered at all.
     *
     * [responded] keeps two empty results apart — "the request failed" (a failed provider, so the caller keeps a
     * cached price and says so) and "the feed answered but did not carry this slug" (missing data, which is not
     * the same statement). Both live on one request because the board carries every indicator at once.
     */
    data class BoardQuotes(
        val coins: Map<String, CoinQuote> = emptyMap(),
        val oils: Map<String, OilApiService.OilQuoteSnapshot> = emptyMap(),
        val responded: Boolean = false
    )

    /**
     * Live board: the coins and the Brent benchmark, from the single `ajax.json` request.
     *
     * One request serves both callers on purpose — the oil row and the five coin rows are read out of the same
     * payload, so adding oil costs no extra request, no extra host and no extra byte on the wire.
     */
    suspend fun fetchBoardQuotes(nowMillis: Long = System.currentTimeMillis()): BoardQuotes {
        val url = DEFAULT_AJAX_URL.replace("{ts}", nowMillis.toString())
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.TGJU,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return BoardQuotes()
        }
        return parseBoard(raw).also { board ->
            health?.recordParsedPayload(
                ProviderHealth.TGJU,
                raw,
                usable = board.coins.isNotEmpty() || board.oils.isNotEmpty()
            )
        }
    }

    /** Live quotes for the coin assets this app shows, keyed by **asset id** (`COIN_EMAMI`, …). */
    suspend fun fetchCoinQuotes(nowMillis: Long = System.currentTimeMillis()): Map<String, CoinQuote> =
        fetchBoardQuotes(nowMillis).coins

    /**
     * Daily close series for [assetId] (`COIN_EMAMI`, …) in Toman, oldest first.
     *
     * An empty list means "TGJU has nothing usable for this series" — the caller decides whether to fall back to
     * the on-device samples. [TimeRange.H24] always returns empty: this endpoint is daily.
     */
    suspend fun fetchCoinSeries(
        assetId: String,
        range: TimeRange,
        category: AssetCategory = AssetCategory.GOLD,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        if (range == TimeRange.H24) return emptyList()
        val slug = SLUG_BY_ASSET_ID[assetId] ?: return emptyList()
        val now = System.currentTimeMillis()
        val url = DEFAULT_TABLE_URL_TEMPLATE
            .replace("{slug}", slug)
            .replace("{length}", lengthFor(range).toString())
            .replace("{ts}", now.toString())
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.TGJU,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyList()
        }
        return parseTablePayload(raw, slug, spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.TGJU, raw, usable = points.isNotEmpty())
        }
    }

    companion object {

        const val DEFAULT_AJAX_URL = "https://call5.tgju.org/ajax.json?t={ts}"
        const val DEFAULT_TABLE_URL_TEMPLATE =
            "https://api.tgju.org/v1/market/indicator/summary-table-data/{slug}?length={length}&t={ts}"

        /** The five CBI coins this app shows, mapped to their TGJU slug. */
        val SLUG_BY_ASSET_ID: Map<String, String> = linkedMapOf(
            "COIN_EMAMI" to "sekee",
            "COIN_BAHAR" to "sekeb",
            "COIN_HALF" to "nim",
            "COIN_QUARTER" to "rob",
            "COIN_GERAMI" to "gerami"
        )

        internal val ASSET_IDS: Set<String> = SLUG_BY_ASSET_ID.keys

        /**
         * The live-board slug of each crude benchmark this app shows.
         *
         * Brent is the row the app has always priced and the only crude the board publishes as a *live* quote
         * (`p`/`h`/`l` move through the session, in USD per barrel). `oil` and `oil_opec` are dated reference
         * values on the same board — high = low = last, stamped once a day — so they are deliberately not used
         * as a live quote, and WTI stays out of the catalog for that reason.
         */
        val OIL_SLUG_BY_ASSET_ID: Map<String, String> = linkedMapOf("BRENT" to "oil_brent")

        internal val OIL_ASSET_IDS: Set<String> = OIL_SLUG_BY_ASSET_ID.keys

        /**
         * Rows to ask for, per range. The archive is daily, so a range only decides how many days are drawn;
         * H24 is not served here at all (see the class note).
         */
        internal fun lengthFor(range: TimeRange): Int = when (range) {
            TimeRange.H24 -> 2
            TimeRange.D7 -> 14
            TimeRange.M1 -> 35
            TimeRange.Y1 -> 370
        }

        /**
         * TGJU quotes the Tehran market in Rials per unit; every slug this service asks for is a coin, so the
         * factor is always /10. Kept as a function because the fiat/ounce slugs need their own factors if they
         * are ever added back.
         */
        internal fun tomanScaleForSlug(slug: String): Double = when (slug.trim().lowercase(Locale.US)) {
            "price_jpy" -> 0.001
            "price_iqd" -> 0.0001
            "ons" -> 1.0
            else -> 0.1
        }

        /**
         * Parses the bulk `ajax.json` feed once for both consumers. Only the slugs this app shows are read, so a
         * feed of several hundred indicators costs one request and produces five coins plus one Brent quote.
         */
        internal fun parseBoard(raw: String): BoardQuotes = runCatching {
            val current = JSONObject(raw).optJSONObject("current") ?: return BoardQuotes()
            BoardQuotes(
                coins = coinQuotesFrom(current),
                oils = oilQuotesFrom(current),
                responded = true
            )
        }.getOrDefault(BoardQuotes())

        /** Coin half of the board; kept as the coin-only entry point for callers and tests that only want coins. */
        internal fun parseCoinQuotes(raw: String): Map<String, CoinQuote> = parseBoard(raw).coins

        private fun coinQuotesFrom(current: JSONObject): Map<String, CoinQuote> {
            val out = LinkedHashMap<String, CoinQuote>(SLUG_BY_ASSET_ID.size)
            SLUG_BY_ASSET_ID.forEach { (assetId, slug) ->
                val obj = current.optJSONObject(slug) ?: return@forEach
                parseQuote(obj)?.let { out[assetId] = it }
            }
            return out
        }

        private fun oilQuotesFrom(current: JSONObject): Map<String, OilApiService.OilQuoteSnapshot> {
            val out = LinkedHashMap<String, OilApiService.OilQuoteSnapshot>(OIL_SLUG_BY_ASSET_ID.size)
            OIL_SLUG_BY_ASSET_ID.forEach { (assetId, slug) ->
                val obj = current.optJSONObject(slug) ?: return@forEach
                parseOilQuote(assetId, obj)?.let { out[assetId] = it }
            }
            return out
        }

        /**
         * One live oil row, in **USD per barrel** — no Rial conversion, unlike [parseQuote], because this is the
         * one board row that is already dollar-denominated.
         *
         * The plausible-barrel range is deliberately *not* applied here: [OilPriceMapper] owns that rule and
         * rejects an out-of-range price as `INVALID` while keeping the number in the source record, which is
         * more useful than a row that silently disappeared. `d`/`dp` stay `null` when the feed published neither
         * (or published zeros with no direction), so the card can say "no 24h change" instead of printing a
         * fabricated `0.00%`.
         */
        internal fun parseOilQuote(assetId: String, obj: JSONObject): OilApiService.OilQuoteSnapshot? {
            val priceUsd = ProviderParsing.parseNumeric(obj.optString("p")) ?: return null
            if (!priceUsd.isFinite() || priceUsd <= 0.0) return null

            // TGJU publishes the magnitude and keeps the direction in `dt`, exactly like the coin rows.
            val sign = if (obj.optString("dt") == "low") -1.0 else 1.0
            val publishedDiff = ProviderParsing.parseNumeric(obj.optString("d"))
            val publishedPct = ProviderParsing.parseNumeric(obj.optString("dp"))
            var diffUsd = (publishedDiff ?: 0.0) * sign
            var pct = (publishedPct ?: 0.0) * sign
            val openUsd = ProviderParsing.parseNumeric(obj.optString("o"))?.takeIf { it > 0.0 }

            // Fill in whichever half of (delta, percent) the feed left empty, from the open when it is published.
            if (publishedDiff == null && publishedPct == null && openUsd != null) {
                diffUsd = priceUsd - openUsd
            }
            if (publishedPct == null && abs(diffUsd) > EPSILON_USD && priceUsd - diffUsd > 0.0) {
                pct = (diffUsd / (priceUsd - diffUsd)) * 100.0
            }
            if (publishedDiff == null && abs(pct) > EPSILON_USD) {
                val previous = priceUsd / (1.0 + pct / 100.0)
                if (previous.isFinite() && previous > 0.0) diffUsd = priceUsd - previous
            }

            val hasChange = (publishedDiff != null || publishedPct != null) &&
                (abs(diffUsd) > EPSILON_USD || abs(pct) > EPSILON_USD)

            val tsRaw = obj.optString("ts").trim()
            return OilApiService.OilQuoteSnapshot(
                assetId = assetId,
                sourceName = ProviderHealth.TGJU,
                priceUsd = priceUsd,
                currency = "USD",
                unit = OilApiService.UNIT_USD_PER_BARREL,
                change24hPct = if (hasChange) pct else null,
                change24hUsd = if (hasChange) diffUsd else null,
                high24hUsd = ProviderParsing.parseNumeric(obj.optString("h"))?.takeIf { it > 0.0 },
                low24hUsd = ProviderParsing.parseNumeric(obj.optString("l"))?.takeIf { it > 0.0 },
                sourceTimestampMillis = parseTimestampMillis(tsRaw) ?: 0L,
                isPrimary = true
            )
        }

        /** Below this a USD delta is noise, not a published move. */
        private const val EPSILON_USD = 1e-9

        /** Testable, slug-free core of the quote parsing (Rial → Toman, sign, timestamps). */
        internal fun parseQuote(obj: JSONObject): CoinQuote? {
            val priceRial = ProviderParsing.parseNumeric(obj.optString("p")) ?: return null
            if (priceRial <= 0.0) return null

            val openRial = ProviderParsing.parseNumeric(obj.optString("o"))?.takeIf { it > 0.0 }
            val highRial = ProviderParsing.parseNumeric(obj.optString("h"))?.takeIf { it > 0.0 }
            val lowRial = ProviderParsing.parseNumeric(obj.optString("l"))?.takeIf { it > 0.0 }
            var diffRial = ProviderParsing.parseNumeric(obj.optString("d")) ?: 0.0
            var dp = ProviderParsing.parseNumeric(obj.optString("dp")) ?: 0.0
            // TGJU publishes the magnitude and keeps the direction in `dt`.
            val sign = if (obj.optString("dt") == "low") -1.0 else 1.0
            if (dp > 0.0) dp *= sign
            if (diffRial > 0.0) diffRial *= sign

            // Fill in whichever half of (delta, percent) the feed left empty.
            if (abs(diffRial) < 0.01 && openRial != null && abs(priceRial - openRial) > 0.5) {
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

            val tsRaw = obj.optString("ts").trim()
            return CoinQuote(
                priceToman = priceRial / 10.0,
                changeToman = diffRial / 10.0,
                changePct = dp,
                highToman = highRial?.let { it / 10.0 },
                lowToman = lowRial?.let { it / 10.0 },
                sourceTimestampMillis = parseTimestampMillis(tsRaw) ?: 0L,
                sourceTimestampRaw = tsRaw
            )
        }

        /**
         * TGJU's `ts` is a Tehran wall-clock string (`2026-11-28 09:14:05`) when it is published at all; a
         * date-only or missing value must not become a fabricated instant, so it returns `null` instead.
         */
        internal fun parseTimestampMillis(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val tz = TimeZone.getTimeZone("Asia/Tehran")
            val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy/MM/dd HH:mm:ss")
            for (pattern in patterns) {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { timeZone = tz }
                val parsed = runCatching { sdf.parse(trimmed)?.time }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
            return null
        }

        /**
         * Parses the archive rows `[open, low, high, close, ?, ?, date]` of `summary-table-data` into Toman
         * points. The close (index 3, falling back to the open) is the price; the date is Jalali (`1405/09/07`)
         * or Gregorian (`2026-11-28`) and is placed at 17:00 Tehran.
         */
        internal fun parseTablePayload(
            raw: String,
            slug: String = "",
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = runCatching {
            val dataArr = JSONObject(raw).optJSONArray("data") ?: return emptyList()
            val tehran = TimeZone.getTimeZone("Asia/Tehran")
            val slash = SimpleDateFormat("yyyy/MM/dd", Locale.US).apply { timeZone = tehran }
            val dash = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tehran }
            val scale = tomanScaleForSlug(slug)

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
                    if (dateStr.contains("/")) slash.parse(dateStr) else dash.parse(dateStr)
                }.getOrNull() ?: continue

                // Afternoon Tehran close, so a daily series orders cleanly against app-recorded samples.
                val tsSec = (parsedDate.time / 1000L) + 17L * 3600L
                parsed.add(AssetHistoryPoint(tsSec, closeRaw * scale))
            }

            HistoryNormalizer.normalize(parsed, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * Nobitex (نوبیتکس) public market data — the third provider split out of `MarketRemoteDataSource`,
 * one provider per change (see `docs/provider-split.md`).
 *
 * - Quotes: the documented `https://apiv2.nobitex.ir/v3/orderbook/{symbol}` (live config
 *   `nobitexOrderbookUrlTemplate`), on the same host as stats and history so one host is one health
 *   record. The legacy `api.nobitex.ir/v2` host answered 403 to a non-Iranian IP on 2026-12-03 while
 *   `apiv2` answered; the payload shape (`status`, `lastUpdate`, `lastTradePrice`, `bids`, `asks`) is the
 *   same, so a v2 override in live config still parses.
 *   Nobitex publishes `lastTradePrice` in **Rial**, so the quote is divided by
 *   [RIALS_PER_TOMAN] to reach the Toman scale the rest of the app uses.
 * - History: `https://apiv2.nobitex.ir/market/udf/history` (live config `nobitexUdfUrlTemplate`,
 *   which accepts `{symbol}`, `{resolution}`, `{from}` and `{to}`). The `t`/`c` arrays are seconds
 *   and Rial closes; the parser normalises them to Toman points through [HistoryNormalizer]. A
 *   `…USDT` symbol is quoted in USDT and is returned as published (no Rial division).
 * - 24h stats: `https://apiv2.nobitex.ir/market/stats?srcCurrency=…&dstCurrency=usdt,rls` (live config
 *   `nobitexStatsUrl`, which may carry `{src}` and `{dst}`). One request returns the USDT **and** the
 *   Rial side of every asset with `latest`, `dayChange`, `dayHigh` and `dayLow`; Nobitex documents a
 *   limit of 20 requests per minute, so it is called once per refresh. The whole request fails
 *   (`InvalidCurrency`) if one listed currency is unknown to Nobitex, which is why only
 *   [STATS_SOURCE_CURRENCIES] are ever asked for (TON is not listed on Nobitex). The payload has no
 *   timestamp, so every stats quote is stamped with the response time (`Date` header minus `Age`, else
 *   the local receive time): it is a live snapshot, and leaving it unknown made live crypto show as
 *   "delayed". Nobitex's CDN caches it for at most 10 s (`cache-control: max-age=10`).
 *
 * Failure semantics match the rest of the network layer: an unreachable, malformed or non-`ok`
 * payload degrades to `null` / an empty list, never to a zero price. An order book quote without its
 * own `lastUpdate` reports `0L` (unknown); the refresh's `nowMillis` is never used as a timestamp.
 * Only `/market/stats`, which has no observation time at all, uses the response time.
 *
 * Contract fixtures: `app/src/test/resources/fixtures/nobitex/{orderbook_v3,orderbook,udf_history,udf_history_paxgusdt,
 * market_stats,market_stats_invalid_currency}.json`.
 */
class NobitexMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null
) {

    /**
     * The last trade of [symbol] as `(priceToman, sourceTimestampMillis)`, or `null` when Nobitex
     * did not answer, did not report `status: ok`, or published no usable price.
     *
     * [nowMillis] is the fetch time; it is passed to the parser so a contract test can pin it, and
     * it is deliberately never used as the quote's timestamp.
     */
    suspend fun fetchOrderbookQuote(
        symbol: String = USDT_IRT_SYMBOL,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Double, Long>? {
        val template = LiveConfigRegistry.currentConfig().endpoints.nobitexOrderbookUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
        } else {
            "$DEFAULT_ORDERBOOK_URL_PREFIX$symbol"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.NOBITEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return null
        }
        return parseOrderbookPayload(raw, nowMillis).also { quote ->
            health?.recordParsedPayload(ProviderHealth.NOBITEX, raw, usable = quote != null)
        }
    }

    /**
     * Toman/USD quotes for [STATS_SOURCE_CURRENCIES], keyed by upper-case base asset (`BTC`, `PAXG`,
     * `USDT`). The Rial side becomes [ExchangeQuote.priceToman] (÷ [RIALS_PER_TOMAN]), the USDT side
     * [ExchangeQuote.priceUsd]. An empty map means Nobitex gave nothing usable.
     */
    suspend fun fetchMarketStats(): Map<String, ExchangeQuote> {
        val src = STATS_SOURCE_CURRENCIES.joinToString(",")
        val dst = STATS_DESTINATION_CURRENCIES.joinToString(",")
        val template = LiveConfigRegistry.currentConfig().endpoints.nobitexStatsUrl
        val url = if (template.isNotBlank()) {
            if ("{src}" in template || "{dst}" in template) {
                template.replace("{src}", src).replace("{dst}", dst)
            } else {
                "$template?srcCurrency=$src&dstCurrency=$dst"
            }
        } else {
            "$DEFAULT_STATS_URL?srcCurrency=$src&dstCurrency=$dst"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.NOBITEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyMap()
        }
        return parseMarketStatsPayload(raw.data, responseAtMillis = raw.receivedAtMillis).also { quotes ->
            health?.recordParsedPayload(ProviderHealth.NOBITEX, raw.data, usable = quotes.isNotEmpty())
        }
    }

    /**
     * UDF history points for [symbol], oldest first: **Toman** for a Rial pair (e.g. `BTCIRT`), the
     * published USDT closes for a `…USDT` pair (e.g. `PAXGUSDT`). An empty list means "Nobitex has
     * nothing for this series"; the caller decides whether to fall back.
     */
    suspend fun fetchUdfHistory(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        val resolution = range.nobitexResolution
        val template = LiveConfigRegistry.currentConfig().endpoints.nobitexUdfUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
                .replace("{resolution}", resolution)
                .replace("{from}", fromSec.toString())
                .replace("{to}", toSec.toString())
        } else {
            "$DEFAULT_UDF_URL?symbol=$symbol&resolution=$resolution&from=$fromSec&to=$toSec"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.NOBITEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyList()
        }
        return parseUdfPayload(raw, spikeThresholdPct = spikeThresholdPct, divisor = udfDivisorFor(symbol)).also { points ->
            health?.recordParsedPayload(ProviderHealth.NOBITEX, raw, usable = points.isNotEmpty())
        }
    }

    /**
     * A chart series for [symbol] (Toman for a Rial pair): closes stamped at their bar's close time and the
     * bars' real high/low (see [ProviderParsing.parseUdfSeries]).
     */
    suspend fun fetchUdfSeries(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): UdfSeries {
        val resolution = range.nobitexResolution
        val template = LiveConfigRegistry.currentConfig().endpoints.nobitexUdfUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
                .replace("{resolution}", resolution)
                .replace("{from}", fromSec.toString())
                .replace("{to}", toSec.toString())
        } else {
            "$DEFAULT_UDF_URL?symbol=$symbol&resolution=$resolution&from=$fromSec&to=$toSec"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.NOBITEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return UdfSeries.EMPTY
        }
        return ProviderParsing.parseUdfSeries(
            raw = raw,
            divisor = udfDivisorFor(symbol),
            barSeconds = ProviderParsing.udfBarSeconds(resolution),
            fetchedAtSec = System.currentTimeMillis() / 1000L,
            spikeThresholdPct = spikeThresholdPct
        ).also { series ->
            health?.recordParsedPayload(ProviderHealth.NOBITEX, raw, usable = series.points.isNotEmpty())
        }
    }

    companion object {
        /** Documented v3 order book (`apidocs.nobitex.ir`), same host as stats and UDF history. */
        const val DEFAULT_ORDERBOOK_URL_PREFIX = "https://apiv2.nobitex.ir/v3/orderbook/"
        const val DEFAULT_UDF_URL = "https://apiv2.nobitex.ir/market/udf/history"
        const val USDT_IRT_SYMBOL = "USDTIRT"

        /** Documented 24h stats endpoint (`apidocs.nobitex.ir/market_data/آمار-بازار`, 20 req/min). */
        const val DEFAULT_STATS_URL = "https://apiv2.nobitex.ir/market/stats"

        /**
         * Currencies the stats request asks for. Every one must be listed on Nobitex: a single unknown
         * code fails the whole request with `InvalidCurrency` (verified 2026-12-03 with `ton`).
         */
        val STATS_SOURCE_CURRENCIES: List<String> = listOf(
            "btc", "eth", "sol", "bnb", "xrp", "doge", "paxg", "xaut", "usdt"
        )
        val STATS_DESTINATION_CURRENCIES: List<String> = listOf("usdt", "rls")

        /** Rial pairs are divided down to Toman; USDT pairs are kept in USDT. */
        fun udfDivisorFor(symbol: String): Double =
            if (symbol.endsWith("USDT", ignoreCase = true)) 1.0 else RIALS_PER_TOMAN

        /**
         * Parses a `/market/stats` payload (`{"status":"ok","stats":{"btc-usdt":{…},"btc-rls":{…}}}`).
         * A pair marked `isClosed`, or with a missing/zero `latest`, is skipped. Nobitex publishes no
         * observation time here, so [ExchangeQuote.timestampMillis] is [responseAtMillis]: the time the
         * response was produced (`Date` minus `Age`, else the receive time), which [fetchMarketStats]
         * supplies. A bare parse (the default `0L`) keeps it unknown.
         */
        fun parseMarketStatsPayload(raw: String, responseAtMillis: Long = 0L): Map<String, ExchangeQuote> = runCatching {
            val root = JSONObject(raw)
            if (root.optString("status") != "ok") return emptyMap()
            val stats = root.optJSONObject("stats") ?: return emptyMap()
            data class Side(val price: Double, val change: Double?, val high: Double?, val low: Double?)
            val rls = mutableMapOf<String, Side>()
            val usdt = mutableMapOf<String, Side>()
            val keys = stats.keys()
            while (keys.hasNext()) {
                val pair = keys.next()
                val item = stats.optJSONObject(pair) ?: continue
                if (item.optBoolean("isClosed", false)) continue
                val dash = pair.lastIndexOf('-')
                if (dash <= 0 || dash == pair.lastIndex) continue
                val base = pair.substring(0, dash).uppercase()
                val quote = pair.substring(dash + 1).lowercase()
                val latest = ProviderParsing.parseNumeric(item.optString("latest"))?.takeIf { it > 0.0 } ?: continue
                val change = ProviderParsing.parseNumeric(item.optString("dayChange"))
                val high = ProviderParsing.parseNumeric(item.optString("dayHigh"))?.takeIf { it > 0.0 }
                val low = ProviderParsing.parseNumeric(item.optString("dayLow"))?.takeIf { it > 0.0 }
                when (quote) {
                    "rls" -> rls[base] = Side(
                        latest / RIALS_PER_TOMAN,
                        change,
                        high?.div(RIALS_PER_TOMAN),
                        low?.div(RIALS_PER_TOMAN)
                    )
                    "usdt" -> usdt[base] = Side(latest, change, high, low)
                }
            }
            val result = mutableMapOf<String, ExchangeQuote>()
            for (base in rls.keys + usdt.keys) {
                val t = rls[base]
                val u = usdt[base]
                result[base] = ExchangeQuote(
                    priceToman = t?.price,
                    priceUsd = u?.price,
                    changePct = t?.change ?: u?.change ?: 0.0,
                    highToman = t?.high,
                    lowToman = t?.low,
                    highUsd = u?.high,
                    lowUsd = u?.low,
                    timestampMillis = responseAtMillis.coerceAtLeast(0L),
                    usdChangePct = u?.change
                )
            }
            result
        }.getOrDefault(emptyMap())

        /** Nobitex quotes in Rial; the app works in Toman. */
        const val RIALS_PER_TOMAN = 10.0

        /**
         * Parses a `/v3/orderbook/{symbol}` payload (the legacy `/v2` shape is identical). [nowMillis] is the fetch time and is
         * deliberately not used as a source timestamp: a quote without its own `lastUpdate`
         * reports `0L` (unknown) instead of borrowing the fetch time.
         */
        fun parseOrderbookPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Pair<Double, Long>? = runCatching {
            val obj = JSONObject(raw)
            if (obj.optString("status") != "ok") return null
            // A zero or non-numeric price is not a price: skipping it keeps the provider "failed" instead
            // of "active at 0" (see the degrade-to-nothing rule in docs/provider-split.md).
            val lastRial = ProviderParsing.parseNumeric(obj.optString("lastTradePrice"))
                ?.takeIf { it > 0.0 } ?: return null
            val ts = obj.optLong("lastUpdate", 0L).takeIf { it > 0L } ?: 0L
            (lastRial / RIALS_PER_TOMAN) to ts
        }.getOrNull()

        /**
         * Parses a UDF history payload (`{"s":"ok","t":[…],"c":[…]}`) into normalised points. Closes are
         * divided by [divisor]: [RIALS_PER_TOMAN] (the default) for a Rial pair, `1.0` for a USDT pair.
         */
        fun parseUdfPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT,
            divisor: Double = RIALS_PER_TOMAN
        ): List<AssetHistoryPoint> = runCatching {
            val obj = JSONObject(raw)
            if (obj.optString("s") != "ok") return emptyList()
            val tArr = obj.optJSONArray("t") ?: return emptyList()
            val cArr = obj.optJSONArray("c") ?: return emptyList()
            val count = minOf(tArr.length(), cArr.length())
            val list = ArrayList<AssetHistoryPoint>(count)
            for (i in 0 until count) {
                val ts = tArr.optLong(i)
                val close = ProviderParsing.parseNumeric(cArr.optString(i)) ?: cArr.optDouble(i, -1.0)
                if (ts > 0 && close > 0.0 && divisor > 0.0) {
                    list.add(AssetHistoryPoint(ts, close / divisor))
                }
            }
            HistoryNormalizer.normalize(list, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

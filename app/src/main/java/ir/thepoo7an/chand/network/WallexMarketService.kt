package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * Wallex (والکس) public market data: live Toman/USD quotes and the UDF history used for the
 * crypto sparklines and charts.
 *
 * - Quotes: `https://api.wallex.ir/v1/markets` (live config `wallexMarketsUrl`). The pairs sit
 *   under `result.symbols` (the older `result.markets` shape is still accepted). Pairs quoted in
 *   `TMN` are Toman quotes, pairs quoted in `USDT` are the USD basis; a pair carrying both sides
 *   yields one [ExchangeQuote]. The live payload has no top-level `price`/`change_24h` and no
 *   per-pair timestamp: the price is `stats.lastPrice`, the change `stats.24h_ch`, `high`/`low`
 *   come from `stats.24h_highPrice`/`stats.24h_lowPrice`, and a pair with no trades publishes
 *   `"-"` for all of them and is skipped. A pair without a timestamp of its own is stamped with the
 *   response time (`Date` header minus `Age`, else the receive time) by [fetchQuotes].
 * - History: `https://api.wallex.ir/v1/udf/history` (live config `wallexUdfUrlTemplate`, which
 *   accepts `{symbol}`, `{resolution}`, `{from}`, `{to}`). Series shorter than a few points are
 *   rejected by the caller, not here: this service returns whatever the provider published.
 *
 * Failure semantics match the rest of the network layer: unreachable, malformed or explicitly
 * non-`ok` payloads degrade to an empty result. A bare parse reports `0L` for a quote without its own
 * timestamp; only the fetch path supplies the response time (never the refresh's `nowMillis`).
 */
class WallexMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null
) {

    /** Live Toman/USD quotes keyed by base asset code (e.g. `BTC`, `USDT`). */
    suspend fun fetchQuotes(nowMillis: Long = System.currentTimeMillis()): Map<String, ExchangeQuote> {
        val url = LiveConfigRegistry.currentConfig().endpoints.wallexMarketsUrl
            .ifBlank { DEFAULT_MARKETS_URL }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.WALLEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyMap()
        }
        return parseQuotesPayload(raw.data, nowMillis, responseAtMillis = raw.receivedAtMillis).also { quotes ->
            health?.recordParsedPayload(ProviderHealth.WALLEX, raw.data, usable = quotes.isNotEmpty())
        }
    }

    /** UDF history points in **Toman** for [symbol] (e.g. `BTCTMN`), oldest first. */
    suspend fun fetchUdfHistory(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        val resolution = when (range) {
            TimeRange.H24 -> "60"
            TimeRange.D7 -> "240"
            TimeRange.M1, TimeRange.Y1 -> "1D"
        }
        val template = LiveConfigRegistry.currentConfig().endpoints.wallexUdfUrlTemplate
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
                providerId = ProviderHealth.WALLEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyList()
        }
        return parseUdfPayload(raw, spikeThresholdPct = spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.WALLEX, raw, usable = points.isNotEmpty())
        }
    }

    /**
     * A chart series for [symbol] in **Toman**: closes stamped at their bar's close time and the bars' real
     * high/low (see [ProviderParsing.parseUdfSeries]).
     */
    suspend fun fetchUdfSeries(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): UdfSeries {
        val resolution = udfResolution(range)
        val raw = fetchUdfRaw(symbol, resolution, fromSec, toSec) ?: return UdfSeries.EMPTY
        return ProviderParsing.parseUdfSeries(
            raw = raw,
            divisor = 1.0,
            barSeconds = ProviderParsing.udfBarSeconds(resolution),
            fetchedAtSec = System.currentTimeMillis() / 1000L,
            spikeThresholdPct = spikeThresholdPct
        ).also { series ->
            health?.recordParsedPayload(ProviderHealth.WALLEX, raw, usable = series.points.isNotEmpty())
        }
    }

    private fun udfResolution(range: TimeRange): String = when (range) {
        TimeRange.H24 -> "60"
        TimeRange.D7 -> "240"
        TimeRange.M1, TimeRange.Y1 -> "1D"
    }

    private suspend fun fetchUdfRaw(symbol: String, resolution: String, fromSec: Long, toSec: Long): String? {
        val template = LiveConfigRegistry.currentConfig().endpoints.wallexUdfUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
                .replace("{resolution}", resolution)
                .replace("{from}", fromSec.toString())
                .replace("{to}", toSec.toString())
        } else {
            "$DEFAULT_UDF_URL?symbol=$symbol&resolution=$resolution&from=$fromSec&to=$toSec"
        }
        return when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.WALLEX,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> null
        }
    }

    companion object {
        const val DEFAULT_MARKETS_URL = "https://api.wallex.ir/v1/markets"
        const val DEFAULT_UDF_URL = "https://api.wallex.ir/v1/udf/history"

        /**
         * @param responseAtMillis when the response was produced ([NetworkOutcome.Success.receivedAtMillis]).
         * The live payload has no per-pair time, so a pair without its own timestamp is stamped with it -
         * the answer is a live snapshot of the order book, and stamping it keeps live data from showing as
         * "delayed". `0L` (the default, and what a bare parse of a fixture uses) keeps such pairs unknown.
         * [nowMillis] is still never used as a timestamp.
         */
        fun parseQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis(),
            responseAtMillis: Long = 0L
        ): Map<String, ExchangeQuote> = runCatching {
            val root = JSONObject(raw)
            val resultObj = root.optJSONObject("result") ?: return emptyMap()
            // Live `/v1/markets` publishes the pairs under `result.symbols` (verified 2026-12-03);
            // `result.markets` is the older shape, still accepted as a fallback.
            val markets = resultObj.optJSONObject("symbols")
                ?: resultObj.optJSONObject("markets")
                ?: return emptyMap()
            val rootTs = ProviderParsing.parseQuoteTimestampMillis(resultObj, root)
            data class WallexSide(
                val price: Double,
                val change: Double,
                val high: Double?,
                val low: Double?,
                val timestampMillis: Long
            )
            val tmnPrices = mutableMapOf<String, WallexSide>()
            val usdtPrices = mutableMapOf<String, WallexSide>()

            val keys = markets.keys()
            while (keys.hasNext()) {
                val sym = keys.next()
                val item = markets.optJSONObject(sym) ?: continue
                val base = item.optString("baseAsset")
                val quote = item.optString("quoteAsset")
                val stats = item.optJSONObject("stats")
                val price = ProviderParsing.parseNumeric(item.optString("price"))
                    ?: stats?.optString("lastPrice")?.let { ProviderParsing.parseNumeric(it) }
                    ?: continue
                val change = item.optDouble("change_24h", Double.NaN).let {
                    if (it.isNaN()) stats?.optDouble("24h_ch", 0.0) ?: 0.0 else it
                }
                val high = stats?.optString("24h_highPrice")
                    ?.let { ProviderParsing.parseNumeric(it) }?.takeIf { it > 0.0 }
                val low = stats?.optString("24h_lowPrice")
                    ?.let { ProviderParsing.parseNumeric(it) }?.takeIf { it > 0.0 }
                val itemTs = ProviderParsing.parseQuoteTimestampMillis(item, stats)
                    .takeIf { it > 0L } ?: rootTs
                if (quote == "TMN" && price > 0) {
                    tmnPrices[base] = WallexSide(price, change, high, low, itemTs)
                } else if (quote == "USDT" && price > 0) {
                    usdtPrices[base] = WallexSide(price, change, high, low, itemTs)
                }
            }

            val allBases = tmnPrices.keys + usdtPrices.keys
            val result = mutableMapOf<String, ExchangeQuote>()
            for (base in allBases) {
                val tmn = tmnPrices[base]
                val usdt = usdtPrices[base]
                val ts = tmn?.timestampMillis?.takeIf { it > 0L }
                    ?: usdt?.timestampMillis?.takeIf { it > 0L }
                    ?: responseAtMillis.coerceAtLeast(0L)
                result[base] = ExchangeQuote(
                    priceToman = tmn?.price,
                    priceUsd = usdt?.price,
                    changePct = tmn?.change ?: usdt?.change ?: 0.0,
                    highToman = tmn?.high,
                    lowToman = tmn?.low,
                    highUsd = usdt?.high,
                    lowUsd = usdt?.low,
                    timestampMillis = ts,
                    usdChangePct = usdt?.change
                )
            }
            result
        }.getOrDefault(emptyMap())

        /** Parses a UDF history payload (`{"s":"ok","t":[…],"c":[…]}`) into normalised Toman points. */
        fun parseUdfPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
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
                if (ts > 0 && close > 0.0) {
                    list.add(AssetHistoryPoint(ts, close))
                }
            }
            HistoryNormalizer.normalize(list, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

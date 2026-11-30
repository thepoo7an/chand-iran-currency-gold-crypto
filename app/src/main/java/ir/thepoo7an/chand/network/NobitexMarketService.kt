package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * Nobitex (نوبیتکس) public market data — the third provider split out of `MarketRemoteDataSource`,
 * one provider per change (see `docs/provider-split.md`).
 *
 * - Quotes: `https://api.nobitex.ir/v2/orderbook/{symbol}` (live config `nobitexOrderbookUrlTemplate`).
 *   Nobitex publishes `lastTradePrice` in **Rial**, so the quote is divided by
 *   [RIALS_PER_TOMAN] to reach the Toman scale the rest of the app uses.
 * - History: `https://apiv2.nobitex.ir/market/udf/history` (live config `nobitexUdfUrlTemplate`,
 *   which accepts `{symbol}`, `{resolution}`, `{from}` and `{to}`). The `t`/`c` arrays are seconds
 *   and Rial closes; the parser normalises them to Toman points through [HistoryNormalizer].
 *
 * Failure semantics match the rest of the network layer: an unreachable, malformed or non-`ok`
 * payload degrades to `null` / an empty list, never to a zero price. A quote without its own
 * `lastUpdate` reports `0L` (unknown) — the fetch time is never used as proof of a market
 * observation, so the freshness chips cannot claim data is newer than it is.
 *
 * Contract fixtures: `app/src/test/resources/fixtures/nobitex/{orderbook,udf_history}.json`.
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
     * UDF history points in **Toman** for [symbol] (e.g. `BTCIRT`), oldest first. An empty list
     * means "Nobitex has nothing for this series"; the caller decides whether to fall back.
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
        return parseUdfPayload(raw, spikeThresholdPct = spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.NOBITEX, raw, usable = points.isNotEmpty())
        }
    }

    companion object {
        const val DEFAULT_ORDERBOOK_URL_PREFIX = "https://api.nobitex.ir/v2/orderbook/"
        const val DEFAULT_UDF_URL = "https://apiv2.nobitex.ir/market/udf/history"
        const val USDT_IRT_SYMBOL = "USDTIRT"

        /** Nobitex quotes in Rial; the app works in Toman. */
        const val RIALS_PER_TOMAN = 10.0

        /**
         * Parses a `/v2/orderbook/{symbol}` payload. [nowMillis] is the fetch time and is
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
                val closeRial = ProviderParsing.parseNumeric(cArr.optString(i)) ?: cArr.optDouble(i, -1.0)
                if (ts > 0 && closeRial > 0.0) {
                    list.add(AssetHistoryPoint(ts, closeRial / RIALS_PER_TOMAN))
                }
            }
            HistoryNormalizer.normalize(list, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

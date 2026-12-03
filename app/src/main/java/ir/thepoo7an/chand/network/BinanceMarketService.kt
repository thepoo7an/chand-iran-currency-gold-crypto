package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import okhttp3.OkHttpClient
import org.json.JSONArray

/**
 * Binance public spot market data — the fourth provider split out of `MarketRemoteDataSource`,
 * one provider per change (see `docs/provider-split.md`).
 *
 * - Quotes: `https://api.binance.com/api/v3/ticker/24hr?symbols=[…]` (live config `binanceTickerUrl`,
 *   which may carry a `{symbols}` placeholder for the JSON symbol list). Only `…USDT` pairs are kept,
 *   keyed by their base asset (`BTCUSDT` → `BTC`, `PAXGUSDT` → `PAXG`). Prices are **USD-side** only;
 *   the Toman side stays `null` and is derived by the aggregator.
 * - History: `https://api.binance.com/api/v3/klines` (live config `binanceKlinesUrlTemplate`, which
 *   accepts `{symbol}`, `{interval}` and `{limit}`). Each kline is reduced to its close and its
 *   close time; this also feeds the PAXG gold sparkline.
 *
 * Failure semantics match the rest of the network layer: a timeout, an HTTP error (including the
 * 403/451 Binance answers from restricted regions) or a malformed payload degrades to an empty map /
 * empty list, never to a zero price. A ticker without its own `closeTime` reports `0L` (unknown) —
 * the fetch time is never used as proof of a market observation.
 *
 * Contract fixtures: `app/src/test/resources/fixtures/binance/{ticker_24hr,klines}.json`.
 */
class BinanceMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null
) {

    /**
     * 24h tickers for [DEFAULT_QUOTE_SYMBOLS] plus [extraSymbols], keyed by base asset. An empty map
     * means "Binance gave us nothing usable"; the aggregator treats that as a failed provider.
     *
     * [nowMillis] is the fetch time; it is passed to the parser so a contract test can pin it, and it
     * is deliberately never used as a quote's timestamp.
     */
    suspend fun fetchQuotes(
        nowMillis: Long = System.currentTimeMillis(),
        extraSymbols: List<String> = emptyList()
    ): Map<String, ExchangeQuote> {
        val symbolsJson = (DEFAULT_QUOTE_SYMBOLS + extraSymbols)
            .distinct()
            .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val customBase = LiveConfigRegistry.currentConfig().endpoints.binanceTickerUrl
        val url = if (customBase.isNotBlank()) {
            if ("{symbols}" in customBase) customBase.replace("{symbols}", symbolsJson) else customBase
        } else {
            "$DEFAULT_TICKER_URL?symbols=$symbolsJson"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.BINANCE,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyMap()
        }
        return parseQuotesPayload(raw, nowMillis).also { quotes ->
            health?.recordParsedPayload(ProviderHealth.BINANCE, raw, usable = quotes.isNotEmpty())
        }
    }

    /**
     * Kline closes in **USD** for [symbol] (e.g. `BTCUSDT`, `PAXGUSDT`), oldest first. An empty list
     * means "Binance has nothing for this series"; the caller decides whether to fall back.
     */
    suspend fun fetchKlines(
        symbol: String,
        range: TimeRange,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        val (interval, limit) = klineWindow(range)
        val template = LiveConfigRegistry.currentConfig().endpoints.binanceKlinesUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
                .replace("{interval}", interval)
                .replace("{limit}", limit.toString())
        } else {
            "$DEFAULT_KLINES_URL?symbol=$symbol&interval=$interval&limit=$limit"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.BINANCE,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyList()
        }
        return parseKlinesPayload(raw, spikeThresholdPct = spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.BINANCE, raw, usable = points.isNotEmpty())
        }
    }

    companion object {
        const val DEFAULT_TICKER_URL = "https://api.binance.com/api/v3/ticker/24hr"
        const val DEFAULT_KLINES_URL = "https://api.binance.com/api/v3/klines"

        /** Symbols every quote refresh asks for, in the order the aggregator always used. */
        val DEFAULT_QUOTE_SYMBOLS: List<String> = listOf(
            "BTCUSDT", "ETHUSDT", "TONUSDT", "SOLUSDT", "BNBUSDT", "XRPUSDT", "DOGEUSDT", "PAXGUSDT"
        )

        /** Kline `(interval, limit)` per range; unchanged from the aggregator's inline table. */
        fun klineWindow(range: TimeRange): Pair<String, Int> = when (range) {
            TimeRange.H24 -> "1h" to 24
            TimeRange.D7 -> "4h" to 42
            TimeRange.M1 -> "1d" to 30
            TimeRange.Y1 -> "1d" to 365
        }

        /**
         * Parses a `/api/v3/ticker/24hr` array. Non-USDT pairs and zero / non-numeric prices are
         * skipped. [nowMillis] is the fetch time and is deliberately not used as a source timestamp:
         * a ticker without its own `closeTime` reports `0L` (unknown).
         */
        @Suppress("UNUSED_PARAMETER")
        fun parseQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Map<String, ExchangeQuote> = runCatching {
            val arr = JSONArray(raw)
            val map = mutableMapOf<String, ExchangeQuote>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sym = obj.optString("symbol")
                if (!sym.endsWith("USDT")) continue
                val base = sym.removeSuffix("USDT")
                if (base.isEmpty()) continue
                val price = ProviderParsing.parseNumeric(obj.optString("lastPrice")) ?: continue
                // A zero or non-numeric price is not a price (degrade-to-nothing rule).
                if (price <= 0.0) continue
                val change = ProviderParsing.parseNumeric(obj.optString("priceChangePercent")) ?: 0.0
                val high = ProviderParsing.parseNumeric(obj.optString("highPrice"))?.takeIf { it > 0.0 }
                val low = ProviderParsing.parseNumeric(obj.optString("lowPrice"))?.takeIf { it > 0.0 }
                val closeTime = obj.optLong("closeTime", 0L).takeIf { it > 0L } ?: 0L
                map[base] = ExchangeQuote(
                    priceToman = null,
                    priceUsd = price,
                    changePct = change,
                    highUsd = high,
                    lowUsd = low,
                    timestampMillis = closeTime,
                    usdChangePct = change
                )
            }
            map
        }.getOrDefault(emptyMap())

        /**
         * Parses a `/api/v3/klines` array (`[openTime, open, high, low, close, volume, closeTime, …]`)
         * into USD close points stamped with the kline close time in seconds, then normalises them.
         */
        fun parseKlinesPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<AssetHistoryPoint>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONArray(i) ?: continue
                if (item.length() < 7) continue
                val tsSec = item.optLong(6) / 1000L
                val close = ProviderParsing.parseNumeric(item.optString(4)) ?: continue
                if (tsSec > 0 && close > 0.0) {
                    list.add(AssetHistoryPoint(tsSec, close))
                }
            }
            HistoryNormalizer.normalize(list, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())
    }
}

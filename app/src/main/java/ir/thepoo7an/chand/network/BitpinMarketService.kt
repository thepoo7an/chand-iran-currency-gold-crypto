package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bitpin (بیت‌پین) public market data — the first provider split out of the 1,600-line
 * `MarketRemoteDataSource`, one provider per change.
 *
 * - Quotes: the documented `https://api.bitpin.ir/api/v1/mkt/tickers/` endpoint (overridable through
 *   the live config's `bitpinMarketsUrl`). It is a flat JSON array of
 *   `{symbol, price, daily_change_price, low, high, timestamp}` — about 170 KB instead of the ~3 MB
 *   of the undocumented `/v1/mkt/markets/` listing the app used before — and it carries the 24h
 *   high/low and a per-pair timestamp (epoch seconds). Pairs quoted in `IRT` (which on Bitpin is
 *   **Toman**) become the Toman side, pairs quoted in `USDT` become the USD side; anything else is
 *   ignored on purpose. The older `{"results": [...]}` listing is still parsed, so a live config that
 *   points `bitpinMarketsUrl` at it keeps working.
 * - Candles: `https://api.bitpin.ir/api/v1/mkt/candles/` (live config `bitpinCandlesUrlTemplate`,
 *   placeholders `{symbol}`, `{resolution}`, `{from}`, `{to}`). Bitpin silently falls back to its
 *   default resolution for an unknown `res`, so every candle's `resolution` is checked against the
 *   requested one and a mismatching payload is discarded instead of being drawn on the wrong scale.
 *   Closes are returned **as published** (USDT for a `…_USDT` pair); the caller owns the unit.
 *
 * Failure semantics: an unreachable or malformed payload yields an **empty map / list**, never a
 * zero price — the aggregator reports the provider as failed and the cross-source comparison shows
 * it as unavailable instead of publishing a fabricated rate.
 *
 * Contract fixtures: `app/src/test/resources/fixtures/bitpin/{tickers,markets,candles_paxg_usdt_1h}.json`.
 */
class BitpinMarketService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    /** Cooldown bookkeeping for the tracked refresh pipeline; `null` keeps the service stateless. */
    private val health: ProviderHealthRegistry? = null
) {

    /** Live Toman/USD quotes keyed by base asset code (e.g. `BTC`, `USDT`). */
    suspend fun fetchQuotes(nowMillis: Long = System.currentTimeMillis()): Map<String, ExchangeQuote> {
        val url = LiveConfigRegistry.currentConfig().endpoints.bitpinMarketsUrl
            .ifBlank { DEFAULT_TICKERS_URL }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                providerId = ProviderHealth.BITPIN,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyMap()
        }
        return parseQuotesPayload(raw, nowMillis).also { quotes ->
            health?.recordParsedPayload(ProviderHealth.BITPIN, raw, usable = quotes.isNotEmpty())
        }
    }

    /**
     * Candle closes for [symbol] (e.g. `PAXG_USDT`, `USDT_IRT`) in the pair's own quote unit, oldest first.
     * An empty list means "Bitpin has nothing usable for this series"; the caller decides whether to fall back.
     */
    suspend fun fetchCandles(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        val resolution = candleResolution(range)
        val raw = fetchCandlesRaw(symbol, resolution, fromSec, toSec) ?: return emptyList()
        return parseCandlesPayload(raw, resolution, spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.BITPIN, raw, usable = points.isNotEmpty())
        }
    }

    /**
     * A chart series for [symbol] in the pair's own quote unit: closes stamped at their bar's close time
     * (with the still-open bar stamped at fetch time) plus the bars' real high/low extremes.
     */
    suspend fun fetchCandlesSeries(
        symbol: String,
        range: TimeRange,
        fromSec: Long,
        toSec: Long,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): UdfSeries {
        val resolution = candleResolution(range)
        val raw = fetchCandlesRaw(symbol, resolution, fromSec, toSec) ?: return UdfSeries.EMPTY
        return parseCandlesSeries(
            raw = raw,
            expectedResolution = resolution,
            barSeconds = candleBarSeconds(resolution),
            fetchedAtSec = System.currentTimeMillis() / 1000L,
            spikeThresholdPct = spikeThresholdPct
        ).also { series ->
            health?.recordParsedPayload(ProviderHealth.BITPIN, raw, usable = series.points.isNotEmpty())
        }
    }

    private suspend fun fetchCandlesRaw(
        symbol: String,
        resolution: String,
        fromSec: Long,
        toSec: Long
    ): String? {
        val template = LiveConfigRegistry.currentConfig().endpoints.bitpinCandlesUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{symbol}", symbol)
                .replace("{resolution}", resolution)
                .replace("{from}", fromSec.toString())
                .replace("{to}", toSec.toString())
        } else {
            "$DEFAULT_CANDLES_URL?symbol=$symbol&from=$fromSec&to=$toSec&res=$resolution"
        }
        return when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.BITPIN,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> null
        }
    }

    companion object {
        /** Documented ticker endpoint (`docs.bitpin.ir/v1/docs/market-data/tickers`, 80 req/min). */
        const val DEFAULT_TICKERS_URL = "https://api.bitpin.ir/api/v1/mkt/tickers/"

        /** The undocumented ~3 MB listing used before; still parsed when a live config points at it. */
        const val LEGACY_MARKETS_URL = "https://api.bitpin.ir/v1/mkt/markets/"

        /** Documented candles endpoint (`docs.bitpin.ir/v1/docs/market-data/candles`). */
        const val DEFAULT_CANDLES_URL = "https://api.bitpin.ir/api/v1/mkt/candles/"

        /** Bitpin `res` per chart range (`1h`, `4h`, `1d` are the values Bitpin echoes back). */
        fun candleResolution(range: TimeRange): String = when (range) {
            TimeRange.H24 -> "1h"
            TimeRange.D7 -> "4h"
            TimeRange.M1, TimeRange.Y1 -> "1d"
        }

        /** Length of one Bitpin bar for [resolution] in seconds, or 0 when unknown. */
        fun candleBarSeconds(resolution: String): Long = when (resolution.trim().lowercase()) {
            "1m" -> 60L
            "5m" -> 300L
            "15m" -> 900L
            "30m" -> 1_800L
            "1h" -> 3_600L
            "4h" -> 14_400L
            "1d" -> 86_400L
            else -> 0L
        }

        private data class BitpinSide(
            val price: Double,
            val change: Double?,
            val high: Double?,
            val low: Double?,
            val timestampMillis: Long
        )

        /**
         * Parses either the `/api/v1/mkt/tickers/` array or the legacy `/v1/mkt/markets/` listing.
         * [nowMillis] is the fetch time and is deliberately not used as a source timestamp: a quote
         * without its own timestamp reports `0L` (unknown) so the freshness chips never claim data is
         * newer than it is.
         */
        fun parseQuotesPayload(
            raw: String,
            nowMillis: Long = System.currentTimeMillis()
        ): Map<String, ExchangeQuote> = runCatching {
            val trimmed = raw.trimStart()
            if (trimmed.startsWith("[")) {
                parseTickersArray(JSONArray(trimmed))
            } else {
                parseLegacyMarkets(JSONObject(trimmed))
            }
        }.getOrDefault(emptyMap())

        private fun parseTickersArray(arr: JSONArray): Map<String, ExchangeQuote> {
            val tmnPrices = mutableMapOf<String, BitpinSide>()
            val usdtPrices = mutableMapOf<String, BitpinSide>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol")
                val sep = symbol.lastIndexOf('_')
                if (sep <= 0 || sep == symbol.lastIndex) continue
                val base = symbol.substring(0, sep)
                val quote = symbol.substring(sep + 1)
                if (item.isNull("price")) continue
                val price = ProviderParsing.parseNumeric(item.optString("price"))?.takeIf { it > 0.0 } ?: continue
                val change = if (item.isNull("daily_change_price")) {
                    null
                } else {
                    item.optDouble("daily_change_price", Double.NaN).takeIf { it.isFinite() }
                }
                val high = if (item.isNull("high")) null else ProviderParsing.parseNumeric(item.optString("high"))?.takeIf { it > 0.0 }
                val low = if (item.isNull("low")) null else ProviderParsing.parseNumeric(item.optString("low"))?.takeIf { it > 0.0 }
                val ts = ProviderParsing.parseQuoteTimestampMillis(item)
                when (quote) {
                    "IRT" -> tmnPrices[base] = BitpinSide(price, change, high, low, ts)
                    "USDT" -> usdtPrices[base] = BitpinSide(price, change, high, low, ts)
                }
            }
            return merge(tmnPrices, usdtPrices)
        }

        private fun parseLegacyMarkets(root: JSONObject): Map<String, ExchangeQuote> {
            val results = root.optJSONArray("results") ?: return emptyMap()
            val rootTs = ProviderParsing.parseQuoteTimestampMillis(root)
            val tmnPrices = mutableMapOf<String, BitpinSide>()
            val usdtPrices = mutableMapOf<String, BitpinSide>()

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val base = item.optJSONObject("currency1")?.optString("code")
                    ?: item.optJSONObject("base_currency")?.optString("code")
                    ?: continue
                val quote = item.optJSONObject("currency2")?.optString("code")
                    ?: item.optJSONObject("quote_currency")?.optString("code")
                    ?: continue
                val priceInfo = item.optJSONObject("price_info")
                val price = ProviderParsing.parseNumeric(priceInfo?.optString("price"))
                    ?: ProviderParsing.parseNumeric(item.optString("price"))
                    ?: continue
                val change = priceInfo?.optDouble("change", 0.0) ?: 0.0
                val itemTs = ProviderParsing.parseQuoteTimestampMillis(priceInfo, item)
                    .takeIf { it > 0L } ?: rootTs
                if (quote == "IRT" && price > 0) {
                    tmnPrices[base] = BitpinSide(price, change, null, null, itemTs)
                } else if (quote == "USDT" && price > 0) {
                    usdtPrices[base] = BitpinSide(price, change, null, null, itemTs)
                }
            }
            return merge(tmnPrices, usdtPrices)
        }

        private fun merge(
            tmnPrices: Map<String, BitpinSide>,
            usdtPrices: Map<String, BitpinSide>
        ): Map<String, ExchangeQuote> {
            val allBases = tmnPrices.keys + usdtPrices.keys
            val map = mutableMapOf<String, ExchangeQuote>()
            for (base in allBases) {
                val tmn = tmnPrices[base]
                val usdt = usdtPrices[base]
                val ts = tmn?.timestampMillis?.takeIf { it > 0L }
                    ?: usdt?.timestampMillis?.takeIf { it > 0L }
                    ?: 0L
                map[base] = ExchangeQuote(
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
            return map
        }

        /**
         * Parses a `/api/v1/mkt/candles/` array (`[{"close", "ts", "resolution", …}]`) into close points
         * stamped with the candle's own `ts` (seconds), then normalises them. Candles whose `resolution`
         * is not [expectedResolution] are dropped (Bitpin's silent fallback for an unknown `res`).
         */
        fun parseCandlesPayload(
            raw: String,
            expectedResolution: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = runCatching {
            val arr = JSONArray(raw.trim())
            val list = ArrayList<AssetHistoryPoint>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val res = item.optString("resolution")
                if (res.isNotEmpty() && !res.equals(expectedResolution, ignoreCase = true)) continue
                val tsSec = item.optDouble("ts", Double.NaN).takeIf { it.isFinite() && it > 0.0 }?.toLong()
                    ?: (item.optLong("time", 0L) / 1000L).takeIf { it > 0L }
                    ?: continue
                val close = ProviderParsing.parseNumeric(item.optString("close"))?.takeIf { it > 0.0 } ?: continue
                list.add(AssetHistoryPoint(tsSec, close))
            }
            HistoryNormalizer.normalize(list.sortedBy { it.timestampSec }, spikeThresholdPct = spikeThresholdPct)
        }.getOrDefault(emptyList())

        /**
         * Parses a `/api/v1/mkt/candles/` array into a [UdfSeries], stamping closed bars at their close
         * time (`min(open + barSeconds, fetchedAtSec)`) and recording the bars' real high/low extremes.
         */
        fun parseCandlesSeries(
            raw: String,
            expectedResolution: String,
            barSeconds: Long,
            fetchedAtSec: Long,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): UdfSeries = runCatching {
            val arr = JSONArray(raw.trim())
            val points = ArrayList<AssetHistoryPoint>(arr.length())
            var highest: Double? = null
            var lowest: Double? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val res = item.optString("resolution")
                if (res.isNotEmpty() && !res.equals(expectedResolution, ignoreCase = true)) continue
                val openSec = item.optDouble("ts", Double.NaN).takeIf { it.isFinite() && it > 0.0 }?.toLong()
                    ?: (item.optLong("time", 0L) / 1000L).takeIf { it > 0L }
                    ?: continue
                val close = ProviderParsing.parseNumeric(item.optString("close"))
                    ?: item.optDouble("close", -1.0).takeIf { it.isFinite() && it > 0.0 }
                    ?: continue
                if (close <= 0.0) continue
                val closeSec = if (barSeconds > 0L && fetchedAtSec > 0L) {
                    minOf(openSec + barSeconds, fetchedAtSec).coerceAtLeast(openSec)
                } else {
                    openSec
                }
                points.add(AssetHistoryPoint(closeSec, close))
                val h = ProviderParsing.parseNumeric(item.optString("high"))
                    ?: item.optDouble("high", -1.0).takeIf { it.isFinite() && it > 0.0 }
                if (h != null && h.isFinite() && h > 0.0) highest = maxOf(highest ?: h, h)
                val l = ProviderParsing.parseNumeric(item.optString("low"))
                    ?: item.optDouble("low", -1.0).takeIf { it.isFinite() && it > 0.0 }
                if (l != null && l.isFinite() && l > 0.0) lowest = minOf(lowest ?: l, l)
            }
            val normalized = HistoryNormalizer.normalize(points, spikeThresholdPct = spikeThresholdPct)
            if (normalized.isEmpty()) return UdfSeries.EMPTY
            val closeMax = normalized.maxOf { it.priceToman }
            val closeMin = normalized.minOf { it.priceToman }
            UdfSeries(
                points = normalized,
                highestHigh = maxOf(closeMax, highest ?: closeMax),
                lowestLow = minOf(closeMin, lowest ?: closeMin)
            )
        }.getOrDefault(UdfSeries.EMPTY)
    }
}

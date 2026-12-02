package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * CoinGecko public market charts — the fifth provider split out of `MarketRemoteDataSource`, one
 * provider per change (see `docs/provider-split.md`).
 *
 * CoinGecko is **history only** and only a fallback: the aggregator asks it for a crypto USD curve
 * when Binance klines give fewer than four points. It never supplies live quotes.
 *
 * - History: `https://api.coingecko.com/api/v3/coins/{coinId}/market_chart?vs_currency=usd&days={days}`
 *   (live config `coinGeckoHistoryUrlTemplate`, which accepts `{coinId}` and `{days}`). Each
 *   `[timestampMillis, price]` pair becomes a USD point stamped in seconds, the series is normalised,
 *   and a long series is thinned to about 120 points (first and last always kept).
 *
 * Failure semantics match the rest of the network layer: a timeout, an HTTP error (including 429
 * from the keyless rate limit) or a malformed payload degrades to an empty list, never to a zero
 * price.
 *
 * Contract fixture: `app/src/test/resources/fixtures/coingecko/market_chart.json`.
 */
class CoinGeckoMarketService(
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
     * USD history for the CoinGecko coin [coinId] (e.g. `bitcoin`), oldest first. An empty list means
     * "CoinGecko has nothing for this series"; the caller decides what to show instead.
     */
    suspend fun fetchHistory(
        coinId: String,
        range: TimeRange,
        category: AssetCategory = AssetCategory.CRYPTO,
        spikeThresholdPct: Double = MarketValidationConfig.spikeThresholdPct(category, range)
    ): List<AssetHistoryPoint> {
        val days = daysFor(range)
        val template = endpoints().coinGeckoHistoryUrlTemplate
        val url = if (template.isNotBlank()) {
            template.replace("{coinId}", coinId).replace("{days}", days)
        } else {
            "$DEFAULT_API_BASE/coins/$coinId/market_chart?vs_currency=usd&days=$days"
        }
        val raw = when (
            val outcome = NetworkConfig.executeGetWithRetry(
                client = client,
                url = url,
                profile = NetworkConfig.RequestProfile.HISTORY,
                providerId = ProviderHealth.COINGECKO,
                health = health
            )
        ) {
            is NetworkOutcome.Success -> outcome.data
            is NetworkOutcome.HttpError, is NetworkOutcome.Failure -> return emptyList()
        }
        return parseHistoryPayload(raw, spikeThresholdPct = spikeThresholdPct).also { points ->
            health?.recordParsedPayload(ProviderHealth.COINGECKO, raw, usable = points.isNotEmpty())
        }
    }

    companion object {
        const val DEFAULT_API_BASE = "https://api.coingecko.com/api/v3"

        /** Most points a history series keeps after thinning. */
        const val MAX_POINTS = 120

        /** Built-in app asset id → CoinGecko coin id. Live config overrides and extra assets add to it. */
        val DEFAULT_COIN_IDS: Map<String, String> = mapOf(
            "USDT" to "tether",
            "BTC" to "bitcoin",
            "ETH" to "ethereum",
            "TON" to "the-open-network",
            "SOL" to "solana",
            "BNB" to "binancecoin",
            "XRP" to "ripple",
            "DOGE" to "dogecoin",
            "XAU_OZ" to "pax-gold"
        )

        /** `days` query value per range; unchanged from the aggregator's inline table. */
        fun daysFor(range: TimeRange): String = when (range) {
            TimeRange.H24 -> "1"
            TimeRange.D7 -> "7"
            TimeRange.M1 -> "30"
            TimeRange.Y1 -> "365"
        }

        /**
         * Parses a `/coins/{id}/market_chart` object. Only `prices` is read; pairs with a missing
         * timestamp or a zero, negative or non-numeric price are dropped. Spikes are removed by
         * [HistoryNormalizer] before thinning, so thinning never keeps a glitch.
         */
        fun parseHistoryPayload(
            raw: String,
            spikeThresholdPct: Double = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT
        ): List<AssetHistoryPoint> = runCatching {
            val root = JSONObject(raw)
            val prices = root.optJSONArray("prices") ?: return emptyList()
            val list = ArrayList<AssetHistoryPoint>(prices.length())
            for (i in 0 until prices.length()) {
                val pair = prices.optJSONArray(i) ?: continue
                val tsSec = pair.optLong(0) / 1000L
                val price = pair.optDouble(1, -1.0)
                if (tsSec > 0 && price > 0.0 && price.isFinite()) {
                    list.add(AssetHistoryPoint(tsSec, price))
                }
            }
            thin(HistoryNormalizer.normalize(list, spikeThresholdPct = spikeThresholdPct))
        }.getOrDefault(emptyList())

        /** Keeps every n-th point so at most about [MAX_POINTS] remain; the newest point is always kept. */
        internal fun thin(points: List<AssetHistoryPoint>): List<AssetHistoryPoint> {
            if (points.size <= MAX_POINTS) return points
            val step = maxOf(1, points.size / MAX_POINTS)
            val sampled = ArrayList<AssetHistoryPoint>(MAX_POINTS + 1)
            for (i in points.indices step step) sampled.add(points[i])
            if (sampled.lastOrNull()?.timestampSec != points.last().timestampSec) sampled.add(points.last())
            return sampled
        }
    }
}

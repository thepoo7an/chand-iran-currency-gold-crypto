package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.CandidateExclusionReason

/**
 * Crude oil in USD per barrel, from Iranian sources only.
 *
 * No remaining Iranian exchange source publishes a live Brent or WTI quote, so live batches start
 * empty (`EMPTY_BATCH`) and any previously cached Brent rate is surfaced as CACHED or UNAVAILABLE
 * without fabricating prices.
 */
object OilApiService {
    data class OilQuoteSnapshot(
        val assetId: String,
        val sourceName: String,
        val priceUsd: Double?,
        val currency: String = "",
        val unit: String = UNIT_USD_PER_BARREL,
        val change24hPct: Double? = null,
        val change24hUsd: Double? = null,
        val high24hUsd: Double? = null,
        val low24hUsd: Double? = null,
        val sourceTimestampMillis: Long = 0L,
        val sparklineUsd: List<Double> = emptyList(),
        val isPrimary: Boolean = false,
        val failureReason: CandidateExclusionReason? = null
    )

    data class OilMarketBatch(
        val quotesByProvider: Map<String, Map<String, OilQuoteSnapshot>>,
        val failedProviders: Set<String>,
        val configuredProviders: List<String>
    )

    /** An empty batch with no configured oil providers. */
    val EMPTY_BATCH = OilMarketBatch(
        quotesByProvider = emptyMap(),
        failedProviders = emptySet(),
        configuredProviders = emptyList()
    )
    const val UNIT_USD_PER_BARREL = "USD/barrel"

    internal const val MIN_VALID_USD_PER_BARREL = 5.0
    internal const val MAX_VALID_USD_PER_BARREL = 500.0
}

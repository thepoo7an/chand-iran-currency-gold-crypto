package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.CandidateExclusionReason

/**
 * Crude oil in USD per barrel, from an Iranian source.
 *
 * The benchmark is **Brent**, and it has a live Iranian publisher after all: TGJU's `ajax.json` board carries
 * `oil_brent` in USD per barrel, on the very request the CBI coins already use (`TgjuMarketService.parseOilQuote`).
 * A refresh therefore builds a one-provider batch with [batchOf] instead of the constant [EMPTY_BATCH], which is
 * now only the "nothing was configured or fetched" default that callers and tests pass in.
 *
 * Nothing here fabricates a price: when TGJU is blocked, times out or answers without the oil row, a previously
 * cached Brent rate is surfaced as CACHED, and with no cache the row is UNAVAILABLE.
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

    /** An empty batch with no configured oil providers (the "no source ran" default). */
    val EMPTY_BATCH = OilMarketBatch(
        quotesByProvider = emptyMap(),
        failedProviders = emptySet(),
        configuredProviders = emptyList()
    )

    /**
     * The batch for one provider.
     *
     * [responded] is what keeps the two empty cases apart, and they are not the same statement: `false` marks the
     * provider as failed (the request never produced a payload), while `true` with no quote leaves it
     * configured-but-silent, which the mapper reports as missing data. Both fall back to the cached row; only the
     * first blames the provider.
     */
    fun batchOf(
        providerName: String,
        quotes: Map<String, OilQuoteSnapshot>,
        responded: Boolean
    ): OilMarketBatch = OilMarketBatch(
        quotesByProvider = if (quotes.isEmpty()) emptyMap() else mapOf(providerName to quotes),
        failedProviders = if (responded) emptySet() else setOf(providerName),
        configuredProviders = listOf(providerName)
    )
    const val UNIT_USD_PER_BARREL = "USD/barrel"

    internal const val MIN_VALID_USD_PER_BARREL = 5.0
    internal const val MAX_VALID_USD_PER_BARREL = 500.0
}

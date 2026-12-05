package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.CandidateExclusionReason

/**
 * Crude oil in USD per barrel, from an Iranian source only.
 *
 * TGJU (an Iranian host) republishes Brent under `oil_brent` in the same `ajax.json` the app already
 * fetches for currencies and gold, so it costs no extra request; its daily table and intraday ticks give the
 * Brent charts. No Iranian source publishes a live WTI price (TGJU's `oil` row is a stale monthly value), so
 * WTI was removed from the catalog together with the foreign oil feeds (Yahoo Finance, CNBC, U.S. EIA).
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

    /** An empty batch: nothing configured yet; [withTgjuBrent] adds TGJU. */
    val EMPTY_BATCH = OilMarketBatch(
        quotesByProvider = emptyMap(),
        failedProviders = emptySet(),
        configuredProviders = emptyList()
    )

    /** The TGJU source name used in the breakdown. */
    const val SOURCE_TGJU = "TGJU"
    const val TGJU_BRENT_SLUG = "oil_brent"

    /** Oil asset ids TGJU can price (see [SOURCE_TGJU]). */
    val TGJU_OIL_ASSET_IDS: Set<String> = setOf("BRENT")

    /**
     * Adds TGJU's Brent quote to [batch] as one more configured oil provider. TGJU's ajax parser divides
     * every `p` by 10 (Rial to Toman); Brent is quoted in USD like the gold ounce, so the factor is
     * undone here. An empty [tgjuQuotes] map means TGJU failed this refresh; a map without `oil_brent`
     * means TGJU simply published no Brent row.
     */
    fun withTgjuBrent(
        batch: OilMarketBatch,
        tgjuQuotes: Map<String, MarketPriceMapper.TgjuQuote>
    ): OilMarketBatch {
        val configured = (batch.configuredProviders + SOURCE_TGJU).distinct()
        if (tgjuQuotes.isEmpty()) {
            return batch.copy(
                configuredProviders = configured,
                failedProviders = batch.failedProviders + SOURCE_TGJU
            )
        }
        val quote = tgjuQuotes[TGJU_BRENT_SLUG] ?: return batch.copy(configuredProviders = configured)
        val priceUsd = quote.priceToman * 10.0
        val snapshot = OilQuoteSnapshot(
            assetId = "BRENT",
            sourceName = SOURCE_TGJU,
            priceUsd = priceUsd,
            currency = "USD",
            unit = UNIT_USD_PER_BARREL,
            change24hPct = quote.changePct.takeIf { it.isFinite() },
            change24hUsd = (quote.changeToman * 10.0).takeIf { it.isFinite() },
            high24hUsd = quote.highToman?.times(10.0)?.takeIf { it.isFinite() && it > 0.0 },
            low24hUsd = quote.lowToman?.times(10.0)?.takeIf { it.isFinite() && it > 0.0 },
            sourceTimestampMillis = quote.timestampMillis.coerceAtLeast(0L),
            isPrimary = false
        )
        return batch.copy(
            quotesByProvider = batch.quotesByProvider + (SOURCE_TGJU to mapOf("BRENT" to snapshot)),
            configuredProviders = configured
        )
    }
    const val UNIT_USD_PER_BARREL = "USD/barrel"

    internal const val MIN_VALID_USD_PER_BARREL = 5.0
    internal const val MAX_VALID_USD_PER_BARREL = 500.0
}

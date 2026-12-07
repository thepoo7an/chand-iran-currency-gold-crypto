package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord

/**
 * Replaces the **derived** coin prices of a refresh with the real Tehran market quote from
 * [TgjuMarketService].
 *
 * Why this is a separate, pure object: the coins used to be computed from the gold token (PAXG/XAUT × weight ×
 * fineness), which is a theoretical gold-content price. The market price of a CBI coin carries a premium that no
 * weight formula can know, so a coin row now prefers the published quote and falls back to the derivation only
 * when TGJU is unavailable. Keeping the rule here (instead of inside the 1,500-line mapper) makes it testable
 * without Android and keeps the "derived" path untouched for every other gold row.
 *
 * Honesty rules, all of them deliberate:
 * - A quote must be **plausible against the derived price** (within [PLAUSIBILITY_RATIO]× either way). A Rial/Toman
 *   or per-gram/per-coin mix-up is off by 10× or 1000×, and publishing it as fact would be worse than keeping the
 *   derivation, so a wildly different value is ignored instead of shown.
 * - [MarketAsset.isCalculatedPrice] is cleared: this number was published, not computed.
 * - [MarketAsset.disputed] / [MarketAsset.unitMismatch] are cleared here; `GoldUnitBenchmark.flagUnitMixups` runs
 *   later in the pipeline and skips a real market quote (a coin premium is not a unit error).
 * - `singleSource`, the badge and the category are left exactly as the mapper produced them: this object changes
 *   *which number and which source* a row shows, nothing about how the row looks.
 */
object TgjuCoinOverrides {

    /** The label every overridden row - and its candidate record - carries. */
    const val SOURCE_LABEL = "TGJU"

    /** A derived-and-published pair further apart than this is treated as a unit mix-up, not a premium. */
    const val PLAUSIBILITY_RATIO = 3.0

    /** A published instant older than this is shown as delayed instead of live. */
    const val MAX_LIVE_AGE_MILLIS = 20L * 60L * 1000L

    /** True for the five CBI coins this override knows about. */
    fun isTgjuAsset(assetId: String): Boolean = assetId in TgjuMarketService.ASSET_IDS

    /**
     * Returns [assets] with every coin that [quotes] covers replaced by the TGJU quote; every other row, and
     * every coin without a usable quote, is returned untouched.
     */
    fun apply(
        assets: List<MarketAsset>,
        quotes: Map<String, TgjuMarketService.CoinQuote>,
        nowMillis: Long
    ): List<MarketAsset> {
        if (quotes.isEmpty()) return assets
        var changed = false
        val result = assets.map { asset ->
            val quote = quotes[asset.id] ?: return@map asset
            if (!isTgjuAsset(asset.id)) return@map asset
            val replaced = replace(asset, quote, nowMillis) ?: return@map asset
            changed = true
            replaced
        }
        return if (changed) result else assets
    }

    private fun replace(
        asset: MarketAsset,
        quote: TgjuMarketService.CoinQuote,
        nowMillis: Long
    ): MarketAsset? {
        val price = quote.priceToman
        if (!price.isFinite() || price <= 0.0) return null
        // The mapper's value is the derived price; a quote that is orders of magnitude away is a unit bug.
        val derived = asset.priceToman
        if (derived > 0.0) {
            val ratio = price / derived
            if (ratio > PLAUSIBILITY_RATIO || ratio < 1.0 / PLAUSIBILITY_RATIO) return null
        }

        val freshness = freshnessOf(quote.sourceTimestampMillis, nowMillis)
        return asset.copy(
            priceToman = price,
            change24hPercent = quote.changePct,
            change24hToman = quote.changeToman,
            high24hToman = quote.highToman ?: asset.high24hToman,
            low24hToman = quote.lowToman ?: asset.low24hToman,
            sourceLabel = SOURCE_LABEL,
            freshness = freshness,
            sourceTimestampMillis = quote.sourceTimestampMillis,
            fetchedAtMillis = nowMillis,
            isCalculatedPrice = false,
            disputed = false,
            unitMismatch = false,
            candidates = listOf(
                SourceCandidateRecord(
                    sourceName = SOURCE_LABEL,
                    priceToman = price,
                    rawPrice = price,
                    sourceTimestampMillis = quote.sourceTimestampMillis,
                    sourceTimestampRaw = quote.sourceTimestampRaw,
                    fetchedAtMillis = nowMillis,
                    isPrimary = true,
                    status = CandidateStatus.INCLUDED
                )
            )
        )
    }

    /** Live while the published instant is recent (or absent), delayed once it is older than the window. */
    private fun freshnessOf(sourceTimestampMillis: Long, nowMillis: Long): DataFreshness {
        if (sourceTimestampMillis <= 0L) return DataFreshness.LIVE
        val age = nowMillis - sourceTimestampMillis
        return if (age <= MAX_LIVE_AGE_MILLIS) DataFreshness.LIVE else DataFreshness.DELAYED
    }
}

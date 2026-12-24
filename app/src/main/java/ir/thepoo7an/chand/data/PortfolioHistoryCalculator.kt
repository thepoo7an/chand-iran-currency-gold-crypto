package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel

data class PortfolioHistoryPoint(
    val timestampSec: Long,
    val totalToman: Double
)

data class PortfolioHistoryResult(
    val points: List<PortfolioHistoryPoint> = emptyList(),
    val includedAssetCount: Int = 0,
    val totalNonCashAssetCount: Int = 0
)

/**
 * Computes an offline portfolio value series strictly from prices already recorded on-device by
 * [PriceSampleStore]. Zero network calls, zero fabricated prices: each bucket sums holdings using
 * each holding's latest observed sample at or before that timestamp, starting only once every
 * non-cash holding participating in the series has at least one real sample.
 */
object PortfolioHistoryCalculator {

    fun compute(
        holdings: List<PortfolioHolding>,
        samplesByAsset: Map<String, List<PriceSample>>,
        nowSec: Long,
        windowSec: Long = 24L * 3600L
    ): List<PortfolioHistoryPoint> = computeDetailed(holdings, samplesByAsset, nowSec, windowSec).points

    fun computeDetailed(
        holdings: List<PortfolioHolding>,
        samplesByAsset: Map<String, List<PriceSample>>,
        nowSec: Long,
        windowSec: Long = 24L * 3600L
    ): PortfolioHistoryResult {
        val validHoldings = holdings.filter {
            it.assetId.isNotBlank() && it.quantity.isFinite() && it.quantity > 0.0
        }
        if (validHoldings.isEmpty()) return PortfolioHistoryResult()

        val cutoffSec = nowSec - windowSec
        val cashTotalToman = validHoldings
            .filter { it.assetId == MarketViewModel.TOMAN_ASSET_ID }
            .sumOf { it.quantity }

        // Group holdings by assetId so multiple lots combine cleanly.
        val qtyByAsset = validHoldings
            .filter { it.assetId != MarketViewModel.TOMAN_ASSET_ID }
            .groupBy { it.assetId }
            .mapValues { (_, list) -> list.sumOf { it.quantity } }

        val totalNonCash = qtyByAsset.size
        if (totalNonCash == 0) return PortfolioHistoryResult()

        val participatingSeries = qtyByAsset.mapNotNull { (assetId, qty) ->
            val raw = samplesByAsset[assetId].orEmpty()
                .filter { it.timestampSec in cutoffSec..nowSec && it.price.isFinite() && it.price > 0.0 }
                .sortedBy { it.timestampSec }
                .distinctBy { it.timestampSec }
            if (raw.isEmpty()) null else Triple(assetId, qty, raw)
        }

        if (participatingSeries.isEmpty()) {
            return PortfolioHistoryResult(
                points = emptyList(),
                includedAssetCount = 0,
                totalNonCashAssetCount = totalNonCash
            )
        }

        // Start only once every participating asset has produced its first real sample.
        val startSec = participatingSeries.maxOf { it.third.first().timestampSec }
        val timeline = participatingSeries
            .flatMap { (_, _, list) -> list.map { it.timestampSec } }
            .filter { it >= startSec }
            .distinct()
            .sorted()

        if (timeline.size < 2) {
            return PortfolioHistoryResult(
                points = emptyList(),
                includedAssetCount = participatingSeries.size,
                totalNonCashAssetCount = totalNonCash
            )
        }

        val indices = IntArray(participatingSeries.size)
        val computedPoints = timeline.mapNotNull { ts ->
            var total = cashTotalToman
            for (i in participatingSeries.indices) {
                val (_, qty, series) = participatingSeries[i]
                var idx = indices[i]
                while (idx + 1 < series.size && series[idx + 1].timestampSec <= ts) {
                    idx++
                }
                indices[i] = idx
                if (series[idx].timestampSec > ts) return@mapNotNull null
                total += qty * series[idx].price
            }
            if (total.isFinite() && total > 0.0) PortfolioHistoryPoint(ts, total) else null
        }.takeIf { it.size >= 2 }.orEmpty()

        return PortfolioHistoryResult(
            points = computedPoints,
            includedAssetCount = participatingSeries.size,
            totalNonCashAssetCount = totalNonCash
        )
    }

    /** Returns the recorded point closest in time to [targetTimestampSec], or null if empty. */
    fun nearestPointAt(
        points: List<PortfolioHistoryPoint>,
        targetTimestampSec: Long
    ): PortfolioHistoryPoint? = points.minByOrNull { kotlin.math.abs(it.timestampSec - targetTimestampSec) }
}

package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetHistoryPoint

/**
 * Pure helper for normalizing two asset history series to percentage change from their respective
 * first valid observation so differently priced assets (e.g. USD vs USDT or Gold 18K vs Ounce)
 * can be compared cleanly on the same chart.
 */
object ChartComparison {
    data class NormalizedSeries(
        val points: List<Pair<Long, Double>>,
        val latestChangePct: Double,
        val minPct: Double,
        val maxPct: Double
    )

    data class ComparisonSummary(
        val primary: NormalizedSeries,
        val secondary: NormalizedSeries,
        val spreadPercentagePoints: Double
    )

    fun normalizeToPercentChange(points: List<AssetHistoryPoint>): NormalizedSeries? {
        val valid = points
            .filter { it.timestampSec > 0L && it.priceToman.isFinite() && it.priceToman > 0.0 }
            .sortedBy { it.timestampSec }
        if (valid.size < 2) return null
        val base = valid.first().priceToman
        val normalized = valid.map { pt ->
            pt.timestampSec to ((pt.priceToman - base) / base * 100.0)
        }
        val vals = normalized.map { it.second }
        return NormalizedSeries(
            points = normalized,
            latestChangePct = vals.last(),
            minPct = vals.minOrNull() ?: 0.0,
            maxPct = vals.maxOrNull() ?: 0.0
        )
    }

    fun buildSummary(
        primaryPoints: List<AssetHistoryPoint>,
        secondaryPoints: List<AssetHistoryPoint>
    ): ComparisonSummary? {
        val primary = normalizeToPercentChange(primaryPoints) ?: return null
        val secondary = normalizeToPercentChange(secondaryPoints) ?: return null
        return ComparisonSummary(
            primary = primary,
            secondary = secondary,
            spreadPercentagePoints = primary.latestChangePct - secondary.latestChangePct
        )
    }
}

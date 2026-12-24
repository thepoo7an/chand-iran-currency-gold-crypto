package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetHistoryPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure helper for normalizing two asset history series to percentage change over their **shared
 * overlapping time window**, using only real observed points (never interpolated or back-filled),
 * so differently priced assets (e.g. USD vs USDT or Gold 18K vs Emami Coin) can be compared fairly.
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
        val spreadPercentagePoints: Double,
        val overlapStartSec: Long,
        val overlapEndSec: Long
    )

    fun normalizeToPercentChange(points: List<AssetHistoryPoint>): NormalizedSeries? {
        val valid = sanitize(points)
        return normalizeValid(valid)
    }

    fun buildSummary(
        primaryPoints: List<AssetHistoryPoint>,
        secondaryPoints: List<AssetHistoryPoint>
    ): ComparisonSummary? {
        val primaryValid = sanitize(primaryPoints)
        val secondaryValid = sanitize(secondaryPoints)
        if (primaryValid.size < 2 || secondaryValid.size < 2) return null

        val overlapStart = max(primaryValid.first().timestampSec, secondaryValid.first().timestampSec)
        val overlapEnd = min(primaryValid.last().timestampSec, secondaryValid.last().timestampSec)
        if (overlapEnd <= overlapStart) return null

        val primaryOverlap = primaryValid.filter { it.timestampSec in overlapStart..overlapEnd }
        val secondaryOverlap = secondaryValid.filter { it.timestampSec in overlapStart..overlapEnd }

        val primary = normalizeValid(primaryOverlap) ?: return null
        val secondary = normalizeValid(secondaryOverlap) ?: return null
        val actualStart = max(primary.points.first().first, secondary.points.first().first)
        val actualEnd = min(primary.points.last().first, secondary.points.last().first)

        return ComparisonSummary(
            primary = primary,
            secondary = secondary,
            spreadPercentagePoints = primary.latestChangePct - secondary.latestChangePct,
            overlapStartSec = actualStart,
            overlapEndSec = actualEnd
        )
    }

    fun nearestPointAt(series: NormalizedSeries, targetTimestampSec: Long): Pair<Long, Double>? =
        series.points.minByOrNull { abs(it.first - targetTimestampSec) }

    private fun sanitize(points: List<AssetHistoryPoint>): List<AssetHistoryPoint> = points
        .filter { it.timestampSec > 0L && it.priceToman.isFinite() && it.priceToman > 0.0 }
        .sortedBy { it.timestampSec }
        .distinctBy { it.timestampSec }

    private fun normalizeValid(valid: List<AssetHistoryPoint>): NormalizedSeries? {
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
}

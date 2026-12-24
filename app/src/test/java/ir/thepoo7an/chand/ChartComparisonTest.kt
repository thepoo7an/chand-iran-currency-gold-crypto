package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.network.ChartComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartComparisonTest {

    @Test
    fun `normalizeToPercentChange returns null for fewer than two valid points`() {
        assertNull(ChartComparison.normalizeToPercentChange(emptyList()))
        assertNull(
            ChartComparison.normalizeToPercentChange(
                listOf(AssetHistoryPoint(timestampSec = 100L, priceToman = 1000.0))
            )
        )
        assertNull(
            ChartComparison.normalizeToPercentChange(
                listOf(
                    AssetHistoryPoint(timestampSec = 100L, priceToman = 1000.0),
                    AssetHistoryPoint(timestampSec = 200L, priceToman = 0.0)
                )
            )
        )
    }

    @Test
    fun `buildSummary computes normalized percentage series and spread`() {
        val usd = listOf(
            AssetHistoryPoint(timestampSec = 200L, priceToman = 105_000.0),
            AssetHistoryPoint(timestampSec = 100L, priceToman = 100_000.0)
        )
        val gold = listOf(
            AssetHistoryPoint(timestampSec = 100L, priceToman = 5_000_000.0),
            AssetHistoryPoint(timestampSec = 200L, priceToman = 5_100_000.0)
        )

        val summary = requireNotNull(ChartComparison.buildSummary(usd, gold))
        assertEquals(0.0, summary.primary.points.first().second, 0.001)
        assertEquals(5.0, summary.primary.latestChangePct, 0.001)
        assertEquals(2.0, summary.secondary.latestChangePct, 0.001)
        assertEquals(3.0, summary.spreadPercentagePoints, 0.001)
        assertEquals(100L, summary.overlapStartSec)
        assertEquals(200L, summary.overlapEndSec)
    }

    @Test
    fun `buildSummary trims both series to the shared overlapping time window`() {
        val longer = listOf(
            AssetHistoryPoint(timestampSec = 100L, priceToman = 80_000.0), // outside overlap
            AssetHistoryPoint(timestampSec = 200L, priceToman = 100_000.0),
            AssetHistoryPoint(timestampSec = 300L, priceToman = 110_000.0),
            AssetHistoryPoint(timestampSec = 400L, priceToman = 150_000.0) // outside overlap
        )
        val shorter = listOf(
            AssetHistoryPoint(timestampSec = 200L, priceToman = 5_000_000.0),
            AssetHistoryPoint(timestampSec = 300L, priceToman = 5_250_000.0)
        )

        val summary = requireNotNull(ChartComparison.buildSummary(longer, shorter))
        assertEquals(200L, summary.overlapStartSec)
        assertEquals(300L, summary.overlapEndSec)
        assertEquals(2, summary.primary.points.size)
        // Normalized strictly from ts=200 (100k -> 110k = +10%), not ts=100!
        assertEquals(10.0, summary.primary.latestChangePct, 0.001)
        assertEquals(5.0, summary.secondary.latestChangePct, 0.001)
        assertEquals(5.0, summary.spreadPercentagePoints, 0.001)

        val nearest = requireNotNull(ChartComparison.nearestPointAt(summary.primary, 290L))
        assertEquals(300L, nearest.first)
    }

    @Test
    fun `buildSummary returns null when series do not overlap`() {
        val a = listOf(
            AssetHistoryPoint(timestampSec = 100L, priceToman = 100.0),
            AssetHistoryPoint(timestampSec = 200L, priceToman = 110.0)
        )
        val b = listOf(
            AssetHistoryPoint(timestampSec = 300L, priceToman = 200.0),
            AssetHistoryPoint(timestampSec = 400L, priceToman = 220.0)
        )
        assertNull(ChartComparison.buildSummary(a, b))
    }
}

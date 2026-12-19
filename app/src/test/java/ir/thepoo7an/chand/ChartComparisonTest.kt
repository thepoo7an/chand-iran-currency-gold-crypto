package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.network.ChartComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    }
}

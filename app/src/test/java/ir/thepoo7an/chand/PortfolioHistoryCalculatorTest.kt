package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.PortfolioHistoryCalculator
import ir.thepoo7an.chand.data.PriceSample
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioHistoryCalculatorTest {

    @Test
    fun `compute aligns staggered assets includes cash IRT and aggregates lots`() {
        val nowSec = 10_000L
        val holdings = listOf(
            PortfolioHolding(id = "cash", assetId = MarketViewModel.TOMAN_ASSET_ID, quantity = 500_000.0),
            PortfolioHolding(id = "u1", assetId = "USD", quantity = 10.0),
            PortfolioHolding(id = "u2", assetId = "USD", quantity = 5.0),
            PortfolioHolding(id = "e1", assetId = "EUR", quantity = 2.0)
        )
        val samples = mapOf(
            "USD" to listOf(
                PriceSample(timestampSec = 8_000L, price = 90_000.0),
                PriceSample(timestampSec = 8_500L, price = 100_000.0),
                PriceSample(timestampSec = 9_000L, price = 102_000.0)
            ),
            "EUR" to listOf(
                PriceSample(timestampSec = 8_500L, price = 110_000.0),
                PriceSample(timestampSec = 9_500L, price = 115_000.0)
            )
        )

        val points = PortfolioHistoryCalculator.compute(
            holdings = holdings,
            samplesByAsset = samples,
            nowSec = nowSec
        )

        // Starts at 8500s (first time both USD and EUR have real samples)
        assertEquals(listOf(8_500L, 9_000L, 9_500L), points.map { it.timestampSec })
        // 8500: 500k + 15*100k + 2*110k = 2_220_000
        assertEquals(2_220_000.0, points[0].totalToman, 0.001)
        // 9000: 500k + 15*102k + 2*110k = 2_250_000
        assertEquals(2_250_000.0, points[1].totalToman, 0.001)
        // 9500: 500k + 15*102k + 2*115k = 2_260_000
        assertEquals(2_260_000.0, points[2].totalToman, 0.001)
    }

    @Test
    fun `compute returns empty when fewer than two points exist or only cash is held`() {
        val nowSec = 10_000L
        assertTrue(
            PortfolioHistoryCalculator.compute(
                holdings = listOf(
                    PortfolioHolding(id = "cash", assetId = MarketViewModel.TOMAN_ASSET_ID, quantity = 1_000_000.0)
                ),
                samplesByAsset = emptyMap(),
                nowSec = nowSec
            ).isEmpty()
        )
        assertTrue(
            PortfolioHistoryCalculator.compute(
                holdings = listOf(PortfolioHolding(id = "u1", assetId = "USD", quantity = 10.0)),
                samplesByAsset = mapOf("USD" to listOf(PriceSample(timestampSec = 9_000L, price = 100_000.0))),
                nowSec = nowSec
            ).isEmpty()
        )
    }

    @Test
    fun `compute ignores samples outside window and non-positive prices`() {
        val nowSec = 100_000L
        val holdings = listOf(PortfolioHolding(id = "u1", assetId = "USD", quantity = 2.0))
        val samples = mapOf(
            "USD" to listOf(
                PriceSample(timestampSec = nowSec - 30L * 3600L, price = 80_000.0),
                PriceSample(timestampSec = nowSec - 2_000L, price = -10.0),
                PriceSample(timestampSec = nowSec - 1_000L, price = 100_000.0),
                PriceSample(timestampSec = nowSec - 500L, price = 105_000.0)
            )
        )

        val points = PortfolioHistoryCalculator.compute(
            holdings = holdings,
            samplesByAsset = samples,
            nowSec = nowSec
        )

        assertEquals(2, points.size)
        assertEquals(200_000.0, points[0].totalToman, 0.001)
        assertEquals(210_000.0, points[1].totalToman, 0.001)
    }

    @Test
    fun `nearestPointAt returns closest recorded point or null when empty`() {
        val points = listOf(
            ir.thepoo7an.chand.data.PortfolioHistoryPoint(timestampSec = 100L, totalToman = 1_000.0),
            ir.thepoo7an.chand.data.PortfolioHistoryPoint(timestampSec = 200L, totalToman = 2_000.0),
            ir.thepoo7an.chand.data.PortfolioHistoryPoint(timestampSec = 500L, totalToman = 5_000.0)
        )
        assertEquals(null, PortfolioHistoryCalculator.nearestPointAt(emptyList(), 150L))
        assertEquals(100L, PortfolioHistoryCalculator.nearestPointAt(points, 120L)?.timestampSec)
        assertEquals(200L, PortfolioHistoryCalculator.nearestPointAt(points, 280L)?.timestampSec)
        assertEquals(500L, PortfolioHistoryCalculator.nearestPointAt(points, 999L)?.timestampSec)
    }

    @Test
    fun `computeDetailed reports partial asset coverage and collecting state`() {
        val nowSec = 10_000L
        val holdings = listOf(
            PortfolioHolding(id = "cash", assetId = MarketViewModel.TOMAN_ASSET_ID, quantity = 100_000.0),
            PortfolioHolding(id = "u1", assetId = "USD", quantity = 10.0),
            PortfolioHolding(id = "e1", assetId = "EUR", quantity = 5.0)
        )
        val collecting = PortfolioHistoryCalculator.computeDetailed(
            holdings = holdings,
            samplesByAsset = emptyMap(),
            nowSec = nowSec
        )
        assertTrue(collecting.points.isEmpty())
        assertEquals(0, collecting.includedAssetCount)
        assertEquals(2, collecting.totalNonCashAssetCount)

        val partial = PortfolioHistoryCalculator.computeDetailed(
            holdings = holdings,
            samplesByAsset = mapOf(
                "USD" to listOf(
                    PriceSample(timestampSec = 9_000L, price = 100_000.0),
                    PriceSample(timestampSec = 9_500L, price = 101_000.0)
                )
            ),
            nowSec = nowSec
        )
        assertEquals(2, partial.points.size)
        assertEquals(1, partial.includedAssetCount)
        assertEquals(2, partial.totalNonCashAssetCount)
    }
}

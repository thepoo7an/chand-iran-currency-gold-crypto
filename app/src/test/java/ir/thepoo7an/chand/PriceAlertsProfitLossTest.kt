package ir.thepoo7an.chand

import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.alerts.PriceAlertWorker
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `PROFIT_LOSS_PERCENT` measures the user's own position against the average buy price recorded in the
 * portfolio, so these tests pin the three things that could make it lie: the band arithmetic, the
 * once-per-crossing hysteresis on each side, and the refusal to fire without a recorded cost basis.
 */
class PriceAlertsProfitLossTest {

    private fun asset(
        id: String,
        priceToman: Double,
        freshness: DataFreshness = DataFreshness.LIVE
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = AssetCategory.GOLD,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        change24hPercent = 0.0,
        isChange24hAvailable = true,
        freshness = freshness
    )

    private fun alert(
        threshold: Double? = 20.0,
        assetId: String = "GOLD_18K"
    ) = PriceAlert(
        id = "pl_$assetId",
        assetId = assetId,
        ruleType = AlertRuleType.PROFIT_LOSS_PERCENT,
        plPercentThreshold = threshold
    )

    private fun evaluate(
        alerts: List<PriceAlert>,
        price: Double,
        nowMillis: Long,
        averageBuy: Double? = 100_000.0,
        freshness: DataFreshness = DataFreshness.LIVE
    ) = PriceAlertEvaluator.evaluate(
        alerts = alerts,
        assets = listOf(asset("GOLD_18K", price, freshness)),
        nowMillis = nowMillis,
        averageBuyPrices = averageBuy?.let { mapOf("GOLD_18K" to it) } ?: emptyMap()
    )

    @Test
    fun `profit fires once per crossing and re-arms only after leaving the band`() {
        val first = evaluate(alerts = listOf(alert()), price = 121_000.0, nowMillis = 1_000L)
        val fired = first.triggeredMatches.single()
        assertTrue(fired.matchedUpper)
        assertFalse(fired.matchedLower)
        assertEquals(21.0, fired.matchedValuePercent ?: 0.0, 0.001)
        assertEquals(121_000.0, fired.currentPriceToman, 0.001)
        assertEquals(1_000L, first.updatedAlerts.single().lastTriggeredAtMillis)

        // Still inside the band: the alert is already triggered, so no second notification.
        val still = evaluate(alerts = first.updatedAlerts, price = 124_000.0, nowMillis = 2_000L)
        assertTrue(still.triggeredMatches.isEmpty())
        assertEquals(1_000L, still.updatedAlerts.single().lastTriggeredAtMillis)

        // Back inside the band: re-arms silently, without notifying.
        val rearmed = evaluate(alerts = still.updatedAlerts, price = 104_000.0, nowMillis = 3_000L)
        assertTrue(rearmed.triggeredMatches.isEmpty())
        assertFalse(rearmed.updatedAlerts.single().triggeredUpper)

        // Crossing again fires again.
        val again = evaluate(alerts = rearmed.updatedAlerts, price = 123_000.0, nowMillis = 4_000L)
        assertEquals(1, again.triggeredMatches.size)
        assertTrue(again.triggeredMatches.single().matchedUpper)
        assertEquals(4_000L, again.updatedAlerts.single().lastTriggeredAtMillis)
    }

    @Test
    fun `a loss fills the lower side of the same band`() {
        val outcome = evaluate(alerts = listOf(alert()), price = 78_000.0, nowMillis = 5_000L)
        val fired = outcome.triggeredMatches.single()
        assertFalse(fired.matchedUpper)
        assertTrue(fired.matchedLower)
        assertEquals(-22.0, fired.matchedValuePercent ?: 0.0, 0.001)
        assertTrue(outcome.updatedAlerts.single().triggeredLower)
        assertFalse(outcome.updatedAlerts.single().triggeredUpper)
    }

    @Test
    fun `a holding without a recorded buy price stays armed and silent`() {
        val before = alert()
        val outcome = evaluate(alerts = listOf(before), price = 5_000_000.0, nowMillis = 6_000L, averageBuy = null)
        assertTrue(outcome.triggeredMatches.isEmpty())
        assertEquals(before, outcome.updatedAlerts.single())
    }

    @Test
    fun `a cached or unavailable quote neither fires nor disarms`() {
        val triggered = PriceAlert(
            id = "pl_armed",
            assetId = "GOLD_18K",
            ruleType = AlertRuleType.PROFIT_LOSS_PERCENT,
            plPercentThreshold = 20.0,
            triggeredUpper = true
        )
        for (freshness in listOf(DataFreshness.CACHED, DataFreshness.UNAVAILABLE)) {
            val outcome = evaluate(
                alerts = listOf(triggered),
                price = 300_000.0,
                nowMillis = 7_000L,
                freshness = freshness
            )
            assertTrue(freshness.name, outcome.triggeredMatches.isEmpty())
            assertTrue(freshness.name, outcome.updatedAlerts.single().triggeredUpper)
        }
    }

    @Test
    fun `the threshold must be a sane positive percentage`() {
        assertTrue(alert(threshold = 20.0).hasValidBounds)
        assertFalse(alert(threshold = null).hasValidBounds)
        assertFalse(alert(threshold = 0.0).hasValidBounds)
        assertFalse(alert(threshold = -5.0).hasValidBounds)
        assertFalse(alert(threshold = 501.0).hasValidBounds)
    }

    @Test
    fun `two lots of one asset are averaged by quantity for the alert`() {
        val averages = PriceAlertWorker.weightedAverageBuyPrices(
            listOf(
                PortfolioHolding(
                    id = "h1",
                    assetId = "GOLD_18K",
                    quantity = 1.0,
                    averageBuyPriceToman = 100_000.0
                ),
                PortfolioHolding(
                    id = "h2",
                    assetId = "GOLD_18K",
                    quantity = 3.0,
                    averageBuyPriceToman = 140_000.0
                ),
                // No cost basis: cannot contribute a number to a money notification.
                PortfolioHolding(id = "h3", assetId = "USD", quantity = 10.0, averageBuyPriceToman = null),
                // Zero quantity: nothing is held, so there is no position to talk about.
                PortfolioHolding(id = "h4", assetId = "SILVER", quantity = 0.0, averageBuyPriceToman = 5_000.0)
            )
        )
        assertEquals(1, averages.size)
        assertEquals(130_000.0, averages["GOLD_18K"] ?: 0.0, 0.001)
        assertNull(averages["USD"])
        assertNull(averages["SILVER"])
        assertNotNull(averages)
    }
}

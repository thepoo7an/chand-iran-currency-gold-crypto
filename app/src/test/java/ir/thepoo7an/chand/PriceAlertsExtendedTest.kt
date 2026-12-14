package ir.thepoo7an.chand

import ir.thepoo7an.chand.alerts.PriceAlertEvaluator
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceAlertsExtendedTest {

    private fun asset(
        id: String,
        priceToman: Double,
        change24hPercent: Double = 0.0,
        isChange24hAvailable: Boolean = true,
        freshness: DataFreshness = DataFreshness.LIVE,
        isCalculatedPrice: Boolean = false,
        disputed: Boolean = false
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = AssetCategory.FIAT,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        change24hPercent = change24hPercent,
        isChange24hAvailable = isChange24hAvailable,
        freshness = freshness,
        isCalculatedPrice = isCalculatedPrice,
        disputed = disputed
    )

    @Test
    fun `hasValidBounds validates CHANGE_PERCENT_24H and USDT_USD_SPREAD ranges`() {
        assertTrue(
            PriceAlert(
                id = "c1",
                assetId = "USD",
                ruleType = AlertRuleType.CHANGE_PERCENT_24H,
                changePercentThreshold = 5.0
            ).hasValidBounds
        )
        assertFalse(
            PriceAlert(
                id = "c_zero",
                assetId = "USD",
                ruleType = AlertRuleType.CHANGE_PERCENT_24H,
                changePercentThreshold = 0.0
            ).hasValidBounds
        )
        assertFalse(
            PriceAlert(
                id = "c_over",
                assetId = "USD",
                ruleType = AlertRuleType.CHANGE_PERCENT_24H,
                changePercentThreshold = 600.0
            ).hasValidBounds
        )
        assertTrue(
            PriceAlert(
                id = "s1",
                assetId = "USD",
                ruleType = AlertRuleType.USDT_USD_SPREAD,
                spreadPercentThreshold = 2.5
            ).hasValidBounds
        )
        assertFalse(
            PriceAlert(
                id = "s_over",
                assetId = "USD",
                ruleType = AlertRuleType.USDT_USD_SPREAD,
                spreadPercentThreshold = 150.0
            ).hasValidBounds
        )
    }

    @Test
    fun `CHANGE_PERCENT_24H fires on positive and negative crossings with hysteresis and skips cached quotes`() {
        val alert = PriceAlert(
            id = "pct_1",
            assetId = "BTC",
            ruleType = AlertRuleType.CHANGE_PERCENT_24H,
            changePercentThreshold = 4.0,
            isEnabled = true
        )

        // Cached or missing 24h delta does not trigger
        val cachedRes = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(asset("BTC", 5_000_000_000.0, change24hPercent = 8.0, freshness = DataFreshness.CACHED)),
            nowMillis = 1000L
        )
        assertTrue(cachedRes.triggeredMatches.isEmpty())

        val noDeltaRes = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(asset("BTC", 5_000_000_000.0, change24hPercent = 8.0, isChange24hAvailable = false)),
            nowMillis = 2000L
        )
        assertTrue(noDeltaRes.triggeredMatches.isEmpty())

        // Crosses +4% -> triggers upper once
        val firedUp = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(asset("BTC", 5_000_000_000.0, change24hPercent = 4.5)),
            nowMillis = 3000L
        )
        assertEquals(1, firedUp.triggeredMatches.size)
        assertTrue(firedUp.triggeredMatches.single().matchedUpper)
        assertEquals(4.5, firedUp.triggeredMatches.single().matchedValuePercent!!, 0.001)

        // Remains above +4% -> suppressed by hysteresis
        val suppressed = PriceAlertEvaluator.evaluate(
            firedUp.updatedAlerts,
            listOf(asset("BTC", 5_100_000_000.0, change24hPercent = 6.2)),
            nowMillis = 4000L
        )
        assertTrue(suppressed.triggeredMatches.isEmpty())

        // Moves inside (-4%, +4%) -> re-arms automatically
        val rearmed = PriceAlertEvaluator.evaluate(
            suppressed.updatedAlerts,
            listOf(asset("BTC", 4_900_000_000.0, change24hPercent = 1.2)),
            nowMillis = 5000L
        )
        assertFalse(rearmed.updatedAlerts.single().isTriggered)

        // Crosses -4% -> fires lower
        val firedLow = PriceAlertEvaluator.evaluate(
            rearmed.updatedAlerts,
            listOf(asset("BTC", 4_700_000_000.0, change24hPercent = -4.2)),
            nowMillis = 6000L
        )
        assertEquals(1, firedLow.triggeredMatches.size)
        assertTrue(firedLow.triggeredMatches.single().matchedLower)
        assertEquals(-4.2, firedLow.triggeredMatches.single().matchedValuePercent!!, 0.001)
    }

    @Test
    fun `USDT_USD_SPREAD triggers on spread crossing and rejects calculated or disputed USD`() {
        val alert = PriceAlert(
            id = "spread_1",
            assetId = "USD",
            ruleType = AlertRuleType.USDT_USD_SPREAD,
            spreadPercentThreshold = 2.0,
            isEnabled = true
        )

        // Calculated USD must be skipped
        val calculatedUsd = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(
                asset("USD", 105_000.0, isCalculatedPrice = true),
                asset("USDT", 100_000.0)
            ),
            nowMillis = 1000L
        )
        assertTrue(calculatedUsd.triggeredMatches.isEmpty())

        // Disputed USDT must be skipped
        val disputedUsdt = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(
                asset("USD", 105_000.0),
                asset("USDT", 100_000.0, disputed = true)
            ),
            nowMillis = 2000L
        )
        assertTrue(disputedUsdt.triggeredMatches.isEmpty())

        // Spread = (103,000 - 100,000) / 100,000 * 100 = 3.0% >= 2.0% -> fires!
        val fired = PriceAlertEvaluator.evaluate(
            listOf(alert),
            listOf(
                asset("USD", 103_000.0),
                asset("USDT", 100_000.0)
            ),
            nowMillis = 3000L
        )
        assertEquals(1, fired.triggeredMatches.size)
        val match = fired.triggeredMatches.single()
        assertTrue(match.matchedUpper)
        assertNotNull(match.matchedValuePercent)
        assertEquals(3.0, match.matchedValuePercent!!, 0.001)
        assertEquals(3_000.0, match.currentPriceToman, 0.01)
    }
}

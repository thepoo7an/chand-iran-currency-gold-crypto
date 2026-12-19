package ir.thepoo7an.chand

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.PortfolioValuation
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class PortfolioValuationTest {

    private fun asset(
        id: String,
        category: AssetCategory,
        priceToman: Double,
        change24hToman: Double = 0.0,
        change24hPercent: Double = 0.0,
        isChange24hAvailable: Boolean = true,
        freshness: DataFreshness = DataFreshness.LIVE
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = category,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        change24hToman = change24hToman,
        change24hPercent = change24hPercent,
        isChange24hAvailable = isChange24hAvailable,
        freshness = freshness
    )

    @Test
    fun `evaluate returns empty zeroed summary when holdings list is empty`() {
        val summary = PortfolioValuation.evaluate(emptyList(), emptyList())
        assertTrue(summary.items.isEmpty())
        assertEquals(0.0, summary.totalToman, 0.001)
        assertNull(summary.totalUsd)
        assertNull(summary.change24hToman)
        assertFalse(summary.hasCompleteChange24h)
        assertEquals(0, summary.pricedCount)
        assertEquals(0, summary.unpricedCount)
    }

    @Test
    fun `evaluate aggregates mixed fiat gold and Toman cash with approx USD and category shares`() {
        val usd = asset(
            id = "USD",
            category = AssetCategory.FIAT,
            priceToman = 100_000.0,
            change24hToman = 2_000.0,
            change24hPercent = 2.04
        )
        val gold = asset(
            id = "GOLD_18K",
            category = AssetCategory.GOLD,
            priceToman = 5_000_000.0,
            change24hToman = 100_000.0,
            change24hPercent = 2.04
        )
        val holdings = listOf(
            PortfolioHolding(id = "h1", assetId = "USD", quantity = 100.0),          // 10,000,000
            PortfolioHolding(id = "h2", assetId = "GOLD_18K", quantity = 2.0),      // 10,000,000
            PortfolioHolding(id = "h3", assetId = MarketViewModel.TOMAN_ASSET_ID, quantity = 5_000_000.0) // 5,000,000
        )

        val summary = PortfolioValuation.evaluate(holdings, listOf(usd, gold))

        assertEquals(25_000_000.0, summary.totalToman, 0.01)
        assertNotNull(summary.totalUsd)
        assertEquals(250.0, summary.totalUsd!!, 0.01)
        assertEquals(3, summary.pricedCount)
        assertEquals(0, summary.unpricedCount)

        // Category allocation: FIAT (USD 10M + IRT 5M = 15M -> 60%), GOLD (10M -> 40%)
        val fiatShare = summary.categories.first { it.category == AssetCategory.FIAT }.sharePercent
        val goldShare = summary.categories.first { it.category == AssetCategory.GOLD }.sharePercent
        assertEquals(60.0, fiatShare, 0.01)
        assertEquals(40.0, goldShare, 0.01)

        // 24h delta: 100 * 2000 + 2 * 100000 = 400,000 TMN; Toman cash lacks market delta so incomplete
        assertEquals(400_000.0, summary.change24hToman!!, 0.01)
        assertFalse(summary.hasCompleteChange24h)
    }

    @Test
    fun `evaluate reports complete 24h change when all holdings publish valid deltas and flags unpriced assets`() {
        val usd = asset(
            id = "USD",
            category = AssetCategory.FIAT,
            priceToman = 100_000.0,
            change24hToman = 10_000.0,
            change24hPercent = 11.11
        )
        val missing = asset(
            id = "EUR",
            category = AssetCategory.FIAT,
            priceToman = 0.0,
            freshness = DataFreshness.UNAVAILABLE
        )
        val holdings = listOf(
            PortfolioHolding(id = "h_usd", assetId = "USD", quantity = 10.0),
            PortfolioHolding(id = "h_eur", assetId = "EUR", quantity = 5.0)
        )

        val summary = PortfolioValuation.evaluate(holdings, listOf(usd, missing))
        assertEquals(1_000_000.0, summary.totalToman, 0.01)
        assertEquals(1, summary.pricedCount)
        assertEquals(1, summary.unpricedCount)
        assertTrue(summary.hasCompleteChange24h)
        assertEquals(100_000.0, summary.change24hToman!!, 0.01)
        assertFalse(summary.items.first { it.holding.id == "h_eur" }.isPriced)
    }

    @Test
    fun `evaluate computes cost basis and P&L only for holdings with valid averageBuyPriceToman`() {
        val usd = asset("USD", AssetCategory.FIAT, priceToman = 110_000.0)
        val gold = asset("GOLD_18K", AssetCategory.GOLD, priceToman = 4_500_000.0)
        val eur = asset("EUR", AssetCategory.FIAT, priceToman = 120_000.0)
        val holdings = listOf(
            PortfolioHolding(id = "p_usd", assetId = "USD", quantity = 10.0, averageBuyPriceToman = 100_000.0), // cost 1M, val 1.1M, +100k (+10%)
            PortfolioHolding(id = "p_gold", assetId = "GOLD_18K", quantity = 1.0, averageBuyPriceToman = 5_000_000.0), // cost 5M, val 4.5M, -500k (-10%)
            PortfolioHolding(id = "p_eur", assetId = "EUR", quantity = 5.0, averageBuyPriceToman = null), // excluded from P&L
            PortfolioHolding(id = "p_bad", assetId = "USD", quantity = 1.0, averageBuyPriceToman = -10.0) // invalid buy price ignored
        )

        val summary = PortfolioValuation.evaluate(holdings, listOf(usd, gold, eur))

        assertEquals(2, summary.costBasisCount)
        assertEquals(6_000_000.0, summary.totalCostBasisToman ?: -1.0, 0.01)
        assertEquals(-400_000.0, summary.totalProfitLossToman ?: 0.0, 0.01)
        assertEquals((-400_000.0 / 6_000_000.0) * 100.0, summary.totalProfitLossPercent ?: 0.0, 0.01)

        val usdItem = summary.items.first { it.holding.id == "p_usd" }
        assertEquals(1_000_000.0, usdItem.costBasisToman ?: -1.0, 0.01)
        assertEquals(100_000.0, usdItem.profitLossToman ?: 0.0, 0.01)
        assertEquals(10.0, usdItem.profitLossPercent ?: 0.0, 0.01)

        val eurItem = summary.items.first { it.holding.id == "p_eur" }
        assertNull(eurItem.costBasisToman)
        assertNull(eurItem.profitLossToman)

        val badItem = summary.items.first { it.holding.id == "p_bad" }
        assertNull(badItem.costBasisToman)
    }

    @Test
    fun `PreferencesRepository round-trips portfolio holdings in DataStore`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        val sample = listOf(
            PortfolioHolding(
                id = "p1",
                assetId = "USD",
                quantity = 150.5,
                note = "Savings",
                updatedAtMillis = 1234L,
                averageBuyPriceToman = 95_000.0
            ),
            PortfolioHolding(id = "p2", assetId = "GOLD_18K", quantity = 4.25, note = "", updatedAtMillis = 5678L)
        )

        repo.savePortfolioHoldings(sample)
        assertEquals(sample, repo.getPortfolioHoldings())
        assertEquals(sample, repo.portfolioHoldingsFlow.first())

        repo.savePortfolioHoldings(emptyList())
        assertTrue(repo.getPortfolioHoldings().isEmpty())
    }
}

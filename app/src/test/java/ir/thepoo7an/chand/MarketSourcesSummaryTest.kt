package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.MarketSourcesSummary
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Sources: N" must be backed by a real provider list: one row per provider, its newest fetch time,
 * and the assets it feeds.
 */
class MarketSourcesSummaryTest {

    private fun asset(
        id: String = "",
        nameEn: String = id,
        provider: String = "Bitpin",
        fetchedAtMillis: Long = 1_700_000_000_000L,
        priceToman: Double = 292_890.0
    ): MarketAsset = MarketAsset(
        id = id,
        symbol = id,
        nameFa = "دارایی $id",
        nameEn = nameEn,
        category = AssetCategory.FIAT,
        badgeText = "🏷",
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        sourceLabel = provider,
        updatedAtMillis = fetchedAtMillis,
        fetchedAtMillis = fetchedAtMillis
    )

    @Test
    fun `providers are grouped once each with the newest fetch time`() {
        val groups = MarketSourcesSummary.build(
            listOf(
                asset("USD", "US Dollar", "Bitpin", 1_000L),
                asset("EUR", "Euro", "Bitpin", 2_000L),
                asset("USDT", "Tether", "Wallex", 3_000L)
            ),
            isFa = false,
            strings = EnStrings
        )

        assertEquals(2, groups.size)
        assertEquals(2, MarketSourcesSummary.providerCount(listOf(asset("USD"), asset("EUR", provider = "Wallex"))))
        val bitpin = groups.first { it.label == "Bitpin" }
        assertEquals(2, bitpin.assetCount)
        assertEquals("the newest fetch wins", 2_000L, bitpin.lastFetchedMillis)
        assertEquals("Euro, US Dollar", bitpin.assetsLabel)
    }

    @Test
    fun `a provider that feeds many assets lists a bounded number plus a counter`() {
        val many = (1..6).map { index -> asset("A$index", "Asset $index", "Bitpin") }

        val row = MarketSourcesSummary.build(many, isFa = false, strings = EnStrings).single()

        assertEquals(6, row.assetCount)
        assertTrue("the row must stay short, was ${row.assetsLabel}", row.assetsLabel.endsWith("+2"))
        assertEquals(
            "Asset 1, Asset 2, Asset 3, Asset 4 +2",
            row.assetsLabel
        )
    }

    @Test
    fun `long provider attributions use the short label and a stable tag key`() {
        val groups = MarketSourcesSummary.build(
            listOf(asset("USD", provider = "Calculated Median (Wallex+Bitpin+Nobitex)")),
            isFa = false,
            strings = EnStrings
        )

        assertEquals("Median", groups.single().label)
        assertEquals("median", groups.single().key)

        val faGroups = MarketSourcesSummary.build(
            listOf(asset("USD", provider = "Calculated Median (Wallex+Bitpin+Nobitex)")),
            isFa = true,
            strings = FaStrings
        )
        assertEquals("میانه", faGroups.single().label)
        assertEquals("the tag key must not depend on the locale", "median", faGroups.single().key)
    }

    @Test
    fun `assets without a provider or a price are not counted`() {
        val groups = MarketSourcesSummary.build(
            listOf(
                asset("USD", provider = ""),
                asset("EUR", provider = "Bitpin", priceToman = 0.0),
                asset("GBP", provider = "Wallex")
            ),
            isFa = false,
            strings = EnStrings
        )

        assertEquals(1, groups.size)
        assertEquals("Wallex", groups.single().label)
    }
}

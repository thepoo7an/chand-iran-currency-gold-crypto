package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceDisplayUnit
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.ui.components.AssetChange
import ir.thepoo7an.chand.ui.components.AssetChangePresentation
import ir.thepoo7an.chand.ui.components.AssetTrendPresentation
import ir.thepoo7an.chand.ui.components.ChangeBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One asset, one number.
 *
 * The reported bug: the USD card read `-1.9%` while the detail sheet for the very same snapshot read
 * `+2.6%`. Both numbers were "correct" - the card printed the exchange's published 24h change, the sheet
 * recomputed a change from the sparkline (first sample → last sample) whenever that series spanned six
 * hours - but they answered two different questions under one label.
 *
 * The rule these tests pin: the 24h figure always comes from the provider (card and sheet print the same
 * string), and a series measurement is only used for another range or a scrubbed point, where the label
 * says so.
 */
class AssetChangeConsistencyTest {

    private fun asset(
        id: String = "USD",
        category: AssetCategory = AssetCategory.FIAT,
        changeToman: Double = -19_000.0,
        changePct: Double = -1.9,
        changeUsd: Double? = null,
        changeAvailable: Boolean = true,
        usdPerBarrel: Boolean = false,
        sparkline: List<Double> = listOf(1_000_000.0, 1_010_000.0, 1_026_000.0)
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = category,
        badgeText = id.take(2),
        accentHex = 0xFF10B981,
        priceToman = 1_000_000.0,
        priceUsd = if (usdPerBarrel) 71.5 else null,
        change24hPercent = changePct,
        change24hToman = changeToman,
        change24hUsd = changeUsd,
        sparkline = sparkline,
        freshness = DataFreshness.LIVE,
        primaryUnit = if (usdPerBarrel) PriceDisplayUnit.USD_PER_BARREL else PriceDisplayUnit.TOMAN,
        isChange24hAvailable = changeAvailable
    )

    @Test
    fun `the card and the 24 hour detail view print the same change from one snapshot`() {
        val usd = asset()
        val cardLabel = AssetTrendPresentation.deltaLabel(usd, usePersianDigits = false, hasDisplayChange = true)

        // Exactly the situation that produced the bug: enough history for the sheet to prefer the series.
        val sheetChange = AssetChangePresentation.forDetailSheet(
            asset = usd,
            selectedRange = TimeRange.H24,
            hasSufficientHistory = true,
            isScrubbing = false,
            chartOpenPrice = usd.sparkline.first(),
            chartTargetPrice = usd.sparkline.last()
        )
        val sheetBadge = AssetChangePresentation.badgeText(usd, sheetChange, usePersianDigits = false)

        assertEquals("24 hours is the provider's own number", ChangeBasis.PUBLISHED_24H, sheetChange.basis)
        assertEquals(-1.9, sheetChange.percent, 1e-9)
        assertNotNull(cardLabel)
        assertEquals("the two screens must print one string", cardLabel, sheetBadge)
        assertTrue("the published percent is shown", cardLabel!!.contains("1.9"))
        assertFalse("the series' +2.6% must not leak into a 24h label", cardLabel.contains("2.6"))
    }

    @Test
    fun `the series measurement still exists for a range, and is a different number`() {
        // What the sheet used to show for "24h": the sparkline's own first → last move.
        val seriesChange = AssetChangePresentation.fromChart(
            openPrice = 1_000_000.0,
            targetPrice = 1_026_000.0,
            basis = ChangeBasis.CHART_RANGE
        )
        assertEquals(26_000.0, seriesChange.amount, 1e-9)
        assertEquals(2.6, seriesChange.percent, 1e-9)
        assertEquals(ChangeBasis.CHART_RANGE, seriesChange.basis)
        assertTrue(seriesChange.isPeriodChange)
    }

    @Test
    fun `fiat gold coin and crypto all show the published change on 24 hours`() {
        AssetCategory.entries.forEach { category ->
            val asset = asset(id = "A_" + category.name, category = category)
            val change = AssetChangePresentation.forDetailSheet(
                asset = asset,
                selectedRange = TimeRange.H24,
                hasSufficientHistory = true,
                isScrubbing = false,
                chartOpenPrice = 1_000_000.0,
                chartTargetPrice = 1_026_000.0
            )
            assertEquals("category ${category.name}", ChangeBasis.PUBLISHED_24H, change.basis)
            assertEquals("category ${category.name}", -1.9, change.percent, 1e-9)
        }
    }

    @Test
    fun `oil measures its change in dollars, never in the toman field`() {
        val oil = asset(
            id = "BRENT",
            category = AssetCategory.OIL,
            usdPerBarrel = true,
            changeToman = 9_999_999.0,
            changeUsd = -1.2,
            changePct = -1.8
        )

        val change = AssetChangePresentation.published24h(oil)
        assertEquals(-1.2, change.amount, 1e-9)
        val text = AssetChangePresentation.badgeText(oil, change, usePersianDigits = false)
        assertNotNull(text)
        assertTrue("the absolute part stays in dollars: $text", text!!.contains("\$1.2"))
        assertTrue("and carries the percent: $text", text.contains("1.8"))
    }

    @Test
    fun `another range is measured from the series and tagged as a period change`() {
        val btc = asset(id = "BTC", category = AssetCategory.CRYPTO)
        val change = AssetChangePresentation.forDetailSheet(
            asset = btc,
            selectedRange = TimeRange.D7,
            hasSufficientHistory = true,
            isScrubbing = false,
            chartOpenPrice = 1_000_000.0,
            chartTargetPrice = 1_100_000.0
        )

        assertEquals(ChangeBasis.CHART_RANGE, change.basis)
        assertEquals(10.0, change.percent, 1e-9)
        assertTrue(change.isPeriodChange)
    }

    @Test
    fun `scrubbing inside 24 hours is a chart point, not the published change`() {
        val usd = asset()
        val change = AssetChangePresentation.forDetailSheet(
            asset = usd,
            selectedRange = TimeRange.H24,
            hasSufficientHistory = true,
            isScrubbing = true,
            chartOpenPrice = 1_000_000.0,
            chartTargetPrice = 1_005_000.0
        )

        assertEquals(ChangeBasis.CHART_POINT, change.basis)
        assertEquals(0.5, change.percent, 1e-9)
        assertTrue("the label must not claim a 24h change here", change.isPeriodChange)
    }

    @Test
    fun `a provider that published no change prints nothing instead of zero`() {
        val asset = asset(changeToman = 0.0, changePct = 0.0, changeAvailable = false)

        assertNull(AssetChangePresentation.badgeText(asset, AssetChangePresentation.published24h(asset), false))
        assertNull(AssetTrendPresentation.deltaLabel(asset, usePersianDigits = false, hasDisplayChange = false))

        val sheetChange = AssetChangePresentation.forDetailSheet(
            asset = asset,
            selectedRange = TimeRange.H24,
            hasSufficientHistory = true,
            isScrubbing = false,
            chartOpenPrice = 1_000_000.0,
            chartTargetPrice = 1_020_000.0
        )
        assertFalse(sheetChange.isAvailable)
        assertNull(AssetChangePresentation.badgeText(asset, sheetChange, false))
    }

    @Test
    fun `a genuinely flat day still shows an honest zero on both screens`() {
        val flat = asset(changeToman = 0.0, changePct = 0.0, sparkline = listOf(1_000_000.0, 1_000_000.0))

        val card = AssetTrendPresentation.deltaLabel(flat, usePersianDigits = false, hasDisplayChange = true)
        val sheet = AssetChangePresentation.badgeText(
            flat,
            AssetChangePresentation.forDetailSheet(flat, TimeRange.H24, true, false, 1_000_000.0, 1_000_000.0),
            usePersianDigits = false
        )

        assertEquals(card, sheet)
        assertNotNull(card)
        assertTrue("a flat series prints a zero, not a blank: $card", card!!.contains("0"))
    }

    @Test
    fun `the same resolution feeds persian digits`() {
        val usd = asset(changeToman = 19_000.0, changePct = 1.9)
        val change = AssetChangePresentation.forDetailSheet(
            asset = usd,
            selectedRange = TimeRange.H24,
            hasSufficientHistory = false,
            isScrubbing = false,
            chartOpenPrice = null,
            chartTargetPrice = null
        )

        val latin = AssetChangePresentation.badgeText(usd, change, usePersianDigits = false)!!
        val persian = AssetChangePresentation.badgeText(usd, change, usePersianDigits = true)!!

        assertTrue(latin.contains("1.9"))
        assertTrue("Persian digits are rendered: $persian", persian.contains("۱٫۹") || persian.contains("۱.۹"))
        assertEquals(AssetTrendPresentation.deltaLabel(usd, usePersianDigits = true, hasDisplayChange = true), persian)
    }

    @Test
    fun `a basis without a chart still reports the published change`() {
        // The sheet opens before any series exists: it must not fall back to a zero.
        val usd = asset()
        val change = AssetChangePresentation.forDetailSheet(
            asset = usd,
            selectedRange = TimeRange.D7,
            hasSufficientHistory = false,
            isScrubbing = false,
            chartOpenPrice = 0.0,
            chartTargetPrice = 0.0
        )

        assertEquals(ChangeBasis.PUBLISHED_24H, change.basis)
        assertEquals(-1.9, change.percent, 1e-9)
    }

    @Test
    fun `an empty chart target is unavailable rather than a fabricated minus hundred percent`() {
        val change = AssetChangePresentation.fromChart(0.0, 1_000_000.0, ChangeBasis.CHART_RANGE)

        assertFalse(change.isAvailable)
        assertEquals(0.0, change.percent, 1e-9)
        assertEquals(AssetChange(0.0, 0.0, false, ChangeBasis.CHART_RANGE), change)
    }
}

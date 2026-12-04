package ir.thepoo7an.chand

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.strings.EnWidgetStrings
import ir.thepoo7an.chand.ui.strings.FaWidgetStrings
import ir.thepoo7an.chand.ui.strings.widgetStringsFor
import ir.thepoo7an.chand.widget.WidgetAssetSelection
import ir.thepoo7an.chand.widget.WidgetDeepLink
import ir.thepoo7an.chand.widget.WidgetFreshnessLevel
import ir.thepoo7an.chand.widget.WidgetFreshnessModel
import ir.thepoo7an.chand.widget.WidgetFreshnessPresenter
import ir.thepoo7an.chand.widget.WidgetLayoutSpec
import ir.thepoo7an.chand.widget.WidgetListTier
import ir.thepoo7an.chand.widget.WidgetRefreshState
import ir.thepoo7an.chand.widget.WidgetRowPresenter
import ir.thepoo7an.chand.widget.WidgetSparkline
import ir.thepoo7an.chand.widget.WidgetTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logic of the redesigned widgets: size selection, freshness text, rows, selection, sparkline. */
class WidgetRedesignLogicTest {

    private companion object {
        const val NOW = 1_764_244_800_000L
        const val MINUTE = 60_000L
    }

    private fun asset(
        id: String,
        price: Double = 105_000.0,
        changePct: Double = 0.8,
        changeToman: Double = 840.0,
        freshness: DataFreshness = DataFreshness.LIVE,
        fetchedAt: Long = NOW - 2 * MINUTE,
        category: AssetCategory = AssetCategory.FIAT,
        sparkline: List<Double> = emptyList()
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = "نام $id",
        nameEn = "Name $id",
        category = category,
        badgeText = "•",
        accentHex = 0xFF10B981,
        priceToman = price,
        change24hPercent = changePct,
        change24hToman = changeToman,
        freshness = freshness,
        updatedAtMillis = fetchedAt,
        fetchedAtMillis = fetchedAt,
        sparkline = sparkline
    )

    private val faPrefs = AppPreferences(language = AppLanguage.FA, usePersianDigits = true)
    private val enPrefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false)

    // ---- size selection -------------------------------------------------------------------------

    @Test
    fun `list tiers follow the launcher size`() {
        assertEquals(WidgetListTier.HERO, WidgetLayoutSpec.listSpecFor(DpSize(110.dp, 48.dp)).tier)
        assertEquals(WidgetListTier.HERO, WidgetLayoutSpec.listSpecFor(DpSize(300.dp, 60.dp)).tier)

        val medium = WidgetLayoutSpec.listSpecFor(DpSize(150.dp, 110.dp))
        assertEquals(WidgetListTier.LIST, medium.tier)
        assertEquals(3, medium.maxRows)
        assertFalse(medium.showBadge)
        assertFalse(medium.showSparkline)

        val wide = WidgetLayoutSpec.listSpecFor(DpSize(240.dp, 110.dp))
        assertEquals(WidgetListTier.LIST, wide.tier)
        assertTrue(wide.showBadge)

        val rich = WidgetLayoutSpec.listSpecFor(DpSize(300.dp, 170.dp))
        assertEquals(WidgetListTier.RICH, rich.tier)
        assertEquals(4, rich.maxRows)
        assertTrue(rich.showSparkline)

        val narrowRich = WidgetLayoutSpec.listSpecFor(DpSize(240.dp, 230.dp))
        assertEquals(WidgetListTier.RICH, narrowRich.tier)
        assertFalse("no sparkline below 260dp", narrowRich.showSparkline)
        assertEquals(WidgetLayoutSpec.MAX_ROWS, WidgetLayoutSpec.listSpecFor(DpSize(400.dp, 600.dp)).maxRows)
    }

    @Test
    fun `every responsive bucket maps to a layout with at least one row`() {
        WidgetLayoutSpec.RESPONSIVE_SIZES.forEach { size ->
            val spec = WidgetLayoutSpec.listSpecFor(size)
            assertTrue("$size → $spec", spec.maxRows >= 1)
            if (spec.tier != WidgetListTier.HERO) {
                val rowHeight = if (spec.tier == WidgetListTier.RICH) {
                    WidgetLayoutSpec.RICH_ROW_HEIGHT_DP
                } else {
                    WidgetLayoutSpec.LIST_ROW_HEIGHT_DP
                }
                val needed = WidgetLayoutSpec.HEADER_HEIGHT_DP + WidgetLayoutSpec.VERTICAL_PADDING_DP +
                    spec.maxRows * rowHeight
                assertTrue("$size needs ${needed}dp for ${spec.maxRows} rows", needed <= size.height.value)
            }
        }
    }

    @Test
    fun `ticker shows one two or three tiles by width and a list once tall`() {
        assertEquals(1, WidgetLayoutSpec.tickerTileCount(DpSize(110.dp, 48.dp)))
        assertEquals(2, WidgetLayoutSpec.tickerTileCount(DpSize(180.dp, 64.dp)))
        assertEquals(3, WidgetLayoutSpec.tickerTileCount(DpSize(320.dp, 64.dp)))
        assertFalse(WidgetLayoutSpec.tickerUsesList(DpSize(180.dp, 64.dp)))
        assertTrue(WidgetLayoutSpec.tickerUsesList(DpSize(220.dp, 110.dp)))
        // An unspecified size never crashes the selection.
        assertEquals(1, WidgetLayoutSpec.tickerTileCount(DpSize.Unspecified))
        assertEquals(WidgetListTier.LIST, WidgetLayoutSpec.listSpecFor(DpSize.Unspecified).tier)
    }

    // ---- freshness ----------------------------------------------------------------------------

    @Test
    fun `fresh quote shows a relative age in Persian digits`() {
        val model = WidgetFreshnessPresenter.build(
            listOf(asset("USD")), DataFreshness.LIVE, NOW - 2 * MINUTE, AppLanguage.FA, true, NOW
        )
        assertEquals(WidgetFreshnessLevel.LIVE, model.level)
        assertEquals("۲ دقیقه پیش", model.text)
        assertEquals(WidgetFreshnessModel.GLYPH_LIVE, model.glyph)
        assertFalse(model.isStale)
    }

    @Test
    fun `relative age covers just now minutes hours and days`() {
        assertEquals("همین حالا", WidgetFreshnessPresenter.relativeAge(20_000L, FaWidgetStrings, true))
        assertEquals("۵۹ دقیقه پیش", WidgetFreshnessPresenter.relativeAge(59 * MINUTE, FaWidgetStrings, true))
        assertEquals("۳ ساعت پیش", WidgetFreshnessPresenter.relativeAge(3 * 60 * MINUTE + 5, FaWidgetStrings, true))
        assertEquals("2 d ago", WidgetFreshnessPresenter.relativeAge(49 * 60 * MINUTE, EnWidgetStrings, false))
        assertEquals("just now", WidgetFreshnessPresenter.relativeAge(-5_000L, EnWidgetStrings, false))
    }

    @Test
    fun `old data is marked stale and never shown as live`() {
        val old = asset("USD", fetchedAt = NOW - 45 * MINUTE)
        val model = WidgetFreshnessPresenter.build(
            listOf(old), DataFreshness.LIVE, NOW - 45 * MINUTE, AppLanguage.FA, true, NOW
        )
        assertEquals(WidgetFreshnessLevel.STALE, model.level)
        assertEquals(WidgetFreshnessModel.GLYPH_STALE, model.glyph)
        assertEquals("قدیمی · ۴۵ دقیقه پیش", model.text)

        val veryOld = WidgetFreshnessPresenter.build(
            listOf(asset("USD", fetchedAt = NOW - 3 * 60 * MINUTE)),
            DataFreshness.LIVE, NOW - 3 * 60 * MINUTE, AppLanguage.EN, false, NOW
        )
        assertEquals(WidgetFreshnessLevel.STALE, veryOld.level)
        assertEquals("Stale · 3 h ago", veryOld.text)
    }

    @Test
    fun `cached snapshot is stale even when it is recent`() {
        val model = WidgetFreshnessPresenter.build(
            listOf(asset("USD", freshness = DataFreshness.CACHED)),
            DataFreshness.CACHED, NOW - MINUTE, AppLanguage.FA, true, NOW
        )
        assertTrue(model.isStale)
        assertTrue(model.text.startsWith("قدیمی"))
    }

    @Test
    fun `delayed source gets its own marker`() {
        val model = WidgetFreshnessPresenter.build(
            listOf(asset("USD", freshness = DataFreshness.DELAYED)),
            DataFreshness.LIVE, NOW - 2 * MINUTE, AppLanguage.FA, true, NOW
        )
        assertEquals(WidgetFreshnessLevel.DELAYED, model.level)
        assertEquals("با تأخیر · ۲ دقیقه پیش", model.text)
    }

    @Test
    fun `no usable price means the source is reported unavailable`() {
        val model = WidgetFreshnessPresenter.build(
            listOf(asset("USD", price = 0.0, freshness = DataFreshness.UNAVAILABLE)),
            DataFreshness.LIVE, NOW, AppLanguage.FA, true, NOW
        )
        assertEquals(WidgetFreshnessLevel.OFFLINE, model.level)
        assertEquals(FaWidgetStrings.offline, model.text)
        assertEquals(WidgetFreshnessLevel.OFFLINE,
            WidgetFreshnessPresenter.build(emptyList(), DataFreshness.LIVE, NOW, AppLanguage.EN, false, NOW).level)
    }

    @Test
    fun `freshness describes the stalest displayed price`() {
        val model = WidgetFreshnessPresenter.build(
            listOf(asset("USD"), asset("EUR", fetchedAt = NOW - 50 * MINUTE)),
            DataFreshness.LIVE, NOW - 2 * MINUTE, AppLanguage.EN, false, NOW
        )
        assertEquals(WidgetFreshnessLevel.STALE, model.level)
        assertEquals("50 min ago", model.ageText)
    }

    // ---- rows -----------------------------------------------------------------------------------

    @Test
    fun `rising row carries an arrow a sign and a spoken direction`() {
        val row = WidgetRowPresenter.build(asset("USD", changePct = 1.2), faPrefs, DataFreshness.LIVE, NOW - 2 * MINUTE, NOW)
        assertEquals(WidgetTrend.UP, row.trend)
        assertEquals("▲ +۱.۲%", row.changeText)
        assertEquals("دلار", row.label)
        assertEquals("تومان", row.unitText)
        assertEquals("۱۰۵,۰۰۰", row.priceText)
        assertTrue(row.contentDescription, row.contentDescription.contains("افزایش"))
        assertFalse(row.isStale)
    }

    @Test
    fun `falling row uses the down arrow`() {
        val row = WidgetRowPresenter.build(
            asset("GOLD_18K", changePct = -0.4, changeToman = -300.0), enPrefs, DataFreshness.LIVE, NOW - 2 * MINUTE, NOW
        )
        assertEquals(WidgetTrend.DOWN, row.trend)
        assertEquals("▼ -0.4%", row.changeText)
        assertEquals("Gold 18K", row.label)
        assertTrue(row.contentDescription.contains("down"))
    }

    @Test
    fun `stale row has no change chip and no sparkline`() {
        val row = WidgetRowPresenter.build(
            asset("USD", fetchedAt = NOW - 3 * 60 * MINUTE, sparkline = listOf(1.0, 2.0, 3.0, 4.0, 5.0)),
            faPrefs, DataFreshness.LIVE, NOW - 3 * 60 * MINUTE, NOW
        )
        assertTrue(row.isStale)
        assertNull(row.changeText)
        assertEquals(WidgetTrend.NONE, row.trend)
        assertTrue(row.sparkline.isEmpty())
        assertTrue(row.contentDescription.contains(FaWidgetStrings.staleMarker))
    }

    @Test
    fun `unchanged or unavailable rows never print a zero percent`() {
        val flat = WidgetRowPresenter.build(asset("USD", changePct = 0.0, changeToman = 0.0), enPrefs, DataFreshness.LIVE, NOW, NOW)
        assertNull(flat.changeText)
        assertEquals(WidgetTrend.NONE, flat.trend)

        val missing = WidgetRowPresenter.build(
            asset("USD", price = 0.0, freshness = DataFreshness.UNAVAILABLE), enPrefs, DataFreshness.LIVE, NOW, NOW
        )
        assertTrue(missing.isUnavailable)
        assertEquals("—", missing.priceText)
        assertEquals("", missing.unitText)
        assertTrue(missing.contentDescription.contains(EnWidgetStrings.offline))
    }

    @Test
    fun `unknown assets fall back to a short name or the symbol`() {
        val custom = asset("XAU").copy(nameFa = "انس طلا", nameEn = "Gold ounce (spot)")
        assertEquals("انس طلا", WidgetRowPresenter.shortLabel(custom, AppLanguage.FA))
        assertEquals("XAU", WidgetRowPresenter.shortLabel(custom, AppLanguage.EN))
    }

    @Test
    fun `persian and english widget strings are both complete`() {
        val fa = widgetStringsFor(AppLanguage.FA)
        val en = widgetStringsFor(AppLanguage.EN)
        assertEquals(fa.shortNames.keys, en.shortNames.keys)
        assertTrue(fa.minutesAgo("۲").contains("۲"))
        assertTrue(en.minutesAgo("2").contains("2"))
        listOf(fa, en).forEach { s ->
            listOf(s.appName, s.tomanUnit, s.justNow, s.staleMarker, s.delayedMarker, s.offline, s.emptyTitle,
                s.tapToLoad, s.refreshing, s.refreshAction, s.trendUp, s.trendDown, s.trendFlat
            ).forEach { assertTrue(it.isNotBlank()) }
        }
    }

    // ---- selection ------------------------------------------------------------------------------

    private val market = listOf(
        asset("EUR"), asset("USD"), asset("AED"), asset("GBP"), asset("USDT", category = AssetCategory.CRYPTO),
        asset("GOLD_18K", category = AssetCategory.GOLD), asset("COIN_EMAMI", category = AssetCategory.GOLD),
        asset("BTC", category = AssetCategory.CRYPTO), asset("ETH", category = AssetCategory.CRYPTO),
        asset("SOL", category = AssetCategory.CRYPTO)
    )

    @Test
    fun `default watchlist leads with dollar tether gold and coin`() {
        val ids = WidgetAssetSelection.watchlist(market, AppPreferences(), 4).map { it.id }
        assertEquals(listOf("USD", "USDT", "GOLD_18K", "COIN_EMAMI"), ids)
    }

    @Test
    fun `customised watchlist follows the user's pins`() {
        val prefs = AppPreferences(pinnedIds = linkedSetOf("ETH", "GBP"))
        val ids = WidgetAssetSelection.watchlist(market, prefs, 3).map { it.id }
        assertEquals(listOf("ETH", "GBP", "USD"), ids)
    }

    @Test
    fun `crypto and ticker selections`() {
        assertEquals(listOf("BTC", "ETH", "USDT", "SOL"), WidgetAssetSelection.crypto(market, 6).map { it.id })
        assertEquals(listOf("USD", "USDT"), WidgetAssetSelection.ticker(market, AppPreferences(), 2).map { it.id })
        val goldHero = AppPreferences(widgetHeroAssetId = "GOLD_18K")
        assertEquals(listOf("GOLD_18K", "USD", "USDT"), WidgetAssetSelection.ticker(market, goldHero, 3).map { it.id })
        assertTrue(WidgetAssetSelection.watchlist(emptyList(), AppPreferences(), 4).isEmpty())
        assertEquals("USD", WidgetAssetSelection.hero(market, AppPreferences())?.id)
    }

    // ---- sparkline, refresh, deep link -----------------------------------------------------------

    @Test
    fun `sparkline normalizes downsamples and refuses short series`() {
        assertTrue(WidgetSparkline.normalize(listOf(1.0, 2.0, 3.0)).isEmpty())
        assertTrue(WidgetSparkline.normalize(listOf(1.0, Double.NaN, 0.0, 2.0, 3.0)).isEmpty())
        val points = WidgetSparkline.normalize(listOf(10.0, 20.0, 15.0, 30.0))
        assertEquals(listOf(0f, 0.5f, 0.25f, 1f), points)
        val flat = WidgetSparkline.normalize(List(10) { 5.0 })
        assertTrue(flat.all { it == 0.5f })
        val long = WidgetSparkline.normalize(List(200) { it + 1.0 })
        assertEquals(WidgetSparkline.MAX_POINTS, long.size)
        assertEquals(0f, long.first())
        assertEquals(1f, long.last())
    }

    @Test
    fun `refresh spinner shows only while a refresh is recent`() {
        assertFalse(WidgetRefreshState.isVisible(0L, NOW))
        assertTrue(WidgetRefreshState.isVisible(NOW - 5_000L, NOW))
        assertFalse(WidgetRefreshState.isVisible(NOW - WidgetRefreshState.MAX_VISIBLE_MILLIS, NOW))
        assertFalse("a clock jump backwards hides it", WidgetRefreshState.isVisible(NOW + 10_000L, NOW))
    }

    @Test
    fun `deep link accepts only plain asset ids`() {
        assertTrue(WidgetDeepLink.isValidAssetId("GOLD_18K"))
        assertTrue(WidgetDeepLink.isValidAssetId("USD"))
        assertFalse(WidgetDeepLink.isValidAssetId(null))
        assertFalse(WidgetDeepLink.isValidAssetId(""))
        assertFalse(WidgetDeepLink.isValidAssetId("../USD"))
        assertFalse(WidgetDeepLink.isValidAssetId("A".repeat(33)))
    }
}

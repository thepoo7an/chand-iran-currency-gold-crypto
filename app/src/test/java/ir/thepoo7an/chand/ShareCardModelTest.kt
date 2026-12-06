package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.share.ShareCardBuilder
import ir.thepoo7an.chand.share.ShareCardPalette
import ir.thepoo7an.chand.ui.strings.DerivedFxStrings
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import ir.thepoo7an.chand.ui.theme.PriceTrendDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Content model of the shareable price card: rows, honesty labels and Jalali/Tehran formatting. */
class ShareCardModelTest {

    // Sunday 2026-12-06 14:15 in Tehran (UTC+03:30) = 15 Azar 1405.
    private val now = Instant.parse("2026-12-06T10:45:00Z").toEpochMilli()
    private val minute = 60_000L
    private val repo = "thepoo7an/chand-iran-currency-gold-crypto"

    private fun asset(
        id: String,
        nameFa: String,
        nameEn: String,
        price: Double,
        fetchedAt: Long,
        freshness: DataFreshness = DataFreshness.LIVE,
        source: String = "Calculated Median (Wallex+Bitpin+Nobitex)",
        category: AssetCategory = AssetCategory.FIAT,
        changeToman: Double = 1_250.0,
        changePct: Double = 1.21,
        servedFromCacheAt: Long = 0L
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = nameFa,
        nameEn = nameEn,
        category = category,
        badgeText = id,
        accentHex = 0xFF2563EB,
        priceToman = price,
        change24hToman = changeToman,
        change24hPercent = changePct,
        sourceLabel = source,
        updatedAtMillis = fetchedAt,
        fetchedAtMillis = fetchedAt,
        freshness = freshness,
        servedFromCacheAtMillis = servedFromCacheAt
    )

    private val usd = asset("USD", "دلار آمریکا", "US Dollar", 104_250.0, now - 2 * minute)
    private val eur = asset(
        "EUR", "یورو", "Euro", 121_300.0, now - 5 * minute,
        source = "USD × Global FX"
    )
    private val gold = asset(
        "GOLD_18K", "طلای ۱۸ عیار", "18K Gold", 9_850_000.0, now - 3 * 60 * minute,
        freshness = DataFreshness.CACHED, category = AssetCategory.GOLD
    )
    private val yesterday = asset(
        "AED", "درهم امارات", "UAE Dirham", 28_400.0, now - 26 * 60 * minute,
        freshness = DataFreshness.CACHED
    )
    private val unavailable = asset(
        "GBP", "پوند", "Pound", 140_000.0, now - minute, freshness = DataFreshness.UNAVAILABLE
    )
    private val noTimestamp = asset("CHF", "فرانک", "Franc", 130_000.0, 0L)

    private fun buildFa(vararg assets: MarketAsset, maxRows: Int = ShareCardBuilder.MAX_ROWS, showRepo: Boolean = true) =
        ShareCardBuilder.build(
            assets = assets.toList(),
            language = AppLanguage.FA,
            usePersianDigits = true,
            nowMillis = now,
            palette = ShareCardPalette.forTheme(ThemeMode.AMOLED),
            githubRepository = repo,
            showRepositoryHint = showRepo,
            maxRows = maxRows
        )

    @Test
    fun `header carries the Jalali date and Tehran time`() {
        val card = buildFa(usd)
        assertTrue(card.isRtl)
        assertEquals("نرخ‌نما", card.appName)
        assertEquals("یکشنبه ۱۵ آذر ۱۴۰۵", card.dateText)
        assertEquals("ساعت ۱۴:۱۵ به وقت تهران", card.timeText)
        assertEquals(ShareCardPalette.AMOLED, card.palette)
    }

    @Test
    fun `English card keeps the Jalali date with the Gregorian one`() {
        val card = ShareCardBuilder.build(
            assets = listOf(usd, gold),
            language = AppLanguage.EN,
            usePersianDigits = false,
            nowMillis = now,
            palette = ShareCardPalette.LIGHT,
            githubRepository = repo,
            showRepositoryHint = true
        )
        assertFalse(card.isRtl)
        assertEquals("Sunday, 15 Azar 1405 (Dec 6, 2026)", card.dateText)
        assertEquals("14:15 Tehran time", card.timeText)
        assertEquals("104,250", card.rows[0].priceText)
        assertEquals(EnStrings.tomanUnit, card.rows[0].unitText)
        assertEquals("Price at 14:13", card.rows[0].ageText)
        assertTrue(card.rows[1].labels.contains(EnStrings.cachedBadge))
        assertEquals("Price at 11:15 (3h ago)", card.rows[1].ageText)
    }

    @Test
    fun `fresh row shows price in Toman, change, source and receive time`() {
        val row = buildFa(usd).rows.single()
        assertEquals("USD", row.assetId)
        assertEquals("دلار آمریکا", row.name)
        assertEquals("۱۰۴,۲۵۰", row.priceText)
        assertEquals(FaStrings.tomanUnit, row.unitText)
        assertNotNull(row.changeText)
        assertTrue(row.changeText!!.startsWith("↑"))
        assertEquals(PriceTrendDirection.UP, row.changeDirection)
        assertEquals("میانه", row.sourceText)
        assertEquals("قیمت ساعت ۱۴:۱۳", row.ageText)
        assertTrue(row.labels.isEmpty())
        assertFalse(row.isStale)
    }

    @Test
    fun `derived currency rows carry the derived label instead of a source`() {
        val row = buildFa(eur).rows.single()
        assertTrue(row.isDerived)
        assertTrue(row.labels.contains(DerivedFxStrings.FA.label))
        assertEquals("محاسبه‌شده از دلار و نرخ جهانی", DerivedFxStrings.FA.label)
        assertEquals("", row.sourceText)
        assertFalse(row.isStale)
    }

    @Test
    fun `stale and cached prices are never shared without their age`() {
        val card = buildFa(usd, gold)
        val row = card.rows[1]
        assertTrue(row.isStale)
        assertTrue(row.labels.contains(FaStrings.cachedBadge))
        assertEquals("قیمت ساعت ۱۱:۱۵ (۳ ساعت پیش)", row.ageText)
        assertEquals(ShareCardStrings.FA.staleNotice, card.staleNotice)
    }

    @Test
    fun `a price from another day names its Jalali day`() {
        val row = buildFa(yesterday).rows.single()
        assertEquals("قیمت ساعت ۱۴ آذر، ۱۲:۱۵ (۱ روز پیش)", row.ageText)
        assertTrue(row.isStale)
    }

    @Test
    fun `served from cache counts as cached even when recent`() {
        val cachedPaint = usd.copy(servedFromCacheAtMillis = now - minute)
        val row = buildFa(cachedPaint).rows.single()
        assertTrue(row.isStale)
        assertTrue(row.labels.contains(FaStrings.cachedBadge))
    }

    @Test
    fun `unavailable and undated assets are left out`() {
        val card = buildFa(usd, unavailable, noTimestamp)
        assertEquals(listOf("USD"), card.rows.map { it.assetId })
        assertNull(card.staleNotice)
        assertFalse(ShareCardBuilder.isShareable(unavailable))
        assertFalse(ShareCardBuilder.isShareable(noTimestamp))
    }

    @Test
    fun `every shared row has an age label`() {
        val card = buildFa(usd, eur, gold, yesterday)
        assertEquals(4, card.rows.size)
        card.rows.forEach { row ->
            assertTrue(row.ageText, row.ageText.startsWith(ShareCardStrings.FA.priceAtPrefix))
        }
    }

    @Test
    fun `rows beyond the limit become a more-count`() {
        val card = buildFa(usd, eur, gold, yesterday, maxRows = 2)
        assertEquals(2, card.rows.size)
        assertEquals("+۲ ${ShareCardStrings.FA.moreRowsSuffix}", card.moreRowsText)
        assertNull(buildFa(usd).moreRowsText)
    }

    @Test
    fun `footer names the repository on github builds and not on store builds`() {
        assertEquals("${ShareCardStrings.FA.footerRepoPrefix} $repo", buildFa(usd).footerHint)
        assertEquals(ShareCardStrings.FA.footerStoreHint, buildFa(usd, showRepo = false).footerHint)
        assertFalse(buildFa(usd, showRepo = false).footerHint.contains("github", ignoreCase = true))
    }

    @Test
    fun `feed selection prefers pinned assets in feed order`() {
        val all = listOf(usd, eur, gold, unavailable)
        val pinned = ShareCardBuilder.selectFeedAssets(all, setOf("GOLD_18K", "USD", "GBP"), visibleAssets = listOf(eur))
        assertEquals(listOf("USD", "GOLD_18K"), pinned.map { it.id })
        val fallback = ShareCardBuilder.selectFeedAssets(all, emptySet(), visibleAssets = listOf(eur, unavailable))
        assertEquals(listOf("EUR"), fallback.map { it.id })
    }

    @Test
    fun `palette follows the app theme`() {
        assertEquals(ShareCardPalette.LIGHT, ShareCardPalette.forTheme(ThemeMode.LIGHT))
        assertEquals(ShareCardPalette.DARK, ShareCardPalette.forTheme(ThemeMode.DARK))
        assertEquals(ShareCardPalette.AMOLED, ShareCardPalette.forTheme(ThemeMode.AMOLED))
    }

    @Test
    fun `share card date helpers use Tehran's wall clock`() {
        // 23:50 UTC on Dec 5 is already Dec 6 (03:20) in Tehran.
        val lateUtc = Instant.parse("2026-12-05T23:50:00Z").toEpochMilli()
        assertEquals("15 Azar", NumberFormatters.formatShareCardDayMonth(lateUtc, AppLanguage.EN, false))
        assertTrue(NumberFormatters.isSameTehranDay(lateUtc, now))
    }
}

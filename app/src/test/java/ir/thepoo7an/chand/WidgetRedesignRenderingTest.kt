package ir.thepoo7an.chand

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.widget.ChandCompact2x1Widget
import ir.thepoo7an.chand.widget.ChandCompactCryptoWidget
import ir.thepoo7an.chand.widget.ChandSingleAssetWidget
import ir.thepoo7an.chand.widget.ChandWideListWidget
import ir.thepoo7an.chand.widget.WidgetDeepLink
import ir.thepoo7an.chand.widget.WidgetLayoutSpec
import ir.thepoo7an.chand.widget.WidgetRefreshState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders the redesigned widgets through Glance's RemoteViews pipeline and checks what they say. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class WidgetRedesignRenderingTest {

    private object TestGlanceId : GlanceId

    private companion object {
        val PERSIAN_LABELS = setOf("دلار", "تتر", "طلای ۱۸", "سکه امامی", "بیت‌کوین", "اتریوم")
        val PERSIAN_PRICES = setOf("۱۰۴٬۸۵۰", "۱۰۵٬۱۲۰", "۹٫۶۲ میلیون", "۹۸٫۴ میلیون", "۹٫۸۵ میلیارد", "۳۷۸٫۶ میلیون")
    }

    @After
    fun tearDown() {
        WidgetRefreshState.markFinished()
    }

    private fun asset(
        id: String,
        price: Double,
        changePct: Double,
        fetchedAt: Long,
        category: AssetCategory = AssetCategory.FIAT
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = category,
        badgeText = "•",
        accentHex = 0xFF10B981,
        priceToman = price,
        change24hPercent = changePct,
        change24hToman = price * changePct / 100.0,
        freshness = DataFreshness.LIVE,
        updatedAtMillis = fetchedAt,
        fetchedAtMillis = fetchedAt,
        sparkline = listOf(price * 0.98, price * 0.99, price, price * 1.01, price)
    )

    private fun snapshot(ageMillis: Long): CachedMarketSnapshot {
        val fetchedAt = System.currentTimeMillis() - ageMillis
        return CachedMarketSnapshot(
            assets = listOf(
                asset("USD", 104_850.0, 0.8, fetchedAt),
                asset("USDT", 105_120.0, 0.6, fetchedAt, AssetCategory.CRYPTO),
                asset("GOLD_18K", 9_620_000.0, -0.3, fetchedAt, AssetCategory.GOLD),
                asset("COIN_EMAMI", 98_400_000.0, 1.1, fetchedAt, AssetCategory.GOLD),
                asset("BTC", 9_850_000_000.0, -1.4, fetchedAt, AssetCategory.CRYPTO),
                asset("ETH", 378_600_000.0, 2.2, fetchedAt, AssetCategory.CRYPTO)
            ),
            updatedAtMillis = fetchedAt,
            sourceSummary = "Test",
            freshness = DataFreshness.LIVE
        )
    }

    private fun collect(view: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += view
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
        return out
    }

    private fun texts(view: View): List<String> =
        collect(view).filterIsInstance<TextView>().mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }

    @Suppress("UNCHECKED_CAST")
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun render(widget: GlanceAppWidget, size: DpSize): View = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val runGlance = Class.forName("androidx.glance.appwidget.AppWidgetUtilsKt").getDeclaredMethod(
            "runGlance",
            GlanceAppWidget::class.java,
            Context::class.java,
            GlanceId::class.java
        )
        val flow = runGlance.invoke(null, widget, context, TestGlanceId) as Flow<(@Composable () -> Unit)?>
        val content = flow.first()
        assertNotNull(content)
        val rv = GlanceRemoteViews().compose(context = context, size = size, content = content!!).remoteViews
        rv.apply(context, FrameLayout(context))
    }

    private fun seed(ageMillis: Long, language: AppLanguage = AppLanguage.FA) = runBlocking {
        val repo = PreferencesRepository(ApplicationProvider.getApplicationContext())
        repo.setLanguage(language)
        repo.setUsePersianDigits(language == AppLanguage.FA)
        repo.setWidgetHeroAssetId("USD")
        repo.setWidgetTranslucent(true)
        repo.saveCachedSnapshot(snapshot(ageMillis))
    }

    @Test
    fun `watchlist renders every responsive bucket in Persian with live freshness`() {
        seed(ageMillis = 2 * 60_000L)
        WidgetLayoutSpec.RESPONSIVE_SIZES.forEach { size ->
            val all = texts(render(ChandWideListWidget(), size))
            // Which rows show depends on the pinned watchlist, which other tests may have changed.
            assertTrue("$size: expected a Persian label, got $all", all.any { it in PERSIAN_LABELS })
            assertTrue("$size: expected a Persian-digit price, got $all", all.any { it in PERSIAN_PRICES })
            assertTrue("$size: expected a relative age, got $all", all.any { it.contains("پیش") || it.contains("همین حالا") })
            assertFalse("$size: fresh data must not be marked stale, got $all", all.any { it.contains("قدیمی") })
            assertFalse("$size: no clock in the redesign, got $all", all.any { it.contains(":") })
        }
        val large = texts(render(ChandWideListWidget(), WidgetLayoutSpec.XL_TALL))
        assertTrue(
            "large layout shows changes with their arrows, got $large",
            large.any { it.startsWith("▲") || it.startsWith("▼") }
        )
        assertTrue("large layout shows the Toman unit, got $large", large.contains("تومان"))
    }

    @Test
    fun `stale data is marked as stale and loses its change chips`() {
        seed(ageMillis = 3 * 60 * 60_000L)
        listOf(WidgetLayoutSpec.MEDIUM, WidgetLayoutSpec.XL_TALL).forEach { size ->
            val all = texts(render(ChandWideListWidget(), size))
            assertTrue("$size: expected the stale marker, got $all", all.any { it.contains("قدیمی") })
            assertTrue("$size: expected the age, got $all", all.any { it.contains("۳ ساعت پیش") })
            assertFalse("$size: a stale price must not carry a change, got $all", all.any { it.startsWith("▲") || it.startsWith("▼") })
        }
    }

    @Test
    fun `ticker crypto and hero widgets render in English too`() {
        seed(ageMillis = 60_000L, language = AppLanguage.EN)
        val ticker = texts(render(ChandCompact2x1Widget(), DpSize(180.dp, 64.dp)))
        assertTrue("ticker shows two tiles, got $ticker", ticker.contains("104,850") && ticker.contains("105,120"))
        val tickerWide = texts(render(ChandCompact2x1Widget(), DpSize(320.dp, 64.dp)))
        assertTrue("wide ticker shows gold too, got $tickerWide", tickerWide.contains("9.62M"))
        val tickerTall = texts(render(ChandCompact2x1Widget(), DpSize(220.dp, 110.dp)))
        assertTrue("tall ticker switches to the list, got $tickerTall", tickerTall.contains("Dollar"))

        val crypto = texts(render(ChandCompactCryptoWidget(), WidgetLayoutSpec.MEDIUM))
        assertTrue("crypto leads with bitcoin, got $crypto", crypto.contains("Bitcoin"))
        assertTrue("falling bitcoin has a down arrow, got $crypto", crypto.any { it.startsWith("▼") })

        val hero = texts(render(ChandSingleAssetWidget(), DpSize(180.dp, 180.dp)))
        assertTrue("hero shows the dollar price, got $hero", hero.contains("104,850"))
        assertTrue("tall hero shows the Toman unit, got $hero", hero.contains("Toman"))
        assertTrue("hero shows its freshness, got $hero", hero.any { it.contains("ago") || it.contains("just now") })
    }

    @Test
    fun `refresh shows a spinner only while it runs`() {
        seed(ageMillis = 60_000L)
        assertTrue(collect(render(ChandWideListWidget(), WidgetLayoutSpec.WIDE)).none { it is ProgressBar })
        WidgetRefreshState.markStarted()
        assertTrue(collect(render(ChandWideListWidget(), WidgetLayoutSpec.WIDE)).any { it is ProgressBar })
        WidgetRefreshState.markFinished()
        assertTrue(collect(render(ChandWideListWidget(), WidgetLayoutSpec.WIDE)).none { it is ProgressBar })
    }

    @Test
    fun `widget deep link carries a validated asset id to MainActivity`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = WidgetDeepLink.intentFor(context, "GOLD_18K")
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals("GOLD_18K", WidgetDeepLink.assetIdFrom(intent))
        assertTrue(intent.filterEquals(intent) && !intent.filterEquals(WidgetDeepLink.intentFor(context, "USD")))

        assertNull(WidgetDeepLink.assetIdFrom(Intent(Intent.ACTION_MAIN)))
        val forged = Intent(WidgetDeepLink.ACTION_OPEN_ASSET).putExtra(WidgetDeepLink.EXTRA_ASSET_ID, "../../x")
        assertNull(WidgetDeepLink.assetIdFrom(forged))

        WidgetDeepLink.offer(intent)
        assertEquals("GOLD_18K", WidgetDeepLink.pendingAssetId.value)
        WidgetDeepLink.consume("GOLD_18K")
        assertNull(WidgetDeepLink.pendingAssetId.value)
    }
}

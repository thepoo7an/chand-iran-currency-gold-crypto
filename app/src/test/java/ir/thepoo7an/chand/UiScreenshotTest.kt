package ir.thepoo7an.chand

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.ui.screens.MarketFeedScreen
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.ChandTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reference screenshots of the real Compose screens, drawn by Robolectric's native graphics and stored by
 * Roborazzi under `app/src/test/screenshots`.
 *
 * Why this exists: every other UI test in this repository asserts semantics (a node exists, a bound is
 * smaller than 48dp). None of them can see a screen that renders, lays out and still looks wrong - a lost
 * background, a colour that no longer contrasts, a row that silently collapsed, or a Material3 default that
 * moved after a Compose bump. A pixel reference catches exactly that class of regression, and it costs no
 * device: the captures run inside the existing unit-test job.
 *
 * The suite renders [MarketFeedScreen] with fixed state instead of the whole app, so a screenshot change
 * always means "the feed looks different", never "some background job was slow today".
 *
 * `assertCaptured` runs on top of Roborazzi on purpose. While the reference images do not exist yet (the
 * bootstrap), Roborazzi only records, so the test would pass no matter what it drew; these assertions give
 * the bootstrap a real verdict - the capture must be a readable PNG of a sensible size that is not one flat
 * colour. Once references are committed, Roborazzi's own comparison is the stricter gate.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiScreenshotTest {

    @get:Rule
    // A bare ComponentActivity: these tests capture a screen with explicit state, they do not need the real
    // application, whose startup work (ledger writer, live config, widgets) would leak into the pixels.
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
        Locale.setDefault(Locale.US)
    }

    @Test
    fun `markets screen in Persian`() {
        render(AppLanguage.FA)
        capture("markets-fa.png")
    }

    @Test
    fun `markets screen in English`() {
        render(AppLanguage.EN)
        capture("markets-en.png")
    }

    private fun capture(name: String) {
        composeRule.onRoot().captureRoboImage(name)
        assertCaptured(name)
    }

    private fun assertCaptured(name: String) {
        // In verify mode the reference is already committed and Roborazzi decides; in record mode this call
        // just wrote the file, and a blank or truncated capture is exactly what must not pass silently.
        val file = File("src/test/screenshots").resolve(name)
        if (!file.isFile) return
        val image = ImageIO.read(file)
        if (image == null) {
            fail("$name was written but does not decode as an image")
            return
        }
        assertTrue(
            "$name is only ${image.width}x${image.height}; a phone-width screen cannot be that small",
            image.width >= 400 && image.height >= 400
        )
        val colours = HashSet<Int>()
        var x = 0
        while (x < image.width) {
            var y = 0
            while (y < image.height) {
                colours.add(image.getRGB(x, y))
                y += 7
            }
            x += 7
        }
        assertTrue(
            "$name looks blank: only ${colours.size} distinct colours on a ${image.width}x${image.height} grid",
            colours.size > 16
        )
    }

    private fun render(language: AppLanguage, themeMode: ThemeMode = ThemeMode.AMOLED) {
        Locale.setDefault(if (language == AppLanguage.FA) Locale.forLanguageTag("fa-IR") else Locale.US)
        val assets = sampleAssets()
        val state = MarketUiState.Ready(
            assets = assets,
            lastUpdatedMillis = NOW,
            sourceSummary = "Free Market (USDT 24/7) • Wallex • Bitpin • Nobitex",
            freshness = DataFreshness.LIVE
        )
        val prefs = AppPreferences(language = language, themeMode = themeMode)
        val strings = stringsFor(language)
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(themeMode = themeMode, language = language) {
                    MarketFeedScreen(
                        uiState = state,
                        filteredAssets = assets,
                        prefs = prefs,
                        strings = strings,
                        selectedCategory = AssetCategory.ALL,
                        searchQuery = "",
                        onSelectCategory = {},
                        onSearchQueryChange = {},
                        onTogglePin = {},
                        onToggleGridView = {},
                        onAssetClick = {},
                        onRefreshClick = {},
                        referenceNowMillis = NOW
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** Four categories, rising and falling changes and real sparklines: the shapes the feed has to draw. */
    private fun sampleAssets(): List<MarketAsset> = listOf(
        asset(
            id = "USD",
            nameFa = "دلار آمریکا",
            nameEn = "US Dollar",
            category = AssetCategory.FIAT,
            badge = "🇺🇸",
            accent = 0xFF10B981,
            price = 292_890.0,
            changePct = 1.24,
            changeToman = 3_590.0,
            spark = listOf(288_000.0, 289_400.0, 288_900.0, 291_200.0, 290_800.0, 292_100.0, 292_890.0)
        ),
        asset(
            id = "GOLD18",
            nameFa = "طلای ۱۸ عیار",
            nameEn = "18K Gold",
            category = AssetCategory.GOLD,
            badge = "🥇",
            accent = 0xFFF59E0B,
            price = 25_640_000.0,
            changePct = -0.63,
            changeToman = -163_000.0,
            spark = listOf(25_900_000.0, 25_820_000.0, 25_770_000.0, 25_700_000.0, 25_690_000.0, 25_650_000.0, 25_640_000.0)
        ),
        asset(
            id = "BTC",
            nameFa = "بیت‌کوین",
            nameEn = "Bitcoin",
            category = AssetCategory.CRYPTO,
            badge = "₿",
            accent = 0xFFF97316,
            price = 9_412_000_000.0,
            changePct = 3.91,
            changeToman = 354_000_000.0,
            spark = listOf(9_050_000_000.0, 9_120_000_000.0, 9_260_000_000.0, 9_240_000_000.0, 9_330_000_000.0, 9_380_000_000.0, 9_412_000_000.0)
        ),
        asset(
            id = "BRENT",
            nameFa = "نفت برنت",
            nameEn = "Brent Crude",
            category = AssetCategory.OIL,
            badge = "🛢",
            accent = 0xFF64748B,
            price = 4_918_000.0,
            changePct = 0.0,
            changeToman = 0.0,
            spark = listOf(4_900_000.0, 4_906_000.0, 4_912_000.0, 4_916_000.0, 4_918_000.0, 4_917_000.0, 4_918_000.0)
        )
    )

    private fun asset(
        id: String,
        nameFa: String,
        nameEn: String,
        category: AssetCategory,
        badge: String,
        accent: Long,
        price: Double,
        changePct: Double,
        changeToman: Double,
        spark: List<Double>
    ): MarketAsset = MarketAsset(
        id = id,
        symbol = id,
        nameFa = nameFa,
        nameEn = nameEn,
        category = category,
        badgeText = badge,
        accentHex = accent,
        priceToman = price,
        change24hPercent = changePct,
        change24hToman = changeToman,
        high24hToman = price * 1.02,
        low24hToman = price * 0.97,
        sparkline = spark,
        sourceLabel = "Bitpin",
        updatedAtMillis = NOW - 5_000L,
        freshness = DataFreshness.LIVE,
        sourceTimestampMillis = NOW - 8_000L,
        fetchedAtMillis = NOW - 5_000L
    )

    private companion object {
        const val NOW = 1_764_000_000_000L
    }
}

package ir.thepoo7an.chand

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.components.converter.GoldPurchaseCalculatorSheet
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
 * Pixel reference screenshots for [SettingsSheet] and [GoldPurchaseCalculatorSheet].
 * Kept separate from [UiScreenshotTest] so the existing `markets-fa.png` / `markets-en.png`
 * CI goldens remain untouched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsAndCalculatorScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
        Locale.setDefault(Locale.US)
    }

    @Test
    fun `settings sheet in Persian`() {
        Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        val prefs = AppPreferences(language = AppLanguage.FA)
        val strings = stringsFor(AppLanguage.FA)
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.FA) {
                    SettingsSheet(
                        prefs = prefs,
                        strings = strings,
                        updateState = AppUpdateState.Idle,
                        onSetThemeMode = {},
                        onSetLanguage = {},
                        onSetPersianDigits = {},
                        onSetIsGridView = {},
                        onSetRefreshInterval = {},
                        onSetWidgetTranslucent = {},
                        onSetWidgetOpacityPercent = {},
                        onSetWidgetHeroAsset = {},
                        onSetGithubRepoSlug = {},
                        onCheckForUpdates = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        captureDialog("settings-fa.png")
    }

    @Test
    fun `gold calculator sheet in Persian`() {
        Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        val assets = listOf(
            MarketAsset(
                id = "GOLD_18K",
                symbol = "GOLD18",
                nameFa = "طلای ۱۸ عیار",
                nameEn = "18K Gold",
                category = AssetCategory.GOLD,
                badgeText = "🥇",
                accentHex = 0xFFF59E0B,
                priceToman = 6_450_000.0,
                freshness = DataFreshness.LIVE
            ),
            MarketAsset(
                id = "GOLD_24K",
                symbol = "GOLD24",
                nameFa = "طلای ۲۴ عیار",
                nameEn = "24K Gold",
                category = AssetCategory.GOLD,
                badgeText = "🥇",
                accentHex = 0xFFD4A017,
                priceToman = 8_600_000.0,
                freshness = DataFreshness.LIVE
            )
        )
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.FA) {
                    GoldPurchaseCalculatorSheet(
                        assets = assets,
                        isFa = true,
                        usePersianDigits = true,
                        visible = true,
                        onDismiss = {},
                        initialWageText = "350000",
                        initialProfitText = "7",
                        initialTaxText = "9",
                        initialIs24K = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("۵").performClick()
        composeRule.waitForIdle()
        captureDialog("gold-calculator-fa.png")
    }

    private fun captureDialog(name: String) {
        composeRule.onNode(isDialog()).captureRoboImage(name)
        assertCaptured(name)
    }

    private fun assertCaptured(name: String) {
        val file = File("src/test/screenshots").resolve(name)
        if (!file.isFile) return
        val image = ImageIO.read(file)
        if (image == null) {
            fail("$name was written but does not decode as an image")
            return
        }
        assertTrue(
            "$name is only ${image.width}x${image.height}; a bottom sheet cannot be that small",
            image.width >= 300 && image.height >= 300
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
}

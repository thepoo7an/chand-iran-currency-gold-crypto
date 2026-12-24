package ir.thepoo7an.chand

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.PriceDisplayUnit
import ir.thepoo7an.chand.model.RemoteLiveNotice
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.ui.screens.MarketFeedScreen
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.ChandTheme
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The screen's *contract*, as opposed to its geometry (which `MarketsChromeTest` measures).
 *
 * `MarketFeedScreen` is the largest composable in the project and the next thing worth splitting, but
 * it had no test that would fail if an extraction quietly dropped a row, wired a callback to the wrong
 * asset, or lost the empty/error states. Each test here pins one thing the screen promises the rest of
 * the app, so a refactor can be judged by whether this class still passes.
 *
 * The screen is rendered with explicit state - no view model, no network, no real activity - so a
 * failure points at the screen rather than at its surroundings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class, qualifiers = "w411dp-h891dp")
class MarketFeedInteractionsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val NOW = 1_796_553_900_000L // 2026-12-06 14:15 Tehran
    }

    private var clickedAsset: MarketAsset? = null
    private var pickedCategory: AssetCategory? = null
    private var typedQuery: String? = null
    private var layoutToggleValue: Boolean? = null
    private var dismissedId: String? = null
    private var refreshCount = 0

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
        Locale.setDefault(Locale.US)
    }

    private fun asset(id: String, category: AssetCategory = AssetCategory.FIAT) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = "دارایی $id",
        nameEn = "Asset $id",
        category = category,
        badgeText = id,
        accentHex = 0xFF2563EB,
        priceToman = 100_000.0,
        change24hPercent = 1.0,
        change24hToman = 1_000.0,
        sourceLabel = "Wallex",
        updatedAtMillis = NOW - 60_000,
        fetchedAtMillis = NOW - 60_000,
        freshness = DataFreshness.LIVE
    )

    /** A crude-oil row: USD per barrel, so the card renders the oil branch (USD unit, LIVE/CACHED chip). */
    private fun oilAsset(freshness: DataFreshness, fetchedAtMillis: Long) = MarketAsset(
        id = "BRENT",
        symbol = "BRENT",
        nameFa = "نفت خام برنت",
        nameEn = "Brent Crude",
        category = AssetCategory.OIL,
        badgeText = "BRENT",
        accentHex = 0xFF1F2937,
        priceToman = 93.55 * 294_050.0,
        priceUsd = 93.55,
        change24hPercent = 0.8,
        change24hToman = 900_000.0,
        sourceLabel = "Wallex",
        updatedAtMillis = fetchedAtMillis,
        fetchedAtMillis = fetchedAtMillis,
        freshness = freshness,
        primaryUnit = PriceDisplayUnit.USD_PER_BARREL,
        isChange24hAvailable = true,
        change24hUsd = 0.55
    )

    private fun render(
        assets: List<MarketAsset>,
        state: MarketUiState = MarketUiState.Ready(
            assets = assets,
            lastUpdatedMillis = NOW,
            sourceSummary = "Wallex • Bitpin • Nobitex",
            freshness = DataFreshness.LIVE
        ),
        isGridView: Boolean = true,
        searchQuery: String = "",
        selectedCategory: AssetCategory = AssetCategory.ALL,
        liveNotice: RemoteLiveNotice? = null,
        dismissedNoticeId: String = ""
    ) {
        val language = AppLanguage.FA
        Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        val strings = stringsFor(language)
        val prefs = AppPreferences(language = language, isGridView = isGridView)
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = language) {
                    MarketFeedScreen(
                        uiState = state,
                        filteredAssets = assets,
                        prefs = prefs,
                        strings = strings,
                        selectedCategory = selectedCategory,
                        searchQuery = searchQuery,
                        liveNotice = liveNotice,
                        dismissedNoticeId = dismissedNoticeId,
                        onDismissLiveNotice = { id -> dismissedId = id },
                        onSelectCategory = { category -> pickedCategory = category },
                        onSearchQueryChange = { query -> typedQuery = query },
                        onTogglePin = {},
                        onToggleGridView = { isGrid -> layoutToggleValue = isGrid },
                        onAssetClick = { asset -> clickedAsset = asset },
                        onRefreshClick = { refreshCount++ },
                        referenceNowMillis = NOW
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `the grid renders one card per filtered asset`() {
        // Two, not three: a lazy grid only composes what is on screen, so a third card would make this
        // test depend on the card height rather than on the render path.
        render(listOf(asset("USD"), asset("GOLD_18", AssetCategory.GOLD)))

        composeRule.onNodeWithTag("asset_row_USD").assertExists()
        composeRule.onNodeWithTag("asset_row_GOLD_18").assertExists()
    }

    @Test
    fun `the list keeps the same rows and the same tags`() {
        render(
            listOf(asset("USD"), asset("GOLD_18", AssetCategory.GOLD), asset("BTC", AssetCategory.CRYPTO)),
            isGridView = false
        )

        composeRule.onNodeWithTag("asset_row_USD").assertExists()
        composeRule.onNodeWithTag("asset_row_GOLD_18").assertExists()
        composeRule.onNodeWithTag("asset_row_BTC").assertExists()
    }

    @Test
    fun `an asset that is not in the filter is not rendered`() {
        render(listOf(asset("USD")))

        composeRule.onNodeWithTag("asset_row_USD").assertExists()
        composeRule.onNodeWithTag("asset_row_EUR").assertDoesNotExist()
    }

    @Test
    fun `tapping a card reports that exact asset`() {
        val usd = asset("USD")
        val euro = asset("EUR")
        render(listOf(usd, euro))

        composeRule.onNodeWithTag("asset_row_EUR").performClick()

        assertEquals("EUR", clickedAsset?.id)
        assertEquals(euro.priceToman, clickedAsset?.priceToman ?: -1.0, 0.001)
    }

    @Test
    fun `tapping a category chip reports the category it stands for`() {
        render(listOf(asset("USD")))

        composeRule.onNodeWithTag("category_GOLD").performClick()

        assertEquals(AssetCategory.GOLD, pickedCategory)
    }

    @Test
    fun `the search toggle reveals the field and typing reports the query`() {
        render(listOf(asset("USD")))

        composeRule.onNodeWithTag("market_search_input").assertDoesNotExist()

        composeRule.onNodeWithTag("toggle_search_button").performClick()
        composeRule.onNodeWithTag("market_search_input").performClick()
        composeRule.onNodeWithTag("market_search_input").performTextInput("دلار")

        assertEquals("دلار", typedQuery)
    }

    @Test
    fun `closing the search clears the query`() {
        render(listOf(asset("USD")), searchQuery = "دلار")

        composeRule.onNodeWithTag("toggle_search_button").performClick()
        composeRule.onNodeWithTag("toggle_search_button").performClick()

        assertEquals("", typedQuery)
    }

    @Test
    fun `the layout toggle asks for the opposite of the current preference`() {
        render(listOf(asset("USD")), isGridView = true)

        composeRule.onNodeWithTag("toggle_layout_button").performClick()

        assertFalse("a grid screen must ask for the list", layoutToggleValue ?: true)
    }

    @Test
    fun `an empty filter shows the search empty state and no rows`() {
        render(emptyList())

        composeRule.onNodeWithText(stringsFor(AppLanguage.FA).emptySearchTitle).assertIsDisplayed()
        composeRule.onNodeWithTag("asset_row_USD").assertDoesNotExist()
    }

    @Test
    fun `an error state offers a retry that refreshes`() {
        render(
            emptyList(),
            state = MarketUiState.Error("network down")
        )

        composeRule.onNodeWithTag("error_retry_button").assertIsDisplayed()
        composeRule.onNodeWithTag("error_retry_button").performClick()

        assertEquals(1, refreshCount)
    }

    @Test
    fun `a live notice is shown once and can be dismissed by its id`() {
        val notice = RemoteLiveNotice(
            id = "notice-42",
            titleFa = "اطلاعیه",
            titleEn = "Notice",
            bodyFa = "متن اطلاعیه",
            bodyEn = "notice body",
            dismissible = true
        )
        render(listOf(asset("USD")), liveNotice = notice)

        composeRule.onNodeWithTag("live_notice_banner").assertExists()
        composeRule.onNodeWithTag("dismiss_live_notice_button").performClick()

        assertEquals("notice-42", dismissedId)
    }

    @Test
    fun `an already dismissed notice is not shown again`() {
        val notice = RemoteLiveNotice(id = "notice-42", titleFa = "اطلاعیه", titleEn = "Notice", dismissible = true)
        render(listOf(asset("USD")), liveNotice = notice, dismissedNoticeId = "notice-42")

        assertNull(dismissedId)
        composeRule.onNodeWithTag("live_notice_banner").assertDoesNotExist()
    }


    @Test
    fun `a cached oil card says CACHED and never claims to be live`() {
        render(listOf(oilAsset(DataFreshness.CACHED, fetchedAtMillis = NOW - 60_000)))

        val strings = stringsFor(AppLanguage.FA)
        composeRule.onNodeWithText(strings.cachedBadge).assertExists()
        assertTrue(
            "a stored oil quote must not print the live chip",
            composeRule.onAllNodesWithText(strings.liveBadge).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `a cached oil row in list mode says CACHED too`() {
        render(
            listOf(oilAsset(DataFreshness.CACHED, fetchedAtMillis = NOW - 60_000)),
            isGridView = false
        )

        val strings = stringsFor(AppLanguage.FA)
        composeRule.onNodeWithTag("asset_row_BRENT").assertExists()
        composeRule.onNodeWithText(strings.cachedBadge).assertExists()
        assertTrue(
            "the list row had the same LIVE fallback as the grid card",
            composeRule.onAllNodesWithText(strings.liveBadge).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `a live oil card keeps its live chip`() {
        render(listOf(oilAsset(DataFreshness.LIVE, fetchedAtMillis = NOW - 30_000)))

        composeRule.onNodeWithText(stringsFor(AppLanguage.FA).liveBadge).assertExists()
    }

    @Test
    fun `no click happens on its own`() {
        render(listOf(asset("USD")))

        assertNull(clickedAsset)
        assertNull(pickedCategory)
        assertEquals(0, refreshCount)
        assertTrue(typedQuery == null)
    }
}

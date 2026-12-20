package ir.thepoo7an.chand

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PortfolioValuation
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.PriceDisplayUnit
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.ui.ChandApp
import ir.thepoo7an.chand.ui.components.AssetDetailSheet
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.screens.AlertsScreen
import ir.thepoo7an.chand.ui.screens.MarketFeedScreen
import ir.thepoo7an.chand.ui.screens.PortfolioScreen
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.theme.ChandTheme
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = HermeticTestApplication::class)
class UiAccessibilityAndLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmpDir = TemporaryFolder()

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
        Locale.setDefault(Locale.US)
    }

    private fun asset(
        id: String,
        category: AssetCategory = AssetCategory.FIAT,
        priceToman: Double = 100_000.0,
        freshness: DataFreshness = DataFreshness.LIVE,
        primaryUnit: PriceDisplayUnit = PriceDisplayUnit.TOMAN,
        priceUsd: Double? = null
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = category,
        badgeText = id,
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        priceUsd = priceUsd,
        change24hPercent = 1.5,
        change24hToman = 1_500.0,
        sourceLabel = "Wallex",
        updatedAtMillis = 1_764_244_800_000L,
        fetchedAtMillis = 1_764_244_800_000L,
        freshness = freshness,
        primaryUnit = primaryUnit
    )

    @Test
    fun `smart alert rule picker and threshold entry succeed at fontScale 1_3`() {
        var savedRule: AlertRuleType? = null
        var savedSpreadPct: Double? = null
        val assets = listOf(
            asset("USD", priceToman = 115_000.0),
            asset("USDT", category = AssetCategory.CRYPTO, priceToman = 112_000.0, priceUsd = 1.0)
        )

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    ChandTheme(language = AppLanguage.EN) {
                        AlertsScreen(
                            alerts = emptyList(),
                            availableAssets = assets,
                            prefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false),
                            strings = EnStrings,
                            notificationsEnabledOverride = true,
                            onSaveSmartAlert = { _, _, ruleType, _, _, _, spreadPct, _, _ ->
                                savedRule = ruleType
                                savedSpreadPct = spreadPct
                            }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("add_alert_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("alert_editor_sheet").assertIsDisplayed()

        composeRule.onNodeWithTag("alert_rule_CHANGE_PERCENT_24H").performClick()
        composeRule.onNodeWithTag("alert_rule_USDT_USD_SPREAD").performClick()
        composeRule.onNodeWithTag("alert_percent_input").performScrollTo().performTextInput("2.5")
        composeRule.onNodeWithTag("alert_save_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(AlertRuleType.USDT_USD_SPREAD, savedRule)
        assertEquals(2.5, savedSpreadPct ?: -1.0, 0.001)
    }

    @Test
    fun `PortfolioScreen adds holding and shows live valuation and category allocation`() {
        val assets = listOf(
            asset("USD", priceToman = 100_000.0),
            asset("GOLD_18K", category = AssetCategory.GOLD, priceToman = 5_000_000.0)
        )

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.EN) {
                    var holdings by remember { mutableStateOf(emptyList<PortfolioHolding>()) }
                    val summary = remember(holdings) { PortfolioValuation.evaluate(holdings, assets) }
                    PortfolioScreen(
                        summary = summary,
                        availableAssets = assets,
                        prefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false),
                        strings = EnStrings,
                        onSaveHolding = { _, assetId, qty, note, avgBuy ->
                            holdings = holdings + PortfolioHolding(
                                id = "h_${holdings.size + 1}",
                                assetId = assetId,
                                quantity = qty,
                                note = note,
                                averageBuyPriceToman = avgBuy
                            )
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("portfolio_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_add_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("portfolio_quantity_input").performTextInput("10")
        composeRule.onNodeWithTag("portfolio_save_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("portfolio_total_toman").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_allocation_card").assertIsDisplayed()
    }

    @Test
    fun `AssetDetailSheet shows Day-1 24h hint for Gold without 24h series and Add-to-Portfolio button`() {
        var portfolioClicked = false
        val gold = asset("GOLD_18K", category = AssetCategory.GOLD, priceToman = 5_500_000.0)

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.EN) {
                    AssetDetailSheet(
                        asset = gold,
                        isPinned = false,
                        historyPoints = emptyList(),
                        historySourceLabel = "",
                        isHistoryLoading = false,
                        selectedRange = TimeRange.H24,
                        prefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false),
                        strings = EnStrings,
                        onSelectRange = {},
                        onRetryHistory = {},
                        onTogglePin = {},
                        onConvertClick = {},
                        onAddToPortfolioClick = { portfolioClicked = true },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_day_one_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_portfolio_button")
            .assertIsDisplayed()
            .performClick()
        assertTrue(portfolioClicked)
    }

    @Test
    fun `MarketFeedScreen hides unpriced OIL category chip when enabled and Settings exposes toggle`() {
        var hideUnpricedState = false
        val assets = listOf(
            asset("USD", priceToman = 100_000.0),
            asset("BRENT", category = AssetCategory.OIL, priceToman = 0.0, freshness = DataFreshness.UNAVAILABLE)
        )

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.EN) {
                    MarketFeedScreen(
                        uiState = MarketUiState.Ready(
                            assets = assets,
                            lastUpdatedMillis = 1_764_244_800_000L
                        ),
                        filteredAssets = listOf(assets.first()),
                        prefs = AppPreferences(
                            language = AppLanguage.EN,
                            usePersianDigits = false,
                            hideUnpricedCategories = true
                        ),
                        strings = EnStrings,
                        selectedCategory = AssetCategory.ALL,
                        searchQuery = "",
                        onSelectCategory = {},
                        onSearchQueryChange = {},
                        onTogglePin = {},
                        onToggleGridView = {},
                        onAssetClick = {},
                        onRefreshClick = {},
                        onPortfolioClick = {},
                        referenceNowMillis = 1_764_244_800_000L
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("header_portfolio_button").assertIsDisplayed()
        composeRule.onNodeWithTag("category_FIAT").assertIsDisplayed()
        composeRule.onNodeWithTag("category_OIL").assertDoesNotExist()
    }

    @Test
    fun `SettingsSheet toggles hide_unpriced_categories_switch`() {
        var toggledValue: Boolean? = null
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.EN) {
                    SettingsSheet(
                        prefs = AppPreferences(language = AppLanguage.EN, hideUnpricedCategories = false),
                        strings = EnStrings,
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
                        onSetHideUnpricedCategories = { toggledValue = it },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("hide_unpriced_categories_switch")
            .performScrollTo()
            .performClick()
        assertEquals(true, toggledValue)
    }

    @Test
    @Config(qualifiers = "w1024dp-h800dp")
    fun `wide tablet layout renders NavigationRail and side-by-side split pane`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dsFile = tmpDir.newFile("tablet_prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create { dsFile }
        val prefsRepo = PreferencesRepository(context, dataStore)
        val fakeRemote = object : MarketDataSource {
            override suspend fun fetchLiveMarket(
                lastKnownUsdToman: Double?,
                cachedAssetsById: Map<String, MarketAsset>
            ) = RemoteFetchResult(
                assets = emptyList(),
                fetchedAtMillis = 0L,
                sourceSummary = "",
                freshness = DataFreshness.UNAVAILABLE,
                rateBasis = TomanRateBasis.OFFLINE_REFERENCE
            )

            override suspend fun fetchAssetHistory(
                asset: MarketAsset,
                range: TimeRange
            ) = AssetHistoryResult(emptyList(), "", false)
        }
        val repo = MarketRepository(context, prefsRepo, remote = fakeRemote)
        val vm = MarketViewModel(app, prefsRepo, repo, autoStart = false)

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                Box(modifier = Modifier.size(width = 1024.dp, height = 800.dp)) {
                    ChandApp(viewModel = vm)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rail_portfolio").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_split_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_detail_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_detail_placeholder").assertIsDisplayed()
    }
}

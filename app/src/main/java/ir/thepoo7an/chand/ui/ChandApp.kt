package ir.thepoo7an.chand.ui

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import ir.thepoo7an.chand.AppLegalLinks
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.diagnostics.CrashReportStore
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateInstaller
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.share.ShareCardBuilder
import ir.thepoo7an.chand.share.rememberPriceCardShareAction
import ir.thepoo7an.chand.ui.components.AssetDetailSheet
import ir.thepoo7an.chand.ui.components.FloatingChandDock
import ir.thepoo7an.chand.ui.components.MarketSourceBreakdownSheet
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.strings.CrashReportStrings
import ir.thepoo7an.chand.ui.components.TabletDetailPanePlaceholder
import ir.thepoo7an.chand.ui.components.UpdateCatalogDialog
import ir.thepoo7an.chand.ui.components.WatchlistSheet
import ir.thepoo7an.chand.ui.components.detail.AssetDetailContent
import ir.thepoo7an.chand.ui.navigation.ChandRoute
import ir.thepoo7an.chand.ui.screens.AlertsScreen
import ir.thepoo7an.chand.ui.screens.ConverterScreen
import ir.thepoo7an.chand.ui.screens.MarketFeedScreen
import ir.thepoo7an.chand.ui.screens.PortfolioScreen
import ir.thepoo7an.chand.ui.strings.MarketBehaviorStrings
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.strings.PrivacyStrings
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import kotlinx.coroutines.launch
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.ChandTheme
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import ir.thepoo7an.chand.widget.WidgetConfigureActivity
import ir.thepoo7an.chand.widget.WidgetDeepLink
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File

@Composable
fun ChandApp(
    viewModel: MarketViewModel = viewModel()
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val providerHealth by viewModel.providerHealth.collectAsStateWithLifecycle()
    val filteredAssets by viewModel.filteredAssets.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedDetailAsset by viewModel.selectedAssetForDetail.collectAsStateWithLifecycle()
    val selectedSourceBreakdownAsset by viewModel.selectedAssetForSourceBreakdown.collectAsStateWithLifecycle()
    val selectedTimeRange by viewModel.selectedTimeRange.collectAsStateWithLifecycle()
    val historyPoints by viewModel.historyPoints.collectAsStateWithLifecycle()
    val spreadSummary by viewModel.spreadSummary.collectAsStateWithLifecycle()
    val historySourceLabel by viewModel.historySourceLabel.collectAsStateWithLifecycle()
    val historyMeta by viewModel.historyMeta.collectAsStateWithLifecycle()
    val isHistoryLoading by viewModel.isHistoryLoading.collectAsStateWithLifecycle()
    val isHistoryDeferred by viewModel.isHistoryDeferred.collectAsStateWithLifecycle()
    val dataSaverActive by viewModel.dataSaverActive.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateBannerDismissed by viewModel.updateBannerDismissed.collectAsStateWithLifecycle()
    val updateDownloadState by viewModel.updateDownloadState.collectAsStateWithLifecycle()
    val liveConfig by viewModel.liveConfig.collectAsStateWithLifecycle()
    val liveConfigSyncState by viewModel.liveConfigSyncState.collectAsStateWithLifecycle()

    val converterAssetIds by viewModel.converterAssetIds.collectAsStateWithLifecycle()
    val converterInput by viewModel.converterInput.collectAsStateWithLifecycle()
    val priceAlerts by viewModel.priceAlerts.collectAsStateWithLifecycle()
    val portfolioSummary by viewModel.portfolioSummary.collectAsStateWithLifecycle()
    val portfolioHistory by viewModel.portfolioHistory.collectAsStateWithLifecycle()
    val comparisonAssetId by viewModel.comparisonAssetId.collectAsStateWithLifecycle()
    val comparisonHistoryPoints by viewModel.comparisonHistoryPoints.collectAsStateWithLifecycle()
    val isComparisonLoading by viewModel.isComparisonLoading.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showWatchlistSheet by remember { mutableStateOf(false) }
    var pendingAlertAssetId by remember { mutableStateOf<String?>(null) }
    var pendingAlertRuleType by remember { mutableStateOf(AlertRuleType.PRICE_BOUNDS) }
    var pendingPortfolioAssetId by remember { mutableStateOf<String?>(null) }
    var isExpandedTabletLayout by remember { mutableStateOf(false) }

    fun triggerApkInstall(apkFile: File, info: AppUpdateInfo) {
        val result = AppUpdateInstaller.launchInstallOrRequestPermission(context, apkFile, info)
        viewModel.handleInstallLaunchResult(result, info)
        if (result == InstallLaunchResult.NEEDS_UNKNOWN_SOURCES_PERMISSION) {
            viewModel.markAwaitingInstallPermission()
            runCatching {
                context.startActivity(AppUpdateInstaller.createUnknownSourcesSettingsIntent(context))
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.installApkRequests.collect { apkPath ->
            val info = (viewModel.updateState.value as? AppUpdateState.UpdateAvailable)?.info
                ?: return@collect
            triggerApkInstall(File(apkPath), info)
        }
    }

    val pendingWidgetAssetId by WidgetDeepLink.pendingAssetId.collectAsStateWithLifecycle()
    val widgetAssetReady = (uiState as? MarketUiState.Ready)?.assets?.any { it.id == pendingWidgetAssetId } == true
    LaunchedEffect(pendingWidgetAssetId, widgetAssetReady) {
        val assetId = pendingWidgetAssetId ?: return@LaunchedEffect
        if (viewModel.openAssetDetailById(assetId)) WidgetDeepLink.consume(assetId)
    }

    var referenceNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            val now = System.currentTimeMillis()
            referenceNowMillis = now
            val nextTickMs = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
            delay(nextTickMs)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        referenceNowMillis = System.currentTimeMillis()
        viewModel.startAutoRefresh()
        viewModel.onAppResumed()
        viewModel.handleResumeForPendingInstall()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.stopAutoRefresh()
    }

    val isFa = prefs.language == AppLanguage.FA
    val strings = stringsFor(prefs.language)
    val portfolioStrings = PortfolioStrings.forLanguage(isFa)
    val behaviorStrings = MarketBehaviorStrings.forLanguage(isFa)
    val sharePriceCard = rememberPriceCardShareAction(prefs)

    ChandTheme(
        themeMode = prefs.themeMode,
        language = prefs.language
    ) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination

        val isConverterSelected = currentDestination?.hasRoute<ChandRoute.Converter>() == true
        val isAlertsSelected = currentDestination?.hasRoute<ChandRoute.Alerts>() == true
        val isPortfolioSelected = currentDestination?.hasRoute<ChandRoute.Portfolio>() == true
        val isMarketSelected = currentDestination?.hasRoute<ChandRoute.Market>() != false &&
            !isAlertsSelected && !isConverterSelected && !isPortfolioSelected
        val isRefreshing = (uiState as? MarketUiState.Ready)?.isRefreshing == true
        val activeAlertCount = priceAlerts.count { it.isEnabled }

        fun navigateTo(route: ChandRoute) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            val isExpandedTablet = maxWidth >= 960.dp
            isExpandedTabletLayout = isExpandedTablet
            val density = LocalDensity.current
            var dockHeightPx by remember { mutableIntStateOf(0) }
            val dockHeightDp = with(density) { dockHeightPx.toDp() }
            val converterDockClearance = if (useRail) 0.dp else maxOf(88.dp, dockHeightDp + 8.dp)

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                NavigationRailItem(
                                    selected = isMarketSelected,
                                    onClick = { navigateTo(ChandRoute.Market) },
                                    icon = {
                                        Icon(
                                            imageVector = if (isMarketSelected) Icons.AutoMirrored.Filled.ShowChart
                                            else Icons.AutoMirrored.Outlined.ShowChart,
                                            contentDescription = strings.marketTab
                                        )
                                    },
                                    label = { Text(text = strings.marketTab) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("rail_markets")
                                )
                                NavigationRailItem(
                                    selected = isConverterSelected,
                                    onClick = { navigateTo(ChandRoute.Converter) },
                                    icon = {
                                        Icon(
                                            imageVector = if (isConverterSelected) Icons.Filled.Calculate
                                            else Icons.Outlined.Calculate,
                                            contentDescription = strings.converterTab
                                        )
                                    },
                                    label = { Text(text = strings.converterTab) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("rail_converter")
                                )
                                NavigationRailItem(
                                    selected = isPortfolioSelected,
                                    onClick = {
                                        pendingPortfolioAssetId = null
                                        navigateTo(ChandRoute.Portfolio)
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (isPortfolioSelected) Icons.Filled.AccountBalanceWallet
                                            else Icons.Outlined.AccountBalanceWallet,
                                            contentDescription = portfolioStrings.title
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = portfolioStrings.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("rail_portfolio")
                                )
                                NavigationRailItem(
                                    selected = isAlertsSelected,
                                    onClick = {
                                        pendingAlertAssetId = null
                                        navigateTo(ChandRoute.Alerts)
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (isAlertsSelected) Icons.Filled.NotificationsActive
                                            else Icons.Outlined.NotificationsActive,
                                            contentDescription = strings.alertsTitle
                                        )
                                    },
                                    label = { Text(text = strings.alertsTitle) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("rail_alerts")
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = { showWatchlistSheet = true },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rail_watchlist_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = strings.watchlistTitle
                                    )
                                }
                                IconButton(
                                    onClick = { showSettingsSheet = true },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rail_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = strings.settingsTitle
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = ChandRoute.Market,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                composable<ChandRoute.Market> {
                                    val feedContent: @Composable (Modifier) -> Unit = { mod ->
                                        MarketFeedScreen(
                                            uiState = uiState,
                                            filteredAssets = filteredAssets,
                                            providerHealth = providerHealth,
                                            prefs = prefs,
                                            strings = strings,
                                            selectedCategory = selectedCategory,
                                            searchQuery = searchQuery,
                                            liveNotice = liveConfig.liveNotice,
                                            dismissedNoticeId = prefs.dismissedLiveNoticeId,
                                            onDismissLiveNotice = viewModel::dismissLiveNotice,
                                            onSelectCategory = viewModel::selectCategory,
                                            onSearchQueryChange = viewModel::updateSearchQuery,
                                            onTogglePin = viewModel::togglePin,
                                            onToggleGridView = viewModel::setIsGridView,
                                            onAssetClick = viewModel::openAssetDetail,
                                            onAssetPriceClick = viewModel::openSourceBreakdown,
                                            onRefreshClick = { viewModel.refreshNow(silent = false) },
                                            activeAlertCount = activeAlertCount,
                                            onAlertsClick = {
                                                pendingAlertAssetId = null
                                                navigateTo(ChandRoute.Alerts)
                                            },
                                            onPortfolioClick = {
                                                pendingPortfolioAssetId = null
                                                navigateTo(ChandRoute.Portfolio)
                                            },
                                            onOpenSettings = { showSettingsSheet = true },
                                            referenceNowMillis = referenceNowMillis,
                                            dataSaverActive = dataSaverActive,
                                            onShareClick = {
                                                val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
                                                sharePriceCard(
                                                    ShareCardBuilder.selectFeedAssets(
                                                        allAssets = allAssets,
                                                        pinnedIds = prefs.pinnedIds,
                                                        visibleAssets = filteredAssets
                                                    )
                                                )
                                            },
                                            shareContentDescription = ShareCardStrings.forLanguage(isFa).shareAction,
                                            modifier = mod
                                        )
                                    }

                                    if (isExpandedTablet) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("tablet_split_pane")
                                        ) {
                                            feedContent(
                                                Modifier
                                                    .weight(0.56f)
                                                    .fillMaxHeight()
                                            )
                                            VerticalDivider(color = LocalMarketColors.current.hairline)
                                            Surface(
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier
                                                    .weight(0.44f)
                                                    .fillMaxHeight()
                                                    .testTag("tablet_detail_pane")
                                            ) {
                                                val paneAsset = selectedDetailAsset
                                                if (paneAsset != null) {
                                                    val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
                                                    val comparisonCandidates = remember(allAssets, paneAsset.id) {
                                                        allAssets.filter {
                                                            it.id != paneAsset.id &&
                                                                !it.isUsdPerBarrel &&
                                                                it.id in COMPARISON_CANDIDATE_IDS
                                                        }
                                                    }
                                                    AssetDetailContent(
                                                        asset = paneAsset,
                                                        isPinned = paneAsset.id in prefs.pinnedIds,
                                                        historyPoints = historyPoints,
                                                        historySourceLabel = historySourceLabel,
                                                        historyDailyPoints = historyMeta.dailyPoints,
                                                        historyRangeHigh = historyMeta.rangeHigh,
                                                        historyRangeLow = historyMeta.rangeLow,
                                                        isHistoryLoading = isHistoryLoading,
                                                        selectedRange = selectedTimeRange,
                                                        prefs = prefs,
                                                        strings = strings,
                                                        features = liveConfig.features,
                                                        onSelectRange = viewModel::selectTimeRange,
                                                        onRetryHistory = viewModel::retryHistory,
                                                        onTogglePin = { viewModel.togglePin(paneAsset.id) },
                                                        onConvertClick = {
                                                            viewModel.prepareConverterForAsset(paneAsset.id)
                                                            viewModel.closeAssetDetail()
                                                            navigateTo(ChandRoute.Converter)
                                                        },
                                                        onSourceBreakdownClick = { viewModel.openSourceBreakdown(paneAsset) },
                                                        onSetAlertClick = {
                                                            pendingAlertAssetId = paneAsset.id
                                                            viewModel.closeAssetDetail()
                                                            navigateTo(ChandRoute.Alerts)
                                                        },
                                                        onAddToPortfolioClick = {
                                                            pendingPortfolioAssetId = paneAsset.id
                                                            viewModel.closeAssetDetail()
                                                            navigateTo(ChandRoute.Portfolio)
                                                        },
                                                        spread = spreadSummary,
                                                        isHistoryDeferred = isHistoryDeferred,
                                                        onLoadDeferredHistory = viewModel::loadDeferredHistory,
                                                        onShareClick = { sharePriceCard(listOf(paneAsset)) },
                                                        onCloseClick = viewModel::closeAssetDetail,
                                                        comparisonAssets = comparisonCandidates,
                                                        comparisonAssetId = comparisonAssetId,
                                                        comparisonHistoryPoints = comparisonHistoryPoints,
                                                        isComparisonLoading = isComparisonLoading,
                                                        onSelectComparison = viewModel::selectComparisonAsset,
                                                        modifier = Modifier.padding(top = 16.dp)
                                                    )
                                                } else {
                                                    TabletDetailPanePlaceholder(strings = behaviorStrings)
                                                }
                                            }
                                        }
                                    } else {
                                        feedContent(Modifier.fillMaxSize())
                                    }
                                }

                                composable<ChandRoute.Converter> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(bottom = converterDockClearance),
                                        contentAlignment = Alignment.TopCenter
                                    ) {
                                        ConverterScreen(
                                            uiState = uiState,
                                            fromAssetId = converterAssetIds.fromId,
                                            toAssetId = converterAssetIds.toId,
                                            inputAmountText = converterInput,
                                            prefs = prefs,
                                            strings = strings,
                                            showEquivalents = liveConfig.features.enableConverterEquivalents,
                                            onSetFromAsset = viewModel::setFromAsset,
                                            onSetToAsset = viewModel::setToAsset,
                                            onSwapAssets = viewModel::swapConverterAssets,
                                            onPresetClick = viewModel::setConverterPreset,
                                            onKeypadPress = viewModel::onKeypadPress,
                                            onOpenSettings = { showSettingsSheet = true },
                                            onSaveGoldCalcDefaults = viewModel::setGoldCalcDefaults
                                        )
                                    }
                                }

                                composable<ChandRoute.Alerts> {
                                    val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
                                    AlertsScreen(
                                        alerts = priceAlerts,
                                        availableAssets = allAssets,
                                        prefs = prefs,
                                        strings = strings,
                                        initialAssetIdForCreation = pendingAlertAssetId,
                                        initialRuleTypeForCreation = pendingAlertRuleType,
                                        onConsumeInitialAssetId = {
                                            pendingAlertAssetId = null
                                            pendingAlertRuleType = AlertRuleType.PRICE_BOUNDS
                                        },
                                        onBackClick = {
                                            if (!navController.popBackStack()) {
                                                navigateTo(ChandRoute.Market)
                                            }
                                        },
                                        onOpenSettings = { showSettingsSheet = true },
                                        onSaveAlert = viewModel::upsertPriceAlert,
                                        onSaveSmartAlert = viewModel::upsertPriceAlert,
                                        onToggleAlertEnabled = viewModel::togglePriceAlertEnabled,
                                        onRearmAlert = viewModel::rearmPriceAlert,
                                        onDeleteAlert = viewModel::deletePriceAlert,
                                        onSendTestAlert = viewModel::sendTestPriceAlert,
                                        onUpdateQuietHours = viewModel::setAlertQuietHours,
                                        onSnoozeAlertsFor = viewModel::snoozeAlertsFor
                                    )
                                }

                                composable<ChandRoute.Portfolio> {
                                    val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
                                    PortfolioScreen(
                                        summary = portfolioSummary,
                                        availableAssets = allAssets,
                                        prefs = prefs,
                                        strings = strings,
                                        initialAssetIdForCreation = pendingPortfolioAssetId,
                                        onConsumeInitialAssetId = { pendingPortfolioAssetId = null },
                                        onBackClick = {
                                            if (!navController.popBackStack()) {
                                                navigateTo(ChandRoute.Market)
                                            }
                                        },
                                        onOpenSettings = { showSettingsSheet = true },
                                        onSaveHolding = viewModel::upsertPortfolioHolding,
                                        onDeleteHolding = viewModel::deletePortfolioHolding,
                                        onExportBackupJson = viewModel::exportBackupJson,
                                        onExportPortfolioCsv = viewModel::exportPortfolioCsv,
                                        onImportBackupJson = viewModel::importBackupJson,
                                        historyPoints = portfolioHistory.points,
                                        historyIncludedAssetCount = portfolioHistory.includedAssetCount,
                                        historyTotalNonCashAssetCount = portfolioHistory.totalNonCashAssetCount,
                                        onSetPlAlertForAsset = { assetId ->
                                            pendingAlertAssetId = assetId
                                            pendingAlertRuleType = AlertRuleType.PROFIT_LOSS_PERCENT
                                            navigateTo(ChandRoute.Alerts)
                                        },
                                        isRefreshing = isRefreshing,
                                        onRefreshClick = { viewModel.refreshNow(silent = false) },
                                        onToggleHideBalances = {
                                            viewModel.setPortfolioHideBalances(!prefs.portfolioHideBalances)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!useRail && !isAlertsSelected && !isPortfolioSelected) {
                        FloatingChandDock(
                            isMarketSelected = isMarketSelected,
                            isConverterSelected = isConverterSelected,
                            isRefreshing = isRefreshing,
                            strings = strings,
                            onMarketsClick = { navigateTo(ChandRoute.Market) },
                            onConverterClick = { navigateTo(ChandRoute.Converter) },
                            onAddWatchlistClick = { showWatchlistSheet = true },
                            onRefreshClick = { viewModel.refreshNow(silent = false) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .onSizeChanged { dockHeightPx = it.height }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("floating_chand_dock")
                        )
                    }
                }
            }
        }

        if (!(isExpandedTabletLayout && isMarketSelected)) {
            selectedDetailAsset?.let { detailAsset ->
                val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
                val comparisonCandidates = remember(allAssets, detailAsset.id) {
                    allAssets.filter {
                        it.id != detailAsset.id &&
                            !it.isUsdPerBarrel &&
                            it.id in COMPARISON_CANDIDATE_IDS
                    }
                }
                AssetDetailSheet(
                    asset = detailAsset,
                    isPinned = detailAsset.id in prefs.pinnedIds,
                    historyPoints = historyPoints,
                    historySourceLabel = historySourceLabel,
                    historyDailyPoints = historyMeta.dailyPoints,
                    historyRangeHigh = historyMeta.rangeHigh,
                    historyRangeLow = historyMeta.rangeLow,
                    isHistoryLoading = isHistoryLoading,
                    selectedRange = selectedTimeRange,
                    prefs = prefs,
                    strings = strings,
                    features = liveConfig.features,
                    onSelectRange = viewModel::selectTimeRange,
                    onRetryHistory = viewModel::retryHistory,
                    onTogglePin = { viewModel.togglePin(detailAsset.id) },
                    onConvertClick = {
                        viewModel.prepareConverterForAsset(detailAsset.id)
                        viewModel.closeAssetDetail()
                        navigateTo(ChandRoute.Converter)
                    },
                    onSourceBreakdownClick = { viewModel.openSourceBreakdown(detailAsset) },
                    onSetAlertClick = {
                        pendingAlertAssetId = detailAsset.id
                        viewModel.closeAssetDetail()
                        navigateTo(ChandRoute.Alerts)
                    },
                    onAddToPortfolioClick = {
                        pendingPortfolioAssetId = detailAsset.id
                        viewModel.closeAssetDetail()
                        navigateTo(ChandRoute.Portfolio)
                    },
                    spread = spreadSummary,
                    isHistoryDeferred = isHistoryDeferred,
                    onLoadDeferredHistory = viewModel::loadDeferredHistory,
                    onShareClick = { sharePriceCard(listOf(detailAsset)) },
                    comparisonAssets = comparisonCandidates,
                    comparisonAssetId = comparisonAssetId,
                    comparisonHistoryPoints = comparisonHistoryPoints,
                    isComparisonLoading = isComparisonLoading,
                    onSelectComparison = viewModel::selectComparisonAsset,
                    onDismiss = viewModel::closeAssetDetail
                )
            }
        }

        selectedSourceBreakdownAsset?.let { breakdownAsset ->
            MarketSourceBreakdownSheet(
                asset = breakdownAsset,
                prefs = prefs,
                strings = strings,
                onDismiss = viewModel::closeSourceBreakdown,
                referenceNowMillis = referenceNowMillis,
                providerHealth = providerHealth
            )
        }

        if (showWatchlistSheet) {
            val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
            WatchlistSheet(
                assets = allAssets,
                prefs = prefs,
                strings = strings,
                onTogglePin = viewModel::togglePin,
                onAddUserFiat = viewModel::addUserFiat,
                onDismiss = { showWatchlistSheet = false }
            )
        }

        if (showSettingsSheet) {
            val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
            // Read once when the sheet opens, off the main thread: a crash report only changes when the
            // user deletes it here, and that path updates this state directly.
            var crashReportText by remember { mutableStateOf<String?>(null) }
            val settingsScope = rememberCoroutineScope()
            LaunchedEffect(Unit) {
                crashReportText = withContext(Dispatchers.IO) { CrashReportStore.read(context) }
            }
            val activeWidgetInstances = remember(showSettingsSheet) {
                WidgetSyncCoordinator.listActiveWidgetInstances(context)
            }
            SettingsSheet(
                prefs = prefs,
                strings = strings,
                updateState = updateState,
                updateDownloadState = updateDownloadState,
                availableAssets = allAssets,
                liveConfig = liveConfig,
                liveConfigSyncState = liveConfigSyncState,
                onSetThemeMode = viewModel::setThemeMode,
                onSetLanguage = viewModel::setLanguage,
                onSetPersianDigits = viewModel::setUsePersianDigits,
                onSetIsGridView = viewModel::setIsGridView,
                onSetRefreshInterval = viewModel::setRefreshInterval,
                onSetWidgetTranslucent = viewModel::setWidgetTranslucent,
                onSetWidgetOpacityPercent = viewModel::setWidgetOpacityPercent,
                onSetWidgetHeroAsset = viewModel::setWidgetHeroAssetId,
                onSetGithubRepoSlug = viewModel::setGithubRepoSlug,
                onCheckForUpdates = viewModel::checkForUpdates,
                onSetLiveConfigUrl = viewModel::setLiveConfigUrl,
                onSyncLiveConfig = { url, repo ->
                    viewModel.syncLiveConfigNow(customUrlOverride = url, repoOverride = repo)
                },
                onResetLiveConfig = viewModel::resetLiveConfig,
                onStartUpdateDownload = viewModel::startInAppUpdateDownload,
                onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                onInstallUpdateApk = ::triggerApkInstall,
                onOpenUpdateCatalog = {
                    showSettingsSheet = false
                    viewModel.openUpdateCatalog()
                },
                onSetShowSupportCard = viewModel::setShowSupportCard,
                onToggleComparisonAsset = viewModel::toggleComparisonAsset,
                onSetDataSaverMode = viewModel::setDataSaverMode,
                onSetHideUnpricedCategories = viewModel::setHideUnpricedCategories,
                activeWidgetInstances = activeWidgetInstances,
                onConfigureWidgetInstance = { appWidgetId, _ ->
                    // The activity resolves the provider from AppWidgetManager itself, so the receiver
                    // name is deliberately not passed as an extra: one source of truth, and no extra that
                    // a third-party caller could forge.
                    val intent = Intent(context, WidgetConfigureActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    runCatching { context.startActivity(intent) }
                },
                onOpenPrivacyPolicy = {
                    // Deliberately a browser intent and not an embedded WebView: the policy is a page
                    // served by the same repository the APK is built from, and a WebView would add a
                    // component that can render arbitrary remote content.
                    val url = AppLegalLinks.privacyPolicyUrl(prefs.githubRepoSlug, prefs.language)
                    val opened = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.isSuccess
                    if (!opened) {
                        Toast.makeText(
                            context,
                            PrivacyStrings.forLanguage(prefs.language == AppLanguage.FA).openFailed,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onOpenRepository = {
                    val url = AppLegalLinks.repositoryUrl(prefs.githubRepoSlug)
                    val opened = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.isSuccess
                    if (!opened) {
                        Toast.makeText(
                            context,
                            PrivacyStrings.forLanguage(prefs.language == AppLanguage.FA).repoOpenFailed,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                crashReportText = crashReportText,
                onCopyCrashReport = { text ->
                    // Copy, not share and not upload: the user decides where the text goes, and the app
                    // itself still has no server, no SDK and no permission to send anything.
                    runCatching {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Nerkhnama crash report", text))
                    }
                    Toast.makeText(
                        context,
                        CrashReportStrings.forLanguage(prefs.language == AppLanguage.FA).copied,
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onClearCrashReport = {
                    settingsScope.launch {
                        withContext(Dispatchers.IO) { CrashReportStore.delete(context) }
                        crashReportText = null
                    }
                },
                onDismiss = { showSettingsSheet = false }
            )
        }

        if (DistributionChannel.selfUpdateEnabled &&
            liveConfig.features.enableInAppApkUpdates &&
            updateState is AppUpdateState.UpdateAvailable &&
            !updateBannerDismissed &&
            !showSettingsSheet
        ) {
            val info = (updateState as AppUpdateState.UpdateAvailable).info
            UpdateCatalogDialog(
                info = info,
                downloadState = updateDownloadState,
                prefs = prefs,
                strings = strings,
                onStartDownload = viewModel::startInAppUpdateDownload,
                onCancelDownload = viewModel::cancelUpdateDownload,
                onInstallApk = ::triggerApkInstall,
                onDismiss = viewModel::dismissUpdateBanner
            )
        }
    }
}

private val COMPARISON_CANDIDATE_IDS = setOf(
    "USD",
    "USDT",
    "EUR",
    "GOLD_18K",
    "COIN_EMAMI",
    "BTC",
    "ETH"
)

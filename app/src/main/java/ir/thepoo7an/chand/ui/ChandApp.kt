package ir.thepoo7an.chand.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import ir.thepoo7an.chand.DistributionChannel
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.share.ShareCardBuilder
import ir.thepoo7an.chand.share.rememberPriceCardShareAction
import ir.thepoo7an.chand.ui.strings.ShareCardStrings
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateInstaller
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.network.InstallLaunchResult
import ir.thepoo7an.chand.ui.components.AssetDetailSheet
import ir.thepoo7an.chand.widget.WidgetDeepLink
import ir.thepoo7an.chand.ui.components.MarketSourceBreakdownSheet
import ir.thepoo7an.chand.ui.components.MotionPolicy
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.components.UpdateCatalogDialog
import ir.thepoo7an.chand.ui.components.WatchlistSheet
import ir.thepoo7an.chand.ui.navigation.ChandRoute
import ir.thepoo7an.chand.ui.screens.AlertsScreen
import ir.thepoo7an.chand.ui.screens.ConverterScreen
import ir.thepoo7an.chand.ui.screens.MarketFeedScreen
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.ChandTheme
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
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

    val context = LocalContext.current
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showWatchlistSheet by remember { mutableStateOf(false) }
    var pendingAlertAssetId by remember { mutableStateOf<String?>(null) }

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

    // A tap on a widget row lands here: open that asset's sheet as soon as the market state has it.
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

    val strings = stringsFor(prefs.language)
    val sharePriceCard = rememberPriceCardShareAction(prefs)

    ChandTheme(
        themeMode = prefs.themeMode,
        language = prefs.language
    ) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination

        val isMarketSelected = currentDestination?.hasRoute<ChandRoute.Market>() != false &&
            currentDestination?.hasRoute<ChandRoute.Alerts>() != true &&
            currentDestination?.hasRoute<ChandRoute.Converter>() != true
        val isConverterSelected = currentDestination?.hasRoute<ChandRoute.Converter>() == true
        val isAlertsSelected = currentDestination?.hasRoute<ChandRoute.Alerts>() == true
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
            val useRail = maxWidth >= 640.dp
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
                                        shareContentDescription = ShareCardStrings.forLanguage(
                                            prefs.language == AppLanguage.FA
                                        ).shareAction
                                    )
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
                                            onOpenSettings = { showSettingsSheet = true }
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
                                        onConsumeInitialAssetId = { pendingAlertAssetId = null },
                                        onBackClick = {
                                            if (!navController.popBackStack()) {
                                                navigateTo(ChandRoute.Market)
                                            }
                                        },
                                        onOpenSettings = { showSettingsSheet = true },
                                        onSaveAlert = viewModel::upsertPriceAlert,
                                        onToggleAlertEnabled = viewModel::togglePriceAlertEnabled,
                                        onRearmAlert = viewModel::rearmPriceAlert,
                                        onDeleteAlert = viewModel::deletePriceAlert,
                                        onSendTestAlert = viewModel::sendTestPriceAlert
                                    )
                                }
                            }
                        }
                    }

                    // Floating Glassy Pill Dock on Phones (Scaffold already applies safeDrawing padding)
                    if (!useRail && !isAlertsSelected) {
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

        selectedDetailAsset?.let { detailAsset ->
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
                spread = spreadSummary,
                isHistoryDeferred = isHistoryDeferred,
                onLoadDeferredHistory = viewModel::loadDeferredHistory,
                onShareClick = { sharePriceCard(listOf(detailAsset)) },
                onDismiss = viewModel::closeAssetDetail
            )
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
                onDismiss = { showWatchlistSheet = false }
            )
        }

        if (showSettingsSheet) {
            val allAssets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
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

@Composable
private fun FloatingChandDock(
    isMarketSelected: Boolean,
    isConverterSelected: Boolean,
    isRefreshing: Boolean,
    strings: ChandStrings,
    onMarketsClick: () -> Unit,
    onConverterClick: () -> Unit,
    onAddWatchlistClick: () -> Unit,
    onRefreshClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    // The spinner is only ever *visible* while a refresh is running, but an infinite transition keeps asking
    // the frame clock for a frame every 16 ms for as long as it is composed — i.e. for the whole session,
    // drawing into nothing. Creating it only while `isRefreshing` lets the render thread idle between
    // refreshes, and it is never created at all when the system has animations switched off.
    val dockContext = LocalContext.current
    val dockAnimationsEnabled = remember(dockContext) { MotionPolicy.systemAnimationsEnabled(dockContext) }
    val spinDeg by if (isRefreshing && dockAnimationsEnabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "dock_spin")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
            label = "dock_spin_deg"
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = if (marketColors.isAmoled) 0.dp else 10.dp,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // + Add/Manage Pinned Watchlist
            IconButton(
                onClick = onAddWatchlistClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("dock_watchlist_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = strings.watchlistTitle,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            // Center Segmented Markets / Converter
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DockSegmentPill(
                    label = strings.marketTab,
                    selected = isMarketSelected,
                    icon = if (isMarketSelected) Icons.AutoMirrored.Filled.ShowChart
                    else Icons.AutoMirrored.Outlined.ShowChart,
                    onClick = onMarketsClick,
                    modifier = Modifier.testTag("nav_markets")
                )

                DockSegmentPill(
                    label = strings.converterTab,
                    selected = isConverterSelected,
                    icon = if (isConverterSelected) Icons.Filled.Calculate
                    else Icons.Outlined.Calculate,
                    onClick = onConverterClick,
                    modifier = Modifier.testTag("nav_converter")
                )
            }

            // Live Refresh action
            IconButton(
                onClick = onRefreshClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("refresh_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = strings.retryLabel,
                            tint = if (isRefreshing) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(19.dp)
                                .then(if (isRefreshing) Modifier.rotate(spinDeg) else Modifier)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockSegmentPill(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (selected) MaterialTheme.colorScheme.onBackground
        else Color.Transparent,
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.background
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.background
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

package ir.thepoo7an.chand.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.RemoteLiveNotice
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.ui.components.MotionPolicy
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.ui.components.DataSaverIndicator
import ir.thepoo7an.chand.ui.components.MarketSourcesSheet
import ir.thepoo7an.chand.ui.components.MarketSourcesSummary
import ir.thepoo7an.chand.ui.components.ProviderOutageSummary
import ir.thepoo7an.chand.ui.components.market.ChandBentoCard
import ir.thepoo7an.chand.ui.components.market.EmptyMarketState
import ir.thepoo7an.chand.ui.components.market.MarketAssetListRow
import ir.thepoo7an.chand.ui.components.market.MarketFeedHeader
import ir.thepoo7an.chand.ui.components.market.MarketLiveNoticeBanner
import ir.thepoo7an.chand.ui.components.market.MarketOutageBanner
import ir.thepoo7an.chand.ui.components.market.SupportDevelopmentCard
import ir.thepoo7an.chand.ui.components.rememberSteppedPulse
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.theme.LightBg
import ir.thepoo7an.chand.ui.theme.LightBgBottom
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketFeedScreen(
    uiState: MarketUiState,
    filteredAssets: List<MarketAsset>,
    prefs: AppPreferences,
    strings: ChandStrings,
    selectedCategory: AssetCategory,
    providerHealth: List<ProviderHealthRecord> = emptyList(),
    searchQuery: String,
    liveNotice: RemoteLiveNotice? = null,
    dismissedNoticeId: String = "",
    onDismissLiveNotice: (String) -> Unit = {},
    onSelectCategory: (AssetCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onToggleGridView: (Boolean) -> Unit,
    onAssetClick: (MarketAsset) -> Unit,
    onAssetPriceClick: (MarketAsset) -> Unit = onAssetClick,
    onRefreshClick: () -> Unit,
    activeAlertCount: Int = 0,
    onAlertsClick: () -> Unit = {},
    onPortfolioClick: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    referenceNowMillis: Long = System.currentTimeMillis(),
    dataSaverActive: Boolean = false,
    onShareClick: (() -> Unit)? = null,
    shareContentDescription: String = "",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val readyState = uiState as? MarketUiState.Ready
    val allFeedAssets = readyState?.assets.orEmpty()
    val providerGroups = remember(allFeedAssets, isFa, strings) {
        MarketSourcesSummary.build(allFeedAssets, isFa = isFa, strings = strings)
    }
    val providerCount = providerGroups.size
    val isRefreshing = readyState?.isRefreshing == true
    var showSearchBar by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    val pulseAlpha = rememberSteppedPulse()

    val visibleCategories = remember(allFeedAssets, prefs.hideUnpricedCategories, selectedCategory) {
        if (!prefs.hideUnpricedCategories || allFeedAssets.isEmpty()) {
            AssetCategory.entries
        } else {
            val pricedCategories = allFeedAssets
                .filter { it.hasUsablePrimaryPrice && it.freshness != DataFreshness.UNAVAILABLE }
                .mapTo(mutableSetOf()) { it.category }
            AssetCategory.entries.filter { cat ->
                cat == AssetCategory.ALL ||
                    cat == AssetCategory.PINNED ||
                    cat == selectedCategory ||
                    cat in pricedCategories
            }
        }
    }

    val bgBrush = when (prefs.themeMode) {
        ThemeMode.LIGHT -> Brush.verticalGradient(listOf(LightBg, LightBgBottom))
        ThemeMode.DARK -> Brush.verticalGradient(listOf(Color(0xFF0E131B), Color(0xFF111824)))
        ThemeMode.AMOLED -> Brush.verticalGradient(listOf(Color.Black, Color.Black))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(bgBrush) },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp)
        ) {
            MarketFeedHeader(
                readyState = readyState,
                prefs = prefs,
                strings = strings,
                isFa = isFa,
                isRefreshing = isRefreshing,
                hasFeedAssets = allFeedAssets.isNotEmpty(),
                referenceNowMillis = referenceNowMillis,
                pulseAlpha = pulseAlpha,
                activeAlertCount = activeAlertCount,
                showSearchBar = showSearchBar,
                searchQuery = searchQuery,
                visibleCategories = visibleCategories,
                selectedCategory = selectedCategory,
                onToggleSearch = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar) onSearchQueryChange("")
                },
                onSearchQueryChange = onSearchQueryChange,
                onSelectCategory = onSelectCategory,
                onToggleGridView = onToggleGridView,
                onPortfolioClick = onPortfolioClick,
                onShareClick = onShareClick,
                shareContentDescription = shareContentDescription,
                onAlertsClick = onAlertsClick,
                onOpenSettings = onOpenSettings
            )

            val outageBanner = readyState?.errorBanner?.takeIf { it != "delayed" }
            MarketOutageBanner(outageBanner = outageBanner, strings = strings)

            MarketLiveNoticeBanner(
                liveNotice = liveNotice,
                dismissedNoticeId = dismissedNoticeId,
                isFa = isFa,
                strings = strings,
                onDismissLiveNotice = onDismissLiveNotice
            )

            val localizedSummary = ProviderLabels.shortSummary(
                summary = TomanRateBasis.localizeSummary(
                    summary = readyState?.sourceSummary.orEmpty(),
                    isFa = isFa
                ),
                isFa = isFa
            )
            val availableSummary = localizedSummary.isNotBlank()
            if (availableSummary || readyState?.lastUpdatedMillis != null) {
                val syncTime = NumberFormatters.formatTime(
                    readyState?.lastUpdatedMillis ?: 0L,
                    prefs.usePersianDigits
                ).ifEmpty { "—" }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = "${strings.lastSyncPrefix}: $syncTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                        maxLines = 1,
                        modifier = Modifier.testTag("last_sync_label")
                    )
                    if (availableSummary) {
                        Text(
                            text = " • ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            maxLines = 1,
                            modifier = Modifier.testTag("rate_basis_summary")
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            border = BorderStroke(0.75.dp, marketColors.hairline),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showSourcesSheet = true }
                                .testTag("sources_info_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "${strings.sourcesLabel}: ${
                                        NumberFormatters.applyDigits("$providerCount", prefs.usePersianDigits)
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.testTag("sources_count_label")
                                )
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = strings.sourcesInfoAction,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (dataSaverActive) {
                        DataSaverIndicator(
                            label = DataSaverStrings.forLanguage(isFa).indicator,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }

            when (uiState) {
                is MarketUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = strings.updating,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                is MarketUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = strings.networkUnavailableBanner,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onRefreshClick,
                                modifier = Modifier.testTag("error_retry_button")
                            ) {
                                Text(text = strings.retryLabel)
                            }
                        }
                    }
                }

                is MarketUiState.Ready -> {
                    val animationsEnabled = remember(context) { MotionPolicy.systemAnimationsEnabled(context) }
                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = onRefreshClick,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (filteredAssets.isEmpty()) {
                            EmptyMarketState(
                                isPinnedEmpty = selectedCategory == AssetCategory.PINNED && searchQuery.isBlank(),
                                strings = strings
                            )
                        } else if (prefs.isGridView) {
                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val columns = if (maxWidth >= 600.dp) 3 else 2
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(columns),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 6.dp,
                                        bottom = 104.dp
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(filteredAssets, key = { it.id }) { asset ->
                                        Box(
                                            modifier = if (animationsEnabled) Modifier.animateItem() else Modifier
                                        ) {
                                            ChandBentoCard(
                                                asset = asset,
                                                isPinned = asset.id in prefs.pinnedIds,
                                                isFa = isFa,
                                                usePersianDigits = prefs.usePersianDigits,
                                                comparisonAssetIds = prefs.comparisonAssetIds,
                                                referenceNowMillis = referenceNowMillis,
                                                strings = strings,
                                                onClick = { onAssetClick(asset) },
                                                onPriceClick = { onAssetPriceClick(asset) },
                                                onLongClick = { onTogglePin(asset.id) }
                                            )
                                        }
                                    }
                                    if (prefs.showSupportCard) {
                                        item(
                                            key = "support_dev_card",
                                            span = { GridItemSpan(maxLineSpan) }
                                        ) {
                                            SupportDevelopmentCard(
                                                repoSlug = prefs.githubRepoSlug,
                                                strings = strings,
                                                onOpenRepo = { url ->
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = 104.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filteredAssets, key = { it.id }) { asset ->
                                    Box(
                                        modifier = if (animationsEnabled) Modifier.animateItem() else Modifier
                                    ) {
                                        MarketAssetListRow(
                                            asset = asset,
                                            isPinned = asset.id in prefs.pinnedIds,
                                            isFa = isFa,
                                            usePersianDigits = prefs.usePersianDigits,
                                            comparisonAssetIds = prefs.comparisonAssetIds,
                                            referenceNowMillis = referenceNowMillis,
                                            strings = strings,
                                            onClick = { onAssetClick(asset) },
                                            onPriceClick = { onAssetPriceClick(asset) },
                                            onTogglePin = { onTogglePin(asset.id) }
                                        )
                                    }
                                }
                                if (prefs.showSupportCard) {
                                    item(key = "support_dev_card") {
                                        SupportDevelopmentCard(
                                            repoSlug = prefs.githubRepoSlug,
                                            strings = strings,
                                            onOpenRepo = { url ->
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showSourcesSheet) {
            val outages = remember(providerHealth, isFa) {
                ProviderOutageSummary.build(providerHealth, nowMillis = System.currentTimeMillis(), isFa = isFa)
            }
            MarketSourcesSheet(
                groups = providerGroups,
                outages = outages,
                prefs = prefs,
                strings = strings,
                onDismiss = { showSourcesSheet = false }
            )
        }
    }
}

internal fun headerTitleFontSize(isFa: Boolean, screenWidthDp: Int): TextUnit = when {
    screenWidthDp <= 340 -> if (isFa) 23.sp else 23.sp
    screenWidthDp <= 380 -> if (isFa) 26.sp else 26.sp
    else -> if (isFa) 29.sp else 30.sp
}

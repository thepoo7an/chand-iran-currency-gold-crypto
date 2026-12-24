package ir.thepoo7an.chand.ui.components.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.ui.screens.headerTitleFontSize
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.theme.InterFontFamily
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.VazirmatnFontFamily

@Composable
internal fun MarketFeedHeader(
    readyState: MarketUiState.Ready?,
    prefs: AppPreferences,
    strings: ChandStrings,
    isFa: Boolean,
    isRefreshing: Boolean,
    hasFeedAssets: Boolean,
    referenceNowMillis: Long,
    pulseAlpha: Float,
    activeAlertCount: Int,
    showSearchBar: Boolean,
    searchQuery: String,
    visibleCategories: List<AssetCategory>,
    selectedCategory: AssetCategory,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectCategory: (AssetCategory) -> Unit,
    onToggleGridView: (Boolean) -> Unit,
    onPortfolioClick: (() -> Unit)?,
    onShareClick: (() -> Unit)?,
    shareContentDescription: String,
    onAlertsClick: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = NumberFormatters.formatDailyHeaderDate(
                        millis = referenceNowMillis,
                        language = prefs.language,
                        usePersianDigits = prefs.usePersianDigits
                    ),
                    fontFamily = if (isFa) VazirmatnFontFamily else InterFontFamily,
                    fontSize = headerTitleFontSize(isFa = isFa, screenWidthDp = screenWidthDp),
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    letterSpacing = if (isFa) 0.sp else (-0.6).sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("header_title")
                )
                val isLivePulse = readyState?.freshness == DataFreshness.LIVE
                val isDelayedPulse = readyState?.freshness == DataFreshness.DELAYED
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(
                            when {
                                isLivePulse -> pulseAlpha
                                isDelayedPulse -> 0.85f
                                else -> 0.55f
                            }
                        )
                        .clip(CircleShape)
                        .background(
                            when {
                                isLivePulse -> marketColors.gain
                                isDelayedPulse -> marketColors.gold
                                else -> marketColors.loss
                            }
                        )
                )
            }

            val dailySubtitle = NumberFormatters.formatDailyHeaderSubtitle(
                millis = referenceNowMillis,
                language = prefs.language,
                usePersianDigits = prefs.usePersianDigits
            )
            Text(
                text = if (isRefreshing) "$dailySubtitle • ${strings.updating}" else dailySubtitle,
                style = MaterialTheme.typography.labelMedium,
                color = if (isRefreshing) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("header_date_text")
            )
        }

        if (onPortfolioClick != null) {
            IconButton(
                onClick = onPortfolioClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("header_portfolio_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccountBalanceWallet,
                    contentDescription = PortfolioStrings.forLanguage(isFa).title,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (onShareClick != null && hasFeedAssets) {
            IconButton(
                onClick = onShareClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("header_share_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = shareContentDescription,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        IconButton(
            onClick = onAlertsClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("header_alerts_button")
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = strings.alertsTitle,
                    tint = if (activeAlertCount > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface
                )
                if (activeAlertCount > 0) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }

        IconButton(
            onClick = onToggleSearch,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("toggle_search_button")
        ) {
            Icon(
                imageVector = if (showSearchBar) Icons.Outlined.Close else Icons.Outlined.Search,
                contentDescription = strings.searchPlaceholder,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        IconButton(
            onClick = { onToggleGridView(!prefs.isGridView) },
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("toggle_layout_button")
        ) {
            Icon(
                imageVector = if (prefs.isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                contentDescription = strings.layoutSection,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Box(
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .width(1.dp)
                .height(20.dp)
                .background(marketColors.hairline)
        )

        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("settings_button")
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, marketColors.hairline),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    AnimatedVisibility(visible = showSearchBar) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = {
                Text(
                    text = strings.searchPlaceholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.testTag("clear_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa).clearSearchAction,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = marketColors.hairline,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("market_search_input")
        )
    }

    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.testTag("category_row")
    ) {
        items(visibleCategories, key = { it.name }) { category ->
            val selected = category == selectedCategory
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) MaterialTheme.colorScheme.onBackground
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.onBackground else marketColors.hairline
                ),
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectCategory(category) }
                    .testTag("category_${category.name}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = strings.categoryLabel(category),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.background
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

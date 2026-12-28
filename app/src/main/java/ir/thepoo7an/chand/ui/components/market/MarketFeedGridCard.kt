package ir.thepoo7an.chand.ui.components.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.FreshnessAgeTier
import ir.thepoo7an.chand.network.FreshnessTimeFormatter
import ir.thepoo7an.chand.network.MarketComparisonHelper
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.components.AssetTrendPresentation
import ir.thepoo7an.chand.ui.components.MiniSparkline
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChandBentoCard(
    asset: MarketAsset,
    isPinned: Boolean,
    isFa: Boolean,
    usePersianDigits: Boolean,
    comparisonAssetIds: Set<String>,
    referenceNowMillis: Long,
    strings: ChandStrings,
    onClick: () -> Unit,
    onPriceClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val isOilUsd = asset.isUsdPerBarrel
    val isUnavailable = asset.freshness == DataFreshness.UNAVAILABLE || !asset.hasUsablePrimaryPrice
    val hasDisplayChange = !isUnavailable && (!isOilUsd || asset.isChange24hAvailable)
    val trendDirection = resolvePriceTrend(
        changeAmount = if (isOilUsd) asset.change24hUsd else asset.change24hToman,
        changePct = asset.change24hPercent,
        hasChangeData = hasDisplayChange
    )
    val trendColor = marketColors.trendColor(trendDirection)
    val trendBg = marketColors.trendContainerColor(trendDirection)
    val ageTier = FreshnessTimeFormatter.resolveAssetTier(asset, referenceNowMillis)
    val statusBadgeText = when {
        asset.unitMismatch -> strings.checkUnitLabel
        asset.disputed -> strings.disputedLabel
        asset.freshness == DataFreshness.UNAVAILABLE -> strings.unavailableBadge
        isOilUsd && asset.freshness == DataFreshness.CACHED -> strings.cachedBadge
        isOilUsd && asset.freshness == DataFreshness.DELAYED -> strings.delayedBadge
        (asset.freshness == DataFreshness.DELAYED || asset.freshness == DataFreshness.CACHED) &&
            ageTier != FreshnessAgeTier.NORMAL ->
            if (asset.freshness == DataFreshness.DELAYED) strings.delayedBadge else strings.cachedBadge
        else -> null
    }
    val deltaLabel = AssetTrendPresentation.deltaLabel(asset, usePersianDigits, hasDisplayChange)
    val hasTrendChart = AssetTrendPresentation.shouldShowSparkline(asset)
    val cardHeight = when {
        isOilUsd && hasTrendChart -> 206.dp
        isOilUsd -> 182.dp
        hasTrendChart -> 192.dp
        else -> 168.dp
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (marketColors.isAmoled) 0.dp else 2.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (marketColors.isAmoled) {
                if (isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else marketColors.hairline
            } else if (isPinned) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                marketColors.hairline.copy(alpha = 0.75f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
            .testTag("asset_row_${asset.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (hasTrendChart) {
                MiniSparkline(
                    points = asset.sparkline,
                    lineColor = trendColor.copy(alpha = 0.25f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .align(Alignment.Center)
                        .padding(horizontal = 14.dp)
                        .testTag("sparkline_${asset.id}")
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AssetBadge(
                        assetId = asset.id,
                        category = asset.category,
                        fallbackText = asset.badgeText,
                        accentHex = asset.accentHex,
                        size = 38.dp
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isFa) asset.nameFa else asset.nameEn,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isPinned) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                            Text(
                                text = asset.symbol,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            onClickLabel = strings.sourceTapHint,
                            onClick = onPriceClick
                        )
                        .minimumInteractiveComponentSize()
                        .testTag("asset_price_${asset.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (deltaLabel != null) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = trendBg,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .testTag("delta_chip_${asset.id}")
                                ) {
                                    Text(
                                        text = deltaLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = trendColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (statusBadgeText != null) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = statusBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (asset.unitMismatch || asset.disputed) {
                                    marketColors.gold
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier.testTag("status_badge_${asset.id}")
                            )
                        } else if (isOilUsd && asset.freshness == DataFreshness.LIVE) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = strings.liveBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.gain,
                                maxLines = 1
                            )
                        } else if (asset.isStablecoinPeg) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.testTag("peg_chip_${asset.id}")
                            ) {
                                Text(
                                    text = strings.stablecoinPegLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        } else if (asset.category == AssetCategory.CRYPTO && asset.priceUsd != null) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = NumberFormatters.formatUsd(asset.priceUsd, usePersianDigits),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = when {
                                    isUnavailable -> "—"
                                    isOilUsd -> NumberFormatters.formatUsd(asset.priceUsd ?: 0.0, usePersianDigits)
                                    else -> NumberFormatters.formatCardPrice(asset.priceToman, usePersianDigits)
                                },
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = if (isOilUsd) 24.sp else 27.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 30.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isUnavailable) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isOilUsd && !isUnavailable) {
                                Text(
                                    text = strings.usdPerBarrelShortUnit,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 3.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // The unit on its own line under the number: at 27sp, `۲۵٫۶۴ میلیون تومان` does not
                    // fit a two-column card, and ellipsising the currency is worse than a second line.
                    // Oil is quoted per barrel and already carries its own unit next to the price.
                    if (!isOilUsd && !isUnavailable) {
                        Text(
                            text = strings.tomanUnit,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    if (isOilUsd) {
                        val metaLine = when {
                            !isUnavailable && asset.priceToman > 0.0 ->
                                "${strings.oilTomanEstimatePrefix} ${NumberFormatters.formatCardPrice(asset.priceToman, usePersianDigits)} ${strings.tomanUnit}"
                            asset.sourceLabel.isNotBlank() -> ProviderLabels.short(asset.sourceLabel, isFa)
                            else -> ""
                        }
                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val freshnessLabel = FreshnessTimeFormatter.formatRelativeAgeLabel(
                        lastFetchMillis = FreshnessTimeFormatter.lastSuccessfulFetchMillis(asset),
                        nowMillis = referenceNowMillis,
                        strings = strings,
                        usePersianDigits = usePersianDigits,
                        isUnavailable = isUnavailable
                    )
                    val freshnessColor = when (ageTier) {
                        FreshnessAgeTier.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        FreshnessAgeTier.STALE_AMBER -> marketColors.gold
                        FreshnessAgeTier.CRITICAL_RED, FreshnessAgeTier.UNAVAILABLE -> marketColors.loss
                    }
                    val comparisonSummary = remember(asset, comparisonAssetIds) {
                        MarketComparisonHelper.buildComparison(asset, comparisonAssetIds)
                    }

                    Text(
                        text = freshnessLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = freshnessColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("freshness_chip_${asset.id}")
                    )

                    if (comparisonSummary != null) {
                        val badgeText = MarketComparisonHelper.formatComparisonBadge(
                            summary = comparisonSummary,
                            isFa = isFa,
                            usePersianDigits = usePersianDigits
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (comparisonSummary.isDivergent) {
                                marketColors.gold.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = if (comparisonSummary.isDivergent) {
                                BorderStroke(0.75.dp, marketColors.gold.copy(alpha = 0.5f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onPriceClick)
                                .testTag("comparison_badge_${asset.id}")
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (comparisonSummary.isDivergent) {
                                    marketColors.gold
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

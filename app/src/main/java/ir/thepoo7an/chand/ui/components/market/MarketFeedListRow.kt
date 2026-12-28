package ir.thepoo7an.chand.ui.components.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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

@Composable
internal fun MarketAssetListRow(
    asset: MarketAsset,
    isPinned: Boolean,
    isFa: Boolean,
    usePersianDigits: Boolean,
    comparisonAssetIds: Set<String>,
    referenceNowMillis: Long,
    strings: ChandStrings,
    onClick: () -> Unit,
    onPriceClick: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val isOilUsd = asset.isUsdPerBarrel
    val isUnavailableRow = asset.freshness == DataFreshness.UNAVAILABLE || !asset.hasUsablePrimaryPrice
    val hasDisplayChange = !isUnavailableRow && (!isOilUsd || asset.isChange24hAvailable)
    val trendDirection = resolvePriceTrend(
        changeAmount = if (isOilUsd) asset.change24hUsd else asset.change24hToman,
        changePct = asset.change24hPercent,
        hasChangeData = hasDisplayChange
    )
    val trendColor = marketColors.trendColor(trendDirection)
    val trendBg = marketColors.trendContainerColor(trendDirection)
    val ageTier = FreshnessTimeFormatter.resolveAssetTier(asset, referenceNowMillis)
    val rowDeltaLabel = AssetTrendPresentation.deltaLabel(asset, usePersianDigits, hasDisplayChange)
    val rowStatusText = when {
        asset.unitMismatch -> strings.checkUnitLabel
        asset.disputed -> strings.disputedLabel
        asset.freshness == DataFreshness.UNAVAILABLE -> strings.unavailableBadge
        isOilUsd && asset.freshness == DataFreshness.CACHED -> strings.cachedBadge
        isOilUsd && asset.freshness == DataFreshness.DELAYED -> strings.delayedBadge
        (asset.freshness == DataFreshness.DELAYED || asset.freshness == DataFreshness.CACHED) &&
            ageTier != FreshnessAgeTier.NORMAL ->
            if (asset.freshness == DataFreshness.DELAYED) strings.delayedBadge else strings.cachedBadge
        isOilUsd && asset.freshness == DataFreshness.LIVE -> strings.liveBadge
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else marketColors.hairline
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("asset_row_${asset.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssetBadge(
                assetId = asset.id,
                category = asset.category,
                fallbackText = asset.badgeText,
                accentHex = asset.accentHex,
                size = 40.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isFa) asset.nameFa else asset.nameEn,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = asset.symbol,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (asset.isStablecoinPeg) {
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
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (rowStatusText != null) {
                        Text(
                            text = rowStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                asset.unitMismatch || asset.disputed -> marketColors.gold
                                rowStatusText == strings.liveBadge -> marketColors.gain
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.testTag("status_badge_${asset.id}")
                        )
                    }
                }
                if (isOilUsd) {
                    val subEstimate = when {
                        asset.freshness != DataFreshness.UNAVAILABLE && asset.priceToman > 0.0 ->
                            "${strings.oilTomanEstimatePrefix} ${NumberFormatters.formatCardPrice(asset.priceToman, usePersianDigits)} ${strings.tomanUnit}"
                        asset.sourceLabel.isNotBlank() -> ProviderLabels.short(asset.sourceLabel, isFa)
                        else -> ""
                    }
                    if (subEstimate.isNotEmpty()) {
                        Text(
                            text = subEstimate,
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
                    isUnavailable = isUnavailableRow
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
                    Spacer(modifier = Modifier.height(3.dp))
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

            if (AssetTrendPresentation.shouldShowSparkline(asset)) {
                MiniSparkline(
                    points = asset.sparkline,
                    lineColor = trendColor,
                    modifier = Modifier
                        .width(44.dp)
                        .height(24.dp)
                        .padding(horizontal = 4.dp)
                        .testTag("sparkline_${asset.id}")
                )

                Spacer(modifier = Modifier.width(6.dp))
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }

            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        onClickLabel = strings.sourceTapHint,
                        onClick = onPriceClick
                    )
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("asset_price_${asset.id}")
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = when {
                                isUnavailableRow -> "—"
                                isOilUsd -> NumberFormatters.formatUsd(asset.priceUsd ?: 0.0, usePersianDigits)
                                else -> NumberFormatters.formatCardPrice(asset.priceToman, usePersianDigits)
                            },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (isUnavailableRow) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface
                        )
                        if (isOilUsd && !isUnavailableRow) {
                            Text(
                                text = strings.usdPerBarrelShortUnit,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (rowDeltaLabel != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = trendBg,
                        modifier = Modifier.testTag("delta_chip_${asset.id}")
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = rowDeltaLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = trendColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                // Same rule as the grid card: the unit gets its own line instead of stealing width from
                // the number (and instead of being the thing that gets ellipsised).
                if (!isOilUsd && !isUnavailableRow) {
                    Text(
                        text = strings.tomanUnit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTogglePin()
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pin_button_${asset.id}")
            ) {
                Icon(
                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (isPinned) strings.unpinAsset else strings.pinAsset,
                    tint = if (isPinned) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

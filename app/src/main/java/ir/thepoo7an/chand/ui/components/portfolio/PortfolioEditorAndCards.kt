package ir.thepoo7an.chand.ui.components.portfolio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.PortfolioCategoryBreakdown
import ir.thepoo7an.chand.data.PortfolioHoldingValuation
import ir.thepoo7an.chand.data.PortfolioSummary
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.components.alerts.parsePositiveNumber
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.theme.resolvePriceTrend
import java.util.Locale

@Composable
internal fun PortfolioSummaryCard(
    summary: PortfolioSummary,
    pStrings: PortfolioStrings,
    strings: ChandStrings,
    usePersianDigits: Boolean,
    hideBalances: Boolean = false,
    onToggleHideBalances: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(strings.tomanUnit == "تومان")
    val maskText = "••••••"
    val pnlPct = summary.change24hPercent ?: 0.0
    val pnlAmt = summary.change24hToman ?: 0.0
    val hasPnl = summary.change24hToman != null
    val trend = resolvePriceTrend(
        changeAmount = pnlAmt,
        changePct = pnlPct,
        hasChangeData = hasPnl && !hideBalances
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pStrings.totalValueLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onToggleHideBalances != null) {
                    IconButton(
                        onClick = onToggleHideBalances,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("portfolio_privacy_toggle")
                    ) {
                        Icon(
                            imageVector = if (hideBalances) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (hideBalances) uStrings.showBalanceAction else uStrings.hideBalanceAction,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.Bottom) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = if (hideBalances) maskText else NumberFormatters.formatToman(summary.totalToman, usePersianDigits),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("portfolio_total_toman")
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = strings.tomanUnit,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val usdLabel = if (hideBalances) {
                    "${pStrings.approxUsdPrefix} $maskText"
                } else {
                    summary.totalUsd?.let { usd ->
                        "${pStrings.approxUsdPrefix} ${NumberFormatters.formatUsd(usd, usePersianDigits)}"
                    } ?: "—"
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = usdLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("portfolio_total_usd")
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = pStrings.change24hLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = marketColors.trendContainerColor(trend),
                        modifier = Modifier.testTag("portfolio_pnl_chip")
                    ) {
                        val chipText = when {
                            hideBalances -> maskText
                            !hasPnl -> pStrings.changeUnavailableLabel
                            else -> NumberFormatters.formatDeltaWithArrow(
                                changeToman = pnlAmt,
                                changePct = pnlPct,
                                usePersianDigits = usePersianDigits
                            )
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = chipText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = marketColors.trendColor(trend),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            val totalCostPnl = summary.totalProfitLossToman
            val totalCostPct = summary.totalProfitLossPercent
            if (totalCostPnl != null && totalCostPct != null) {
                val costTrend = resolvePriceTrend(
                    changeAmount = totalCostPnl,
                    changePct = totalCostPct,
                    hasChangeData = true
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = marketColors.trendContainerColor(costTrend),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_cost_basis_pnl_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uStrings.costBasisPnlLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val deltaStr = if (hideBalances) {
                                maskText
                            } else {
                                NumberFormatters.formatDeltaWithArrow(
                                    changeToman = totalCostPnl,
                                    changePct = totalCostPct,
                                    usePersianDigits = usePersianDigits
                                )
                            }
                            Text(
                                text = deltaStr,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = marketColors.trendColor(costTrend)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortfolioAllocationCard(
    categories: List<PortfolioCategoryBreakdown>,
    pStrings: PortfolioStrings,
    strings: ChandStrings,
    usePersianDigits: Boolean
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_allocation_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = pStrings.breakdownTitle,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            categories.forEach { item ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.categoryLabel(item.category),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val pct = String.format(Locale.US, "%.1f%%", item.sharePercent)
                            Text(
                                text = NumberFormatters.applyDigits(pct, usePersianDigits),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((item.sharePercent / 100.0).toFloat().coerceIn(0.02f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortfolioHoldingCard(
    item: PortfolioHoldingValuation,
    isFa: Boolean,
    usePersianDigits: Boolean,
    pStrings: PortfolioStrings,
    strings: ChandStrings,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSetPlAlert: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val holding = item.holding
    val asset = item.asset
    val qtyFormatted = formatQuantity(holding.quantity, usePersianDigits)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_item_${holding.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (asset != null) {
                    AssetBadge(
                        assetId = asset.id,
                        category = asset.category,
                        fallbackText = asset.badgeText,
                        accentHex = asset.accentHex,
                        size = 40.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset?.let { if (isFa) it.nameFa else it.nameEn } ?: holding.assetId,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$qtyFormatted ${asset?.symbol ?: holding.assetId}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (holding.note.isNotBlank()) {
                        Text(
                            text = holding.note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (item.isPriced) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "${NumberFormatters.formatToman(item.totalValueToman, usePersianDigits)} ${strings.tomanUnit}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        item.totalValueUsd?.let { usd ->
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "${pStrings.approxUsdPrefix} ${NumberFormatters.formatUsd(usd, usePersianDigits)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Text(
                            text = pStrings.unpricedBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.gold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.isPriced) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "${pStrings.unitPricePrefix} ${NumberFormatters.formatToman(item.unitPriceToman, usePersianDigits)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val pnl = item.profitLossToman
                        val pnlPct = item.profitLossPercent
                        val avgBuy = holding.averageBuyPriceToman
                        if (pnl != null && pnlPct != null && avgBuy != null) {
                            val uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa)
                            val itemTrend = resolvePriceTrend(pnl, pnlPct, hasChangeData = true)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "${uStrings.boughtAtPrefix} ${NumberFormatters.formatToman(avgBuy, usePersianDigits)} · ${NumberFormatters.formatDeltaWithArrow(pnl, pnlPct, usePersianDigits)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.trendColor(itemTrend),
                                    modifier = Modifier.testTag("portfolio_item_pnl_${holding.id}")
                                )
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (onSetPlAlert != null && holding.averageBuyPriceToman != null && item.isPriced) {
                        val uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa)
                        IconButton(
                            onClick = onSetPlAlert,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("portfolio_pl_alert_${holding.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = uStrings.portfolioSetPlAlertAction,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("portfolio_edit_${holding.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = pStrings.editHoldingTitle,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("portfolio_delete_${holding.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = pStrings.deleteHoldingButton,
                            tint = marketColors.loss,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatQuantity(quantity: Double, usePersianDigits: Boolean): String {
    val raw = if (quantity % 1.0 == 0.0) {
        NumberFormatters.formatToman(quantity, false)
    } else {
        String.format(Locale.US, "%,.4f", quantity).trimEnd('0').trimEnd('.')
    }
    return NumberFormatters.applyDigits(raw, usePersianDigits)
}

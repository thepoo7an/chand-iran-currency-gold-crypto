package ir.thepoo7an.chand.ui.components.alerts

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.SmartAlertStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.components.NumberDirection
import java.util.Locale

@Composable
internal fun PriceAlertCard(
    alert: PriceAlert,
    asset: MarketAsset?,
    isFa: Boolean,
    usePersianDigits: Boolean,
    strings: ChandStrings,
    onToggleEnabled: () -> Unit,
    onRearm: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val smartStrings = SmartAlertStrings.forLanguage(isFa)
    val statusBg = when {
        !alert.isEnabled -> MaterialTheme.colorScheme.surfaceVariant
        alert.isTriggered -> marketColors.gold.copy(alpha = 0.18f)
        else -> marketColors.gainContainer
    }
    val statusFg = when {
        !alert.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
        alert.isTriggered -> marketColors.gold
        else -> marketColors.gain
    }

    val titleText = when (alert.ruleType) {
        AlertRuleType.USDT_USD_SPREAD -> smartStrings.spreadAlertAssetTitle
        else -> asset?.let { if (isFa) it.nameFa else it.nameEn } ?: alert.assetId
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (alert.isTriggered) marketColors.gold.copy(alpha = 0.45f) else marketColors.hairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("alert_card_${alert.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (asset != null && alert.ruleType != AlertRuleType.USDT_USD_SPREAD) {
                    AssetBadge(
                        assetId = asset.id,
                        category = asset.category,
                        fallbackText = asset.badgeText,
                        accentHex = asset.accentHex,
                        size = 38.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (alert.ruleType != AlertRuleType.USDT_USD_SPREAD && asset != null && asset.priceToman > 0.0) {
                        NumberDirection(usePersianDigits) {
                            Text(
                                text = "${asset.symbol} · ${NumberFormatters.formatToman(asset.priceToman, usePersianDigits)} ${strings.tomanUnit}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (alert.ruleType == AlertRuleType.USDT_USD_SPREAD) {
                        Text(
                            text = smartStrings.ruleUsdUsdtSpread,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusBg
                ) {
                    Text(
                        text = if (alert.isTriggered) strings.alertTriggeredStatus else strings.alertArmedStatus,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusFg,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("alert_status_${alert.id}")
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = alert.isEnabled,
                    onCheckedChange = { onToggleEnabled() },
                    modifier = Modifier.testTag("alert_toggle_${alert.id}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (alert.ruleType) {
                    AlertRuleType.PRICE_BOUNDS -> {
                        alert.upperBoundToman?.let { upper ->
                            AlertBoundChip(
                                label = strings.alertUpperShort,
                                value = NumberFormatters.formatToman(upper, usePersianDigits),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        alert.lowerBoundToman?.let { lower ->
                            AlertBoundChip(
                                label = strings.alertLowerShort,
                                value = NumberFormatters.formatToman(lower, usePersianDigits),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    AlertRuleType.CHANGE_PERCENT_24H -> {
                        alert.changePercentThreshold?.let { pct ->
                            AlertBoundChip(
                                label = smartStrings.change24hShort,
                                value = "±${formatPercentThreshold(pct, usePersianDigits)}%",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    AlertRuleType.USDT_USD_SPREAD -> {
                        alert.spreadPercentThreshold?.let { pct ->
                            AlertBoundChip(
                                label = smartStrings.spreadShort,
                                value = "±${formatPercentThreshold(pct, usePersianDigits)}%",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    AlertRuleType.PROFIT_LOSS_PERCENT -> {
                        alert.plPercentThreshold?.let { pct ->
                            AlertBoundChip(
                                label = smartStrings.plShort,
                                value = "±${formatPercentThreshold(pct, usePersianDigits)}%",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (alert.isTriggered) {
                    TextButton(
                        onClick = onRearm,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_rearm_${alert.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.alertRearmButton)
                    }
                }
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("alert_edit_${alert.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.editAlertTitle.substringBefore(" "))
                }
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("alert_delete_${alert.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = marketColors.loss,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.alertDeleteButton, color = marketColors.loss)
                }
            }
        }
    }
}

@Composable
private fun AlertBoundChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun formatPercentThreshold(value: Double, usePersianDigits: Boolean): String {
    val raw = if (value % 1.0 == 0.0) {
        String.format(Locale.US, "%.1f", value)
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
    return NumberFormatters.applyDigits(raw, usePersianDigits)
}

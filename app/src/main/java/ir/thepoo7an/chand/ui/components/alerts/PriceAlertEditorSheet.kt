package ir.thepoo7an.chand.ui.components.alerts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.SmartAlertStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PriceAlertEditorSheet(
    existingAlert: PriceAlert?,
    defaultAssetId: String,
    assets: List<MarketAsset>,
    isFa: Boolean,
    usePersianDigits: Boolean,
    strings: ChandStrings,
    initialRuleType: AlertRuleType = AlertRuleType.PRICE_BOUNDS,
    onSave: (
        assetId: String,
        ruleType: AlertRuleType,
        upperToman: Double?,
        lowerToman: Double?,
        changePercent: Double?,
        spreadPercent: Double?,
        plPercent: Double?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val marketColors = LocalMarketColors.current
    val smartStrings = SmartAlertStrings.forLanguage(isFa)

    var selectedRule by remember(existingAlert, initialRuleType) {
        mutableStateOf(existingAlert?.ruleType ?: initialRuleType)
    }
    var selectedAssetId by remember(existingAlert, defaultAssetId) {
        mutableStateOf(existingAlert?.assetId ?: defaultAssetId)
    }
    var upperText by remember(existingAlert) {
        mutableStateOf(existingAlert?.upperBoundToman?.let(::formatInputNumber) ?: "")
    }
    var lowerText by remember(existingAlert) {
        mutableStateOf(existingAlert?.lowerBoundToman?.let(::formatInputNumber) ?: "")
    }
    var percentText by remember(existingAlert) {
        mutableStateOf(
            (existingAlert?.changePercentThreshold ?: existingAlert?.spreadPercentThreshold
                ?: existingAlert?.plPercentThreshold)
                ?.let(::formatInputNumber) ?: ""
        )
    }
    var showError by remember { mutableStateOf(false) }

    val selectedAsset = assets.firstOrNull { it.id == selectedAssetId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("alert_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (existingAlert == null) strings.createAlertTitle else strings.editAlertTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = smartStrings.ruleTypeLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Four rule types no longer fit one weighted row without clipping Persian labels, so they are laid
            // out as a 2x2 grid instead of a single row.
            val ruleOptions = listOf(
                AlertRuleType.PRICE_BOUNDS to smartStrings.rulePriceBounds,
                AlertRuleType.CHANGE_PERCENT_24H to smartStrings.ruleChange24h,
                AlertRuleType.USDT_USD_SPREAD to smartStrings.ruleUsdUsdtSpread,
                AlertRuleType.PROFIT_LOSS_PERCENT to smartStrings.ruleProfitLoss
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ruleOptions.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { (rule, label) ->
                            val selected = rule == selectedRule
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else marketColors.hairline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        selectedRule = rule
                                        showError = false
                                    }
                                    .testTag("alert_rule_${rule.name}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (selectedRule != AlertRuleType.USDT_USD_SPREAD) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(assets, key = { it.id }) { asset ->
                        val selected = asset.id == selectedAssetId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else marketColors.hairline
                            ),
                            modifier = Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedAssetId = asset.id }
                                .testTag("alert_asset_${asset.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(text = asset.badgeText)
                                Text(
                                    text = asset.symbol,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (selectedAsset != null && selectedAsset.priceToman > 0.0) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${selectedAsset.symbol} = ${NumberFormatters.formatToman(selectedAsset.priceToman, usePersianDigits)} ${strings.tomanUnit}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                val usd = assets.firstOrNull { it.id == "USD" }
                val usdt = assets.firstOrNull { it.id == "USDT" }
                if (usd != null && usdt != null && usd.priceToman > 0.0 && usdt.priceToman > 0.0) {
                    val spreadPct = (usd.priceToman - usdt.priceToman) / usdt.priceToman * 100.0
                    Text(
                        text = "${smartStrings.spreadShort} ${NumberFormatters.formatPercent(spreadPct, usePersianDigits)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (selectedRule == AlertRuleType.PRICE_BOUNDS) {
                OutlinedTextField(
                    value = upperText,
                    onValueChange = {
                        upperText = it
                        showError = false
                    },
                    label = { Text(strings.alertUpperBoundLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_upper_input")
                )

                OutlinedTextField(
                    value = lowerText,
                    onValueChange = {
                        lowerText = it
                        showError = false
                    },
                    label = { Text(strings.alertLowerBoundLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_lower_input")
                )

                Text(
                    text = if (showError) strings.alertInvalidBoundsError else strings.alertBoundHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showError) marketColors.loss else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (showError) Modifier.testTag("alert_bounds_error") else Modifier
                )
            } else {
                OutlinedTextField(
                    value = percentText,
                    onValueChange = {
                        percentText = it
                        showError = false
                    },
                    label = {
                        Text(
                            when (selectedRule) {
                                AlertRuleType.CHANGE_PERCENT_24H -> smartStrings.changePercentLabel
                                AlertRuleType.USDT_USD_SPREAD -> smartStrings.spreadPercentLabel
                                else -> smartStrings.plPercentLabel
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_percent_input")
                )

                Text(
                    text = if (showError) {
                        smartStrings.invalidPercentError
                    } else {
                        when (selectedRule) {
                            AlertRuleType.CHANGE_PERCENT_24H -> smartStrings.changePercentHint
                            AlertRuleType.USDT_USD_SPREAD -> smartStrings.spreadPercentHint
                            else -> smartStrings.plPercentHint
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showError) marketColors.loss else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (showError) Modifier.testTag("alert_bounds_error") else Modifier
                )
            }

            Button(
                onClick = {
                    when (selectedRule) {
                        AlertRuleType.PRICE_BOUNDS -> {
                            val parsedUpper = parsePositiveNumber(upperText)
                            val parsedLower = parsePositiveNumber(lowerText)
                            val validUpperText = upperText.isBlank() || parsedUpper != null
                            val validLowerText = lowerText.isBlank() || parsedLower != null
                            val candidate = PriceAlert(
                                id = existingAlert?.id ?: "draft",
                                assetId = selectedAssetId,
                                upperBoundToman = parsedUpper,
                                lowerBoundToman = parsedLower,
                                ruleType = AlertRuleType.PRICE_BOUNDS
                            )
                            if (!validUpperText || !validLowerText || !candidate.hasValidBounds) {
                                showError = true
                            } else {
                                onSave(
                                    selectedAssetId,
                                    AlertRuleType.PRICE_BOUNDS,
                                    parsedUpper,
                                    parsedLower,
                                    null,
                                    null,
                                    null
                                )
                            }
                        }
                        AlertRuleType.CHANGE_PERCENT_24H -> {
                            val parsedPct = parsePositiveNumber(percentText)
                            val candidate = PriceAlert(
                                id = existingAlert?.id ?: "draft",
                                assetId = selectedAssetId,
                                ruleType = AlertRuleType.CHANGE_PERCENT_24H,
                                changePercentThreshold = parsedPct
                            )
                            if (parsedPct == null || !candidate.hasValidBounds) {
                                showError = true
                            } else {
                                onSave(
                                    selectedAssetId,
                                    AlertRuleType.CHANGE_PERCENT_24H,
                                    null,
                                    null,
                                    parsedPct,
                                    null,
                                    null
                                )
                            }
                        }
                        AlertRuleType.USDT_USD_SPREAD -> {
                            val parsedPct = parsePositiveNumber(percentText)
                            val candidate = PriceAlert(
                                id = existingAlert?.id ?: "draft",
                                assetId = "USD",
                                ruleType = AlertRuleType.USDT_USD_SPREAD,
                                spreadPercentThreshold = parsedPct
                            )
                            if (parsedPct == null || !candidate.hasValidBounds) {
                                showError = true
                            } else {
                                onSave("USD", AlertRuleType.USDT_USD_SPREAD, null, null, null, parsedPct, null)
                            }
                        }
                        AlertRuleType.PROFIT_LOSS_PERCENT -> {
                            val parsedPct = parsePositiveNumber(percentText)
                            val candidate = PriceAlert(
                                id = existingAlert?.id ?: "draft",
                                assetId = selectedAssetId,
                                ruleType = AlertRuleType.PROFIT_LOSS_PERCENT,
                                plPercentThreshold = parsedPct
                            )
                            if (parsedPct == null || !candidate.hasValidBounds) {
                                showError = true
                            } else {
                                onSave(
                                    selectedAssetId,
                                    AlertRuleType.PROFIT_LOSS_PERCENT,
                                    null,
                                    null,
                                    null,
                                    null,
                                    parsedPct
                                )
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("alert_save_button")
            ) {
                Text(text = strings.alertSaveButton)
            }
        }
    }
}

private fun formatInputNumber(value: Double): String =
    if (value >= 1.0 && value % 1.0 == 0.0) value.toLong().toString() else value.toString()

internal fun parsePositiveNumber(raw: String): Double? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val normalized = buildString(trimmed.length) {
        for (ch in trimmed) {
            when (ch) {
                '۰' -> append('0')
                '۱' -> append('1')
                '۲' -> append('2')
                '۳' -> append('3')
                '۴' -> append('4')
                '۵' -> append('5')
                '۶' -> append('6')
                '۷' -> append('7')
                '۸' -> append('8')
                '۹' -> append('9')
                ',', '٬', ' ' -> Unit
                '٫' -> append('.')
                else -> append(ch)
            }
        }
    }
    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
}

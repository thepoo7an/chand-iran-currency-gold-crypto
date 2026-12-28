package ir.thepoo7an.chand.ui.components.converter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import ir.thepoo7an.chand.ui.components.NumberDirection
import kotlinx.coroutines.delay

internal enum class PickerTarget { FROM, TO }

@Composable
internal fun ConverterCardsColumn(
    fromAsset: MarketAsset,
    toAsset: MarketAsset,
    inputAmountText: String,
    outputValue: Double,
    tomanValue: Double,
    unitCrossRate: Double,
    assets: List<MarketAsset>,
    showEquivalents: Boolean,
    swapRotation: Float,
    isFa: Boolean,
    compact: Boolean,
    prefs: AppPreferences,
    strings: ChandStrings,
    onOpenPicker: (PickerTarget) -> Unit,
    onSwap: () -> Unit,
    onPresetClick: (String) -> Unit,
    onSelectEquivalent: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val isFromToman = fromAsset.id == MarketViewModel.TOMAN_ASSET_ID

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
                ConverterSideCard(
                    roleLabel = strings.fromLabel,
                    asset = fromAsset,
                    displayValue = NumberFormatters.applyDigits(
                        formatRawInput(inputAmountText),
                        prefs.usePersianDigits
                    ),
                    isInput = true,
                    isFa = isFa,
                    compact = compact,
                    onSelectAssetClick = { onOpenPicker(PickerTarget.FROM) },
                    modifier = Modifier.testTag("converter_from_card")
                )

                ConverterSideCard(
                    roleLabel = strings.toLabel,
                    asset = toAsset,
                    displayValue = NumberFormatters.formatConverterAmount(outputValue, prefs.usePersianDigits),
                    isInput = false,
                    isFa = isFa,
                    compact = compact,
                    onSelectAssetClick = { onOpenPicker(PickerTarget.TO) },
                    copyText = if (outputValue > 0.0) NumberFormatters.formatConverterAmount(outputValue, false) else null,
                    modifier = Modifier.testTag("converter_to_card")
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                border = BorderStroke(3.dp, MaterialTheme.colorScheme.background),
                shadowElevation = if (marketColors.isAmoled) 0.dp else 4.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onSwap)
                    .testTag("swap_currencies_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.SwapVert,
                        contentDescription = strings.swapLabel,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(swapRotation)
                    )
                }
            }
        }

        val unitRateText = remember(unitCrossRate, fromAsset.symbol, toAsset.symbol, prefs.usePersianDigits) {
            if (unitCrossRate > 0.0 && unitCrossRate < 0.0001) {
                "1 ${toAsset.symbol} = ${
                    NumberFormatters.formatConverterAmount(1.0 / unitCrossRate, prefs.usePersianDigits)
                } ${fromAsset.symbol}"
            } else {
                "1 ${fromAsset.symbol} = ${
                    NumberFormatters.formatConverterAmount(unitCrossRate, prefs.usePersianDigits)
                } ${toAsset.symbol}"
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, marketColors.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.ratePerOnePrefix,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = unitRateText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("unit_cross_rate")
                    )
                }
            }
        }

        val presets = remember(isFromToman) {
            if (isFromToman) {
                listOf("100000", "1000000", "10000000", "100000000")
            } else {
                listOf("1", "10", "100", "1000", "10000")
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(presets) { preset ->
                val isSelected = inputAmountText == preset
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                        else marketColors.hairline
                    ),
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPresetClick(preset) }
                        .testTag("preset_$preset")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        val chipText = if (isFromToman) {
                            NumberFormatters.formatCompactPresetLabel(
                                rawPreset = preset,
                                language = prefs.language,
                                usePersianDigits = prefs.usePersianDigits
                            )
                        } else {
                            NumberFormatters.applyDigits(
                                preset.toDouble().let { NumberFormatters.formatToman(it, false) },
                                prefs.usePersianDigits
                            )
                        }
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        val benchmarkAssets = remember(assets, fromAsset.id, toAsset.id) {
            assets.filter {
                it.priceToman > 0.0 &&
                    it.id in listOf("USD", "EUR", "GOLD_18K", "BTC") &&
                    it.id != fromAsset.id &&
                    it.id != toAsset.id
            }
        }
        if (showEquivalents && benchmarkAssets.isNotEmpty() && tomanValue > 0.0) {
            Text(
                text = strings.quickEquivalentTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(benchmarkAssets, key = { it.id }) { item ->
                    val eqVal = if (item.priceToman > 0.0) tomanValue / item.priceToman else 0.0
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, marketColors.hairline),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectEquivalent(item.id) }
                            .testTag("equivalent_chip_${item.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${item.badgeText} ${item.symbol}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NumberDirection(prefs.usePersianDigits) {
                                Text(
                                    text = NumberFormatters.formatConverterAmount(eqVal, prefs.usePersianDigits),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConverterSideCard(
    roleLabel: String,
    asset: MarketAsset,
    displayValue: String,
    isInput: Boolean,
    isFa: Boolean,
    compact: Boolean,
    onSelectAssetClick: () -> Unit,
    copyText: String? = null,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uStrings = UpgradeFeatureStrings.forLanguage(isFa)
    var copied by remember(copyText) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }
    val amountFontSize = when {
        displayValue.length <= 8 -> if (compact) 22.sp else 24.sp
        displayValue.length <= 11 -> 19.sp
        displayValue.length <= 14 -> 16.sp
        else -> 14.sp
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (marketColors.isAmoled) 0.dp else 1.5.dp,
        border = BorderStroke(
            width = if (isInput) 1.25.dp else 1.dp,
            color = if (isInput) MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
            else marketColors.hairline
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = if (compact) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onSelectAssetClick)
                    .minimumInteractiveComponentSize()
                    .testTag(if (isInput) "from_asset_selector" else "to_asset_selector")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssetBadge(
                        assetId = asset.id,
                        category = asset.category,
                        fallbackText = asset.badgeText,
                        accentHex = asset.accentHex,
                        size = 30.dp
                    )
                    Column(modifier = Modifier.widthIn(max = 96.dp)) {
                        Text(
                            text = asset.symbol,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = if (isFa) asset.nameFa else asset.nameEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            val copyModifier = if (copyText != null) {
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .semantics {
                        contentDescription = if (copied) uStrings.resultCopiedMessage else uStrings.copyResultAction
                    }
                    .clickable {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText(asset.symbol, copyText))
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("converter_copy_output_button")
            } else {
                Modifier
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .weight(1f)
                    .then(copyModifier)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (copyText != null) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = if (copied) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = roleLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = displayValue,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = amountFontSize,
                            lineHeight = amountFontSize * 1.15f,
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (isInput) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(
                            if (isInput) "converter_input_value" else "converter_output_value"
                        )
                    )
                }
            }
        }
    }
}

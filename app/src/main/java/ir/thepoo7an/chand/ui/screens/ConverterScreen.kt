package ir.thepoo7an.chand.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.ui.components.AssetBadge
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetIds
import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetResolver
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel

private enum class PickerTarget { FROM, TO }

@Composable
fun ConverterScreen(
    uiState: MarketUiState,
    fromAssetId: String,
    toAssetId: String,
    inputAmountText: String,
    prefs: AppPreferences,
    strings: ChandStrings,
    showEquivalents: Boolean = true,
    onSetFromAsset: (String) -> Unit,
    onSetToAsset: (String) -> Unit,
    onSwapAssets: () -> Unit,
    onPresetClick: (String) -> Unit,
    onKeypadPress: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val assets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
    val isFa = prefs.language == AppLanguage.FA
    var pickerTarget by remember { mutableStateOf<PickerTarget?>(null) }
    var swapSpins by remember { mutableIntStateOf(0) }
    val swapRotation by animateFloatAsState(
        targetValue = swapSpins * 180f,
        animationSpec = spring(),
        label = "swap_spin"
    )

    val tomanVirtual = remember(strings) {
        MarketAsset(
            id = MarketViewModel.TOMAN_ASSET_ID,
            symbol = "TMN",
            nameFa = strings.tomanAssetName,
            nameEn = strings.tomanAssetName,
            category = AssetCategory.FIAT,
            badgeText = "🇮🇷",
            accentHex = 0xFF10B981,
            priceToman = 1.0
        )
    }

    val usableAssets = remember(assets) { assets.filter { it.priceToman > 0.0 } }
    val allChoices = remember(usableAssets, tomanVirtual) { listOf(tomanVirtual) + usableAssets }
    // The ids arrive already resolved by MarketViewModel.converterAssetIds, so this lookup is a no-op
    // in the app: running the same resolver here only guards direct callers (previews, tests) and can
    // never pick a different asset than the one the view model swaps, presets and equivalents act on.
    val shownIds = remember(fromAssetId, toAssetId, usableAssets) {
        ConverterAssetResolver.resolve(fromAssetId, toAssetId, usableAssets.map { it.id })
            ?: ConverterAssetIds(fromAssetId, toAssetId)
    }
    val resolvedFrom = allChoices.firstOrNull { it.id == shownIds.fromId } ?: tomanVirtual
    val resolvedTo = allChoices.firstOrNull { it.id == shownIds.toId } ?: tomanVirtual

    val inputNumeric = inputAmountText.toDoubleOrNull() ?: 0.0
    val tomanValue = inputNumeric * resolvedFrom.priceToman
    val outputValue = if (resolvedTo.priceToman > 0.0) tomanValue / resolvedTo.priceToman else 0.0
    val unitCrossRate = if (resolvedTo.priceToman > 0.0) {
        resolvedFrom.priceToman / resolvedTo.priceToman
    } else {
        0.0
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 900.dp)
    ) {
        val isWide = maxWidth >= 640.dp
        val isCompactHeight = maxHeight < 520.dp
        val isUltraShortHeight = maxHeight < 410.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with standalone Top-Left Quick Access Settings (in RTL)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 8.dp,
                        top = if (isCompactHeight) 6.dp else 10.dp,
                        bottom = if (isCompactHeight) 4.dp else 6.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.converterTitle,
                    style = if (isCompactHeight) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("converter_settings_button")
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

            if (usableAssets.isEmpty()) {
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
                        if (uiState is MarketUiState.Error) {
                            Icon(
                                imageVector = Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = strings.networkUnavailableBanner,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = strings.updating,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ConverterCardsColumn(
                        fromAsset = resolvedFrom,
                        toAsset = resolvedTo,
                        inputAmountText = inputAmountText,
                        outputValue = outputValue,
                        tomanValue = tomanValue,
                        unitCrossRate = unitCrossRate,
                        assets = usableAssets,
                        showEquivalents = showEquivalents,
                        swapRotation = swapRotation,
                        isFa = isFa,
                        compact = false,
                        prefs = prefs,
                        strings = strings,
                        onOpenPicker = { pickerTarget = it },
                        onSwap = {
                            swapSpins++
                            onSwapAssets()
                        },
                        onPresetClick = onPresetClick,
                        onSelectEquivalent = onSetToAsset,
                        modifier = Modifier
                            .weight(1.1f)
                            .verticalScroll(rememberScrollState())
                    )
                    NumericKeypad(
                        usePersianDigits = prefs.usePersianDigits,
                        onKeyPress = onKeypadPress,
                        modifier = Modifier
                            .weight(0.9f)
                            .align(Alignment.Bottom)
                            .padding(bottom = 12.dp)
                    )
                }
            } else if (isUltraShortHeight) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConverterCardsColumn(
                        fromAsset = resolvedFrom,
                        toAsset = resolvedTo,
                        inputAmountText = inputAmountText,
                        outputValue = outputValue,
                        tomanValue = tomanValue,
                        unitCrossRate = unitCrossRate,
                        assets = usableAssets,
                        showEquivalents = showEquivalents,
                        swapRotation = swapRotation,
                        isFa = isFa,
                        compact = true,
                        prefs = prefs,
                        strings = strings,
                        onOpenPicker = { pickerTarget = it },
                        onSwap = {
                            swapSpins++
                            onSwapAssets()
                        },
                        onPresetClick = onPresetClick,
                        onSelectEquivalent = onSetToAsset
                    )
                    NumericKeypad(
                        usePersianDigits = prefs.usePersianDigits,
                        onKeyPress = onKeypadPress,
                        keyHeight = 44.dp,
                        rowSpacing = 6.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    ConverterCardsColumn(
                        fromAsset = resolvedFrom,
                        toAsset = resolvedTo,
                        inputAmountText = inputAmountText,
                        outputValue = outputValue,
                        tomanValue = tomanValue,
                        unitCrossRate = unitCrossRate,
                        assets = usableAssets,
                        showEquivalents = showEquivalents,
                        swapRotation = swapRotation,
                        isFa = isFa,
                        compact = isCompactHeight,
                        prefs = prefs,
                        strings = strings,
                        onOpenPicker = { pickerTarget = it },
                        onSwap = {
                            swapSpins++
                            onSwapAssets()
                        },
                        onPresetClick = onPresetClick,
                        onSelectEquivalent = onSetToAsset,
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    )

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 6.dp else 8.dp))

                    NumericKeypad(
                        usePersianDigits = prefs.usePersianDigits,
                        onKeyPress = onKeypadPress,
                        keyHeight = if (isCompactHeight) 44.dp else 48.dp,
                        rowSpacing = if (isCompactHeight) 6.dp else 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isCompactHeight) 4.dp else 8.dp)
                    )
                }
            }
        }
    }

    pickerTarget?.let { target ->
        AssetPickerSheet(
            choices = allChoices,
            selectedAssetId = if (target == PickerTarget.FROM) resolvedFrom.id else resolvedTo.id,
            isFa = isFa,
            usePersianDigits = prefs.usePersianDigits,
            strings = strings,
            onSelect = { selected ->
                if (target == PickerTarget.FROM) onSetFromAsset(selected.id) else onSetToAsset(selected.id)
                pickerTarget = null
            },
            onDismiss = { pickerTarget = null }
        )
    }
}

@Composable
private fun ConverterCardsColumn(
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
        // Conversion cards with centered Swap ring overlay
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

        // Unit reference pill (invert tiny fractions like 1 TMN -> BTC so it never shows "= 0")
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

        // Quick Amount Presets (Toman-aware magnitudes when converting from Toman)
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

        // Clickable Live Equivalents Strip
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
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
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
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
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

            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = roleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

@Composable
private fun NumericKeypad(
    usePersianDigits: Boolean,
    onKeyPress: (String) -> Unit,
    keyHeight: Dp = 48.dp,
    rowSpacing: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current

    val rows = listOf(
        listOf("7", "8", "9", "C"),
        listOf("4", "5", "6", "BACKSPACE"),
        listOf("1", "2", "3", "000"),
        listOf(".", "0")
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(rowSpacing)
        ) {
            rows.forEach { rowKeys ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowKeys.forEach { key ->
                        val isAction = key == "C" || key == "BACKSPACE"
                        val weight = if (rowKeys.size == 2 && key == "0") 3f else 1f
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = when (key) {
                                "C" -> marketColors.lossContainer
                                "BACKSPACE" -> MaterialTheme.colorScheme.primaryContainer
                                "000" -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                else -> MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isAction) Color.Transparent else marketColors.hairline
                            ),
                            modifier = Modifier
                                .weight(weight)
                                .height(keyHeight)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onKeyPress(key)
                                }
                                .testTag("keypad_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (key == "BACKSPACE") {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                        contentDescription = "Backspace",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = if (key == "C" || key == ".") key
                                        else NumberFormatters.applyDigits(key, usePersianDigits),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = if (key == "C") marketColors.loss
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssetPickerSheet(
    choices: List<MarketAsset>,
    selectedAssetId: String,
    isFa: Boolean,
    usePersianDigits: Boolean,
    strings: ChandStrings,
    onSelect: (MarketAsset) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val marketColors = LocalMarketColors.current
    var filterQuery by remember { mutableStateOf("") }
    val filteredChoices = remember(choices, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) choices
        else choices.filter { item ->
            item.symbol.lowercase().contains(q) ||
                item.id.lowercase().contains(q) ||
                item.nameFa.lowercase().contains(q) ||
                item.nameEn.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = strings.selectAssetTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            )

            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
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
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { filterQuery = "" }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = marketColors.hairline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("picker_search_input")
            )

            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(min = 240.dp, max = 440.dp)
            ) {
                items(filteredChoices, key = { it.id }) { item ->
                    val isSelected = item.id == selectedAssetId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            else marketColors.hairline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelect(item) }
                            .testTag("picker_item_${item.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AssetBadge(
                                assetId = item.id,
                                category = item.category,
                                fallbackText = item.badgeText,
                                accentHex = item.accentHex,
                                size = 34.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isFa) item.nameFa else item.nameEn,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = item.symbol,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (item.id != MarketViewModel.TOMAN_ASSET_ID) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${
                                            NumberFormatters.formatToman(item.priceToman, usePersianDigits)
                                        } ${if (isFa) "ت" else "TMN"}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatRawInput(raw: String): String {
    if (raw.isEmpty()) return "0"
    val parts = raw.split(".")
    val intPart = parts.getOrNull(0).orEmpty()
    val groupedInt = if (intPart.isEmpty()) {
        if (parts.size > 1) "0" else ""
    } else {
        buildString(intPart.length + intPart.length / 3) {
            val len = intPart.length
            for (i in 0 until len) {
                val ch = intPart[i]
                append(ch)
                val remaining = len - 1 - i
                if (ch.isDigit() && remaining > 0 && remaining % 3 == 0) {
                    append(',')
                }
            }
        }
    }
    return if (parts.size > 1) "$groupedInt.${parts[1]}" else groupedInt
}

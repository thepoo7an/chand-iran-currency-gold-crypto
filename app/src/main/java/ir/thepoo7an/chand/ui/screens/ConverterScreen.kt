package ir.thepoo7an.chand.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.ui.components.converter.AssetPickerSheet
import ir.thepoo7an.chand.ui.components.converter.ConverterCardsColumn
import ir.thepoo7an.chand.ui.components.converter.GoldPurchaseCalculatorSheet
import ir.thepoo7an.chand.ui.components.converter.NumericKeypad
import ir.thepoo7an.chand.ui.components.converter.PickerTarget
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.GoldCalculatorStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetIds
import ir.thepoo7an.chand.ui.viewmodel.ConverterAssetResolver
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel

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
    onSaveGoldCalcDefaults: (wage: String, profit: String, tax: String, is24K: Boolean) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val assets = (uiState as? MarketUiState.Ready)?.assets.orEmpty()
    val isFa = prefs.language == AppLanguage.FA
    var pickerTarget by remember { mutableStateOf<PickerTarget?>(null) }
    var swapSpins by remember { mutableIntStateOf(0) }
    var showGoldCalculator by rememberSaveable { mutableStateOf(false) }
    val goldCalculatorStrings = GoldCalculatorStrings.forLanguage(isFa)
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

    GoldPurchaseCalculatorSheet(
        assets = assets,
        isFa = isFa,
        usePersianDigits = prefs.usePersianDigits,
        visible = showGoldCalculator,
        onDismiss = { showGoldCalculator = false },
        initialWageText = prefs.goldCalcWageInput,
        initialProfitText = prefs.goldCalcProfitInput,
        initialTaxText = prefs.goldCalcTaxInput,
        initialIs24K = prefs.goldCalcIs24K,
        onSaveDefaults = onSaveGoldCalcDefaults
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 900.dp)
    ) {
        val isWide = maxWidth >= 600.dp
        val isCompactHeight = maxHeight < 520.dp
        val isUltraShortHeight = maxHeight < 410.dp

        Column(modifier = Modifier.fillMaxSize()) {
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showGoldCalculator = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("converter_gold_calculator_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, marketColors.hairline),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Scale,
                                    contentDescription = goldCalculatorStrings.entryDescription,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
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
                        backspaceContentDescription = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa).backspaceAction,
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
                        keyHeight = 48.dp,
                        rowSpacing = 6.dp,
                        backspaceContentDescription = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa).backspaceAction,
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
                        keyHeight = 48.dp,
                        rowSpacing = if (isCompactHeight) 6.dp else 8.dp,
                        backspaceContentDescription = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa).backspaceAction,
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

internal fun formatRawInput(raw: String): String =
    ir.thepoo7an.chand.ui.components.converter.formatRawInput(raw)

package ir.thepoo7an.chand.ui.components.converter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.data.GoldKarat
import ir.thepoo7an.chand.data.GoldPurchaseCalculator
import ir.thepoo7an.chand.data.GoldPurchaseInput
import ir.thepoo7an.chand.data.GoldPurchaseQuote
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.NumberDirection
import ir.thepoo7an.chand.ui.strings.GoldCalculatorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlinx.coroutines.delay

private const val GOLD_18K_ID = "GOLD_18K"
private const val GOLD_24K_ID = "GOLD_24K"
private val QUICK_WEIGHTS_GRAMS = listOf(1.0, 5.0, 10.0, 20.0)

private data class GoldBreakdownColors(
    val gold: Color,
    val wage: Color,
    val profit: Color,
    val tax: Color
)

@Composable
private fun rememberGoldBreakdownColors(): GoldBreakdownColors {
    val marketColors = LocalMarketColors.current
    val scheme = MaterialTheme.colorScheme
    return GoldBreakdownColors(
        gold = marketColors.gold,
        wage = scheme.primary,
        profit = marketColors.gain,
        tax = scheme.secondary
    )
}

/**
 * Purchase calculator for a piece of gold. The gold value comes from the market quote of the chosen
 * karat; wage, profit and tax are added on top, each shown with its unit, its colour and its share of
 * the total. The sheet is always composed by its caller and only its content is shown or hidden, so
 * what the buyer typed survives closing and reopening it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoldPurchaseCalculatorSheet(
    assets: List<MarketAsset>,
    isFa: Boolean,
    usePersianDigits: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    initialWageText: String = "",
    initialProfitText: String = "",
    initialTaxText: String = "",
    initialIs24K: Boolean = false,
    onSaveDefaults: (wage: String, profit: String, tax: String, is24K: Boolean) -> Unit = { _, _, _, _ -> }
) {
    val strings = GoldCalculatorStrings.forLanguage(isFa)
    val gram18Asset = assets.firstOrNull { it.id == GOLD_18K_ID }?.takeIf { it.priceToman > 0.0 }
    val gram24Asset = assets.firstOrNull { it.id == GOLD_24K_ID }?.takeIf { it.priceToman > 0.0 }

    var weightText by rememberSaveable { mutableStateOf("") }
    var is24K by rememberSaveable { mutableStateOf(initialIs24K) }
    var wageText by rememberSaveable { mutableStateOf(initialWageText) }
    var profitText by rememberSaveable { mutableStateOf(initialProfitText) }
    var taxText by rememberSaveable { mutableStateOf(initialTaxText) }
    var userModifiedDefaults by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(initialWageText, initialProfitText, initialTaxText, initialIs24K) {
        if (!userModifiedDefaults) {
            wageText = initialWageText
            profitText = initialProfitText
            taxText = initialTaxText
            is24K = initialIs24K
        }
    }

    val hasAnyInput = weightText.isNotBlank() || wageText.isNotBlank() ||
        profitText.isNotBlank() || taxText.isNotBlank() || is24K
    val karat = if (is24K) GoldKarat.K24 else GoldKarat.K18
    val basisAsset = if (is24K) gram24Asset else gram18Asset

    val weight = GoldPurchaseCalculator.parseDecimalInput(weightText)
    // A weight that parses but is out of range is an error too, not a silent blank result.
    val weightOk = weight != null && weight > 0.0 && weight <= GoldPurchaseCalculator.MAX_WEIGHT_GRAMS
    val weightInvalid = weightText.isNotBlank() && !weightOk
    val wage = optionalNumber(wageText)
    val profit = optionalNumber(profitText)
    val tax = optionalNumber(taxText)
    val percentsOk = wage != null && wage >= 0.0 && wage <= GoldPurchaseCalculator.MAX_WAGE_PER_GRAM_TOMAN &&
        profit != null && profit in 0.0..100.0 &&
        tax != null && tax in 0.0..100.0
    val fieldsInvalid = !percentsOk
    val quote: GoldPurchaseQuote? = if (weight != null && weightOk && percentsOk) {
        GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(
                weightGrams = weight,
                karat = karat,
                wagePerGramToman = wage ?: 0.0,
                profitPercent = profit ?: 0.0,
                taxPercent = tax ?: 0.0
            ),
            gram18Toman = gram18Asset?.priceToman,
            gram24Toman = gram24Asset?.priceToman
        )
    } else {
        null
    }
    val basisPriceMissing = weightOk && basisAsset == null
    val basisStale = basisAsset != null &&
        basisAsset.freshness != DataFreshness.LIVE && basisAsset.freshness != DataFreshness.DELAYED

    if (visible) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier.testTag("gold_calculator_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hasAnyInput) {
                            TextButton(
                                onClick = {
                                    weightText = ""
                                    wageText = ""
                                    profitText = ""
                                    taxText = ""
                                    is24K = false
                                    userModifiedDefaults = true
                                    onSaveDefaults("", "", "", false)
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("gold_calc_clear")
                            ) {
                                Text(
                                    text = strings.clearAction,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("gold_calc_close")
                        ) {
                            Text(text = strings.closeAction, maxLines = 1)
                        }
                    }
                }

                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text(strings.weightLabel) },
                    singleLine = true,
                    isError = weightInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_weight")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("gold_calc_presets")
                ) {
                    Text(
                        text = strings.presetsLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    QUICK_WEIGHTS_GRAMS.forEach { grams ->
                        val label = NumberFormatters.applyDigits(
                            NumberFormatters.formatConverterAmount(grams, false),
                            usePersianDigits
                        )
                        FilterChip(
                            selected = weight == grams,
                            onClick = { weightText = label },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.karatLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = !is24K,
                        onClick = {
                            is24K = false
                            userModifiedDefaults = true
                            onSaveDefaults(wageText, profitText, taxText, false)
                        },
                        label = { Text(strings.karat18) },
                        modifier = Modifier.testTag("gold_calc_karat_18")
                    )
                    FilterChip(
                        selected = is24K,
                        onClick = {
                            is24K = true
                            userModifiedDefaults = true
                            onSaveDefaults(wageText, profitText, taxText, true)
                        },
                        label = { Text(strings.karat24) },
                        modifier = Modifier.testTag("gold_calc_karat_24")
                    )
                }

                OutlinedTextField(
                    value = wageText,
                    onValueChange = {
                        wageText = it
                        userModifiedDefaults = true
                        onSaveDefaults(it, profitText, taxText, is24K)
                    },
                    label = { Text(strings.wageLabel) },
                    supportingText = {
                        Text(
                            text = strings.optionalHint,
                            textAlign = if (isFa) TextAlign.Right else TextAlign.Left,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    singleLine = true,
                    isError = wageText.isNotBlank() && (
                        wage == null || wage < 0.0 || wage > GoldPurchaseCalculator.MAX_WAGE_PER_GRAM_TOMAN
                        ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_wage")
                )
                OutlinedTextField(
                    value = profitText,
                    onValueChange = {
                        profitText = it
                        userModifiedDefaults = true
                        onSaveDefaults(wageText, it, taxText, is24K)
                    },
                    label = { Text(strings.profitLabel) },
                    singleLine = true,
                    isError = profitText.isNotBlank() && (profit == null || profit !in 0.0..100.0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_profit")
                )
                OutlinedTextField(
                    value = taxText,
                    onValueChange = {
                        taxText = it
                        userModifiedDefaults = true
                        onSaveDefaults(wageText, profitText, it, is24K)
                    },
                    label = { Text(strings.taxLabel) },
                    singleLine = true,
                    isError = taxText.isNotBlank() && (tax == null || tax !in 0.0..100.0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_tax")
                )

                val message = when {
                    weightInvalid -> strings.enterWeight
                    fieldsInvalid -> strings.invalidPercent
                    basisPriceMissing -> strings.noPrice
                    else -> null
                }
                if (message != null) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp).testTag("gold_calc_error")
                    )
                }

                if (quote != null && weight != null && basisAsset != null) {
                    ResultCard(
                        quote = quote,
                        weightGrams = weight,
                        karat = karat,
                        gramPriceToman = basisAsset.priceToman,
                        strings = strings,
                        usePersianDigits = usePersianDigits
                    )
                }

                if (quote != null && basisStale) {
                    Text(
                        text = strings.staleBasis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 4.dp).testTag("gold_calc_stale")
                    )
                }

                Text(
                    text = strings.disclaimer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ResultCard(
    quote: GoldPurchaseQuote,
    weightGrams: Double,
    karat: GoldKarat,
    gramPriceToman: Double,
    strings: GoldCalculatorStrings,
    usePersianDigits: Boolean
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val breakdownColors = rememberGoldBreakdownColors()
    var copied by remember(quote.totalToman) { mutableStateOf(false) }
    var copiedBreakdown by remember(quote) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }
    LaunchedEffect(copiedBreakdown) {
        if (copiedBreakdown) {
            delay(1_500L)
            copiedBreakdown = false
        }
    }
    val displayTotal = NumberFormatters.formatPrice(quote.totalToman, usePersianDigits)
    val copyTotalText = NumberFormatters.formatToman(quote.totalToman, false)
    val heroFontSize = when {
        displayTotal.length <= 12 -> 34.sp
        displayTotal.length <= 16 -> 27.sp
        else -> 22.sp
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth().testTag("gold_calc_result")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero: the number the buyer came for, with its unit underneath and copy actions.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.totalLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NumberDirection(usePersianDigits) {
                        Text(
                            text = displayTotal,
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = heroFontSize,
                                lineHeight = heroFontSize * 1.15f
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("gold_calc_total")
                        )
                    }
                    Text(
                        text = strings.tomanUnit,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val text = formatGoldPurchaseBreakdown(
                                quote = quote,
                                weightGrams = weightGrams,
                                karat = karat,
                                gramPriceToman = gramPriceToman,
                                strings = strings,
                                usePersianDigits = usePersianDigits
                            )
                            cm?.setPrimaryClip(ClipData.newPlainText(strings.copyBreakdownAction, text))
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copiedBreakdown = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gold_calc_copy_breakdown")
                    ) {
                        Icon(
                            imageVector = if (copiedBreakdown) Icons.Outlined.Check else Icons.Outlined.Description,
                            contentDescription = if (copiedBreakdown) strings.copiedMessage else strings.copyBreakdownAction,
                            tint = if (copiedBreakdown) breakdownColors.profit else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val text = "${strings.totalLabel}: $copyTotalText ${strings.tomanUnit}"
                            cm?.setPrimaryClip(ClipData.newPlainText(strings.totalLabel, text))
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copied = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gold_calc_copy")
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = if (copied) strings.copiedMessage else strings.copyAction,
                            tint = if (copied) breakdownColors.profit else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = strings.breakdownLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ShareBar(quote = quote, colors = breakdownColors)
            }

            AmountLine(strings.goldValueLabel, quote.goldValueToman, breakdownColors.gold, strings, usePersianDigits)
            AmountLine(strings.wageTotalLabel, quote.wageToman, breakdownColors.wage, strings, usePersianDigits)
            AmountLine(strings.profitTotalLabel, quote.profitToman, breakdownColors.profit, strings, usePersianDigits)
            AmountLine(strings.taxTotalLabel, quote.taxToman, breakdownColors.tax, strings, usePersianDigits)

            if (weightGrams > 0.0 && quote.totalToman.isFinite()) {
                AmountLine(
                    label = strings.perGramLabel,
                    amount = quote.totalToman / weightGrams,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    strings = strings,
                    usePersianDigits = usePersianDigits,
                    testTag = "gold_calc_per_gram"
                )
            }
        }
    }
}

/** Horizontal bar whose segments are the four parts of the total, so the split is visible at a glance. */
@Composable
private fun ShareBar(
    quote: GoldPurchaseQuote,
    colors: GoldBreakdownColors
) {
    val parts = listOf(
        quote.goldValueToman to colors.gold,
        quote.wageToman to colors.wage,
        quote.profitToman to colors.profit,
        quote.taxToman to colors.tax
    ).filter { it.first.isFinite() && it.first > 0.0 }
    val sum = parts.sumOf { it.first }
    if (parts.isEmpty() || !sum.isFinite() || sum <= 0.0) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .testTag("gold_calc_share_bar"),
    ) {
        parts.forEach { (value, color) ->
            val share = (value / sum).toFloat()
            if (share.isFinite() && share > 0f) {
                Box(
                    modifier = Modifier
                        .weight(share)
                        .height(10.dp)
                        .background(color)
                )
            }
        }
    }
}

/** Blank means 0 (the field is optional); unreadable text means the whole quote is withheld. */
private fun optionalNumber(text: String): Double? =
    if (text.isBlank()) 0.0 else GoldPurchaseCalculator.parseDecimalInput(text)

@Composable
private fun AmountLine(
    label: String,
    amount: Double,
    color: Color,
    strings: GoldCalculatorStrings,
    usePersianDigits: Boolean,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(color, CircleShape)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            NumberDirection(usePersianDigits) {
                Text(
                    text = NumberFormatters.formatPrice(amount, usePersianDigits),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
                )
            }
            Text(
                text = strings.tomanUnit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End
            )
        }
    }
}

/**
 * Formats a readable multi-line gold purchase invoice summary for clipboard copy.
 */
internal fun formatGoldPurchaseBreakdown(
    quote: GoldPurchaseQuote,
    weightGrams: Double,
    karat: GoldKarat,
    gramPriceToman: Double,
    strings: GoldCalculatorStrings,
    usePersianDigits: Boolean
): String {
    fun fmt(amount: Double): String = "${NumberFormatters.formatPrice(amount, usePersianDigits)} ${strings.tomanUnit}"
    val weightText = NumberFormatters.applyDigits(
        NumberFormatters.formatConverterAmount(weightGrams, false),
        usePersianDigits
    )
    val karatText = when (karat) {
        GoldKarat.K18 -> strings.karat18
        GoldKarat.K24 -> strings.karat24
    }
    return buildString {
        appendLine(strings.title)
        appendLine("${strings.weightLabel}: $weightText ($karatText)")
        appendLine("${strings.goldValueLabel}: ${fmt(quote.goldValueToman)} (${fmt(gramPriceToman)}/g)")
        if (quote.wageToman > 0.0) appendLine("${strings.wageTotalLabel}: ${fmt(quote.wageToman)}")
        if (quote.profitToman > 0.0) appendLine("${strings.profitTotalLabel}: ${fmt(quote.profitToman)}")
        if (quote.taxToman > 0.0) appendLine("${strings.taxTotalLabel}: ${fmt(quote.taxToman)}")
        if (weightGrams > 0.0 && quote.totalToman.isFinite()) {
            appendLine("${strings.perGramLabel}: ${fmt(quote.totalToman / weightGrams)}")
        }
        append("${strings.totalLabel}: ${fmt(quote.totalToman)}")
    }
}

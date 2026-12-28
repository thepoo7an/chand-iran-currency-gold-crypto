package ir.thepoo7an.chand.ui.components.converter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.GoldKarat
import ir.thepoo7an.chand.data.GoldPurchaseCalculator
import ir.thepoo7an.chand.data.GoldPurchaseInput
import ir.thepoo7an.chand.data.GoldPurchaseQuote
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.NumberDirection
import ir.thepoo7an.chand.ui.strings.GoldCalculatorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import kotlinx.coroutines.delay

private const val GOLD_18K_ID = "GOLD_18K"
private const val GOLD_24K_ID = "GOLD_24K"
private val GOLD_SEGMENT = Color(0xFFD4A017)
private val WAGE_SEGMENT = Color(0xFF4F7CAC)
private val PROFIT_SEGMENT = Color(0xFF2E9E6A)
private val TAX_SEGMENT = Color(0xFF9A8F80)
private val QUICK_WEIGHTS_GRAMS = listOf(1.0, 5.0, 10.0, 20.0)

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
    onDismiss: () -> Unit
) {
    val strings = GoldCalculatorStrings.forLanguage(isFa)
    val gram18Asset = assets.firstOrNull { it.id == GOLD_18K_ID }?.takeIf { it.priceToman > 0.0 }
    val gram24Asset = assets.firstOrNull { it.id == GOLD_24K_ID }?.takeIf { it.priceToman > 0.0 }

    var weightText by rememberSaveable { mutableStateOf("") }
    var is24K by rememberSaveable { mutableStateOf(false) }
    var wageText by rememberSaveable { mutableStateOf("") }
    var profitText by rememberSaveable { mutableStateOf("") }
    var taxText by rememberSaveable { mutableStateOf("") }
    val karat = if (is24K) GoldKarat.K24 else GoldKarat.K18
    val basisAsset = if (is24K) gram24Asset else gram18Asset

    val weight = GoldPurchaseCalculator.parseDecimalInput(weightText)
    // A weight that parses but is out of range is an error too, not a silent blank result.
    val weightOk = weight != null && weight > 0.0 && weight <= GoldPurchaseCalculator.MAX_WEIGHT_GRAMS
    val weightInvalid = weightText.isNotBlank() && !weightOk
    val wage = optionalNumber(wageText)
    val profit = optionalNumber(profitText)
    val tax = optionalNumber(taxText)
    val percentsOk = wage != null && wage >= 0.0 &&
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
                Text(
                    text = strings.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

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
                    modifier = Modifier.testTag("gold_calc_presets")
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
                            onClick = { weightText = grams.toInt().toString() },
                            label = { Text(label) }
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
                        onClick = { is24K = false },
                        label = { Text(strings.karat18) },
                        modifier = Modifier.testTag("gold_calc_karat_18")
                    )
                    FilterChip(
                        selected = is24K,
                        onClick = { is24K = true },
                        label = { Text(strings.karat24) },
                        modifier = Modifier.testTag("gold_calc_karat_24")
                    )
                }

                OutlinedTextField(
                    value = wageText,
                    onValueChange = { wageText = it },
                    label = { Text(strings.wageLabel) },
                    supportingText = { Text(strings.optionalHint) },
                    singleLine = true,
                    isError = wageText.isNotBlank() && (wage == null || wage < 0.0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_wage")
                )
                OutlinedTextField(
                    value = profitText,
                    onValueChange = { profitText = it },
                    label = { Text(strings.profitLabel) },
                    singleLine = true,
                    isError = profitText.isNotBlank() && (profit == null || profit !in 0.0..100.0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_profit")
                )
                OutlinedTextField(
                    value = taxText,
                    onValueChange = { taxText = it },
                    label = { Text(strings.taxLabel) },
                    singleLine = true,
                    isError = taxText.isNotBlank() && (tax == null || tax !in 0.0..100.0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_tax")
                )

                val message = when {
                    weightInvalid -> strings.enterWeight
                    fieldsInvalid && weightOk -> strings.invalidPercent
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

                if (quote != null && weight != null) {
                    ResultCard(
                        quote = quote,
                        weightGrams = weight,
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
    strings: GoldCalculatorStrings,
    usePersianDigits: Boolean
) {
    val context = LocalContext.current
    var copied by remember(quote.totalToman) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }
    val totalText = NumberFormatters.formatToman(quote.totalToman, usePersianDigits)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth().testTag("gold_calc_result")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero: the number the buyer came for, with its unit underneath and a copy action.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = strings.totalLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NumberDirection(usePersianDigits) {
                        Text(
                            text = NumberFormatters.formatPrice(quote.totalToman, usePersianDigits),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("gold_calc_total")
                        )
                    }
                    Text(
                        text = strings.tomanUnit,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = "${strings.totalLabel}: $totalText ${strings.tomanUnit}"
                        cm?.setPrimaryClip(ClipData.newPlainText(strings.totalLabel, text))
                        copied = true
                    },
                    modifier = Modifier.testTag("gold_calc_copy")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = if (copied) strings.copiedMessage else strings.copyAction,
                        tint = if (copied) PROFIT_SEGMENT else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ShareBar(quote = quote)

            AmountLine(strings.goldValueLabel, quote.goldValueToman, GOLD_SEGMENT, strings, usePersianDigits)
            AmountLine(strings.wageTotalLabel, quote.wageToman, WAGE_SEGMENT, strings, usePersianDigits)
            AmountLine(strings.profitTotalLabel, quote.profitToman, PROFIT_SEGMENT, strings, usePersianDigits)
            AmountLine(strings.taxTotalLabel, quote.taxToman, TAX_SEGMENT, strings, usePersianDigits)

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
private fun ShareBar(quote: GoldPurchaseQuote) {
    val parts = listOf(
        quote.goldValueToman to GOLD_SEGMENT,
        quote.wageToman to WAGE_SEGMENT,
        quote.profitToman to PROFIT_SEGMENT,
        quote.taxToman to TAX_SEGMENT
    ).filter { it.first > 0.0 }
    if (parts.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .testTag("gold_calc_share_bar"),
    ) {
        parts.forEach { (value, color) ->
            Box(
                modifier = Modifier
                    .weight(value.toFloat())
                    .height(10.dp)
                    .background(color)
            )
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

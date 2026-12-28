package ir.thepoo7an.chand.ui.components.converter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.GoldKarat
import ir.thepoo7an.chand.data.GoldPurchaseCalculator
import ir.thepoo7an.chand.data.GoldPurchaseInput
import ir.thepoo7an.chand.data.GoldPurchaseQuote
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.ui.components.NumberDirection
import ir.thepoo7an.chand.ui.strings.GoldCalculatorStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters

private const val GOLD_18K_ID = "GOLD_18K"
private const val GOLD_24K_ID = "GOLD_24K"

/**
 * Purchase calculator for a piece of gold: weight and karat give the gold value from the market quote,
 * then wage, profit and tax are added line by line. Every amount carries its unit (`تومان`) on its own
 * line under the number, so a bare `۲۵٫۶۴ میلیون` is never shown without saying what it measures.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoldPurchaseCalculatorSheet(
    assets: List<MarketAsset>,
    isFa: Boolean,
    usePersianDigits: Boolean,
    onDismiss: () -> Unit
) {
    val strings = GoldCalculatorStrings.forLanguage(isFa)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gram18 = assets.firstOrNull { it.id == GOLD_18K_ID }?.priceToman?.takeIf { it > 0.0 }
    val gram24 = assets.firstOrNull { it.id == GOLD_24K_ID }?.priceToman?.takeIf { it > 0.0 }

    var weightText by remember { mutableStateOf("") }
    var karat by remember { mutableStateOf(GoldKarat.K18) }
    var wageText by remember { mutableStateOf("") }
    var profitText by remember { mutableStateOf("") }
    var taxText by remember { mutableStateOf("") }

    val weight = GoldPurchaseCalculator.parseDecimalInput(weightText)
    val weightInvalid = weightText.isNotBlank() && weight == null
    val wage = optionalNumber(wageText)
    val profit = optionalNumber(profitText)
    val tax = optionalNumber(taxText)
    val quote: GoldPurchaseQuote? = if (weight != null && wage != null && profit != null && tax != null) {
        GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(
                weightGrams = weight,
                karat = karat,
                wagePerGramToman = wage,
                profitPercent = profit,
                taxPercent = tax
            ),
            gram18Toman = gram18,
            gram24Toman = gram24
        )
    } else {
        null
    }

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
                .padding(horizontal = 16.dp, vertical = 8.dp),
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = strings.karatLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilterChip(
                    selected = karat == GoldKarat.K18,
                    onClick = { karat = GoldKarat.K18 },
                    label = { Text(strings.karat18) },
                    modifier = Modifier.testTag("gold_calc_karat_18")
                )
                FilterChip(
                    selected = karat == GoldKarat.K24,
                    onClick = { karat = GoldKarat.K24 },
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
                isError = wageText.isNotBlank() && wage == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("gold_calc_wage")
            )
            OutlinedTextField(
                value = profitText,
                onValueChange = { profitText = it },
                label = { Text(strings.profitLabel) },
                singleLine = true,
                isError = profitText.isNotBlank() && profit == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("gold_calc_profit")
            )
            OutlinedTextField(
                value = taxText,
                onValueChange = { taxText = it },
                label = { Text(strings.taxLabel) },
                singleLine = true,
                isError = taxText.isNotBlank() && tax == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("gold_calc_tax")
            )

            val priceMissing = weight != null && when (karat) {
                GoldKarat.K18 -> gram18 == null
                GoldKarat.K24 -> gram24 == null
            }
            val message = when {
                weightInvalid -> strings.enterWeight
                priceMissing -> strings.noPrice
                else -> null
            }
            if (message != null) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (quote != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth().testTag("gold_calc_result")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AmountLine(strings.goldValueLabel, quote.goldValueToman, strings, usePersianDigits)
                        AmountLine(strings.wageTotalLabel, quote.wageToman, strings, usePersianDigits)
                        AmountLine(strings.profitTotalLabel, quote.profitToman, strings, usePersianDigits)
                        AmountLine(strings.taxTotalLabel, quote.taxToman, strings, usePersianDigits)
                        AmountLine(
                            label = strings.totalLabel,
                            amount = quote.totalToman,
                            strings = strings,
                            usePersianDigits = usePersianDigits,
                            emphasize = true,
                            testTag = "gold_calc_total"
                        )
                    }
                }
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

/** Blank means 0 (the field is optional); unreadable text means the whole quote is withheld. */
private fun optionalNumber(text: String): Double? =
    if (text.isBlank()) 0.0 else GoldPurchaseCalculator.parseDecimalInput(text)

@Composable
private fun AmountLine(
    label: String,
    amount: Double,
    strings: GoldCalculatorStrings,
    usePersianDigits: Boolean,
    emphasize: Boolean = false,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.Normal
        )
        Column(horizontalAlignment = Alignment.End) {
            NumberDirection(usePersianDigits) {
                Text(
                    text = NumberFormatters.formatPrice(amount, usePersianDigits),
                    style = if (emphasize) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold,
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

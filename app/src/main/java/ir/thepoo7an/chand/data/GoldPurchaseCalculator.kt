package ir.thepoo7an.chand.data

import kotlin.math.abs

/** Karat of the gold being bought. The price comes from the matching per-gram market quote. */
enum class GoldKarat { K18, K24 }

/**
 * What the buyer typed. Percentages are whole numbers (`5.0` means 5%).
 *
 * - [wagePerGramToman] (اجرت): a flat fee per gram of gold, added on top of the gold value.
 * - [profitPercent] (سود): applied to gold value plus wage.
 * - [taxPercent] (مالیات): applied to wage plus profit, which is where VAT falls on jewellery.
 *   It defaults to 0 in the UI because the rate depends on the product and must be entered by the user.
 */
data class GoldPurchaseInput(
    val weightGrams: Double,
    val karat: GoldKarat,
    val wagePerGramToman: Double = 0.0,
    val profitPercent: Double = 0.0,
    val taxPercent: Double = 0.0
)

/** Every line of the purchase breakdown, in Toman. [totalToman] is the amount the buyer pays. */
data class GoldPurchaseQuote(
    val goldValueToman: Double,
    val wageToman: Double,
    val profitToman: Double,
    val taxToman: Double,
    val totalToman: Double
)

/**
 * Pure purchase arithmetic for a piece of gold. Returns `null` instead of a number whenever the
 * result would be a guess: a missing or non-positive price for the chosen karat, a non-finite input,
 * or a negative value.
 */
object GoldPurchaseCalculator {

    /** Upper bound for the weight, so a fat-fingered entry is rejected instead of rendered. */
    const val MAX_WEIGHT_GRAMS: Double = 100_000.0

    /** Upper bound for wage per gram, preventing Double overflow on extreme input. */
    const val MAX_WAGE_PER_GRAM_TOMAN: Double = 1_000_000_000_000.0

    fun calculate(
        input: GoldPurchaseInput,
        gram18Toman: Double?,
        gram24Toman: Double?
    ): GoldPurchaseQuote? {
        if (!isValid(input)) return null
        val gramPrice = when (input.karat) {
            GoldKarat.K18 -> gram18Toman
            GoldKarat.K24 -> gram24Toman
        }?.takeIf { it.isFinite() && it > 0.0 } ?: return null

        val goldValue = input.weightGrams * gramPrice
        val wage = input.weightGrams * input.wagePerGramToman
        val profit = (goldValue + wage) * input.profitPercent / 100.0
        val tax = (wage + profit) * input.taxPercent / 100.0
        val total = goldValue + wage + profit + tax
        if (!goldValue.isFinite() || !wage.isFinite() || !profit.isFinite() ||
            !tax.isFinite() || !total.isFinite()
        ) {
            return null
        }
        return GoldPurchaseQuote(
            goldValueToman = goldValue,
            wageToman = wage,
            profitToman = profit,
            taxToman = tax,
            totalToman = total
        )
    }

    private fun isValid(input: GoldPurchaseInput): Boolean {
        val weightOk = input.weightGrams.isFinite() &&
            input.weightGrams > 0.0 && input.weightGrams <= MAX_WEIGHT_GRAMS
        val wageOk = input.wagePerGramToman.isFinite() &&
            input.wagePerGramToman >= 0.0 && input.wagePerGramToman <= MAX_WAGE_PER_GRAM_TOMAN
        val profitOk = input.profitPercent.isFinite() && input.profitPercent >= 0.0 &&
            input.profitPercent <= 100.0
        val taxOk = input.taxPercent.isFinite() && input.taxPercent >= 0.0 && input.taxPercent <= 100.0
        return weightOk && wageOk && profitOk && taxOk
    }

    /**
     * Reads a number typed on either keyboard. Persian and Arabic-Indic digits are mapped to ASCII,
     * `٫` and `.` are the decimal mark, and `,` / `٬` are grouping separators that are dropped.
     * Returns `null` for blank or unreadable text, and for a value that is not finite.
     */
    fun parseDecimalInput(raw: String): Double? {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            when {
                ch in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                ch in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                ch == '٫' || ch == '.' -> sb.append('.')
                ch == ',' || ch == '٬' || ch == ' ' || ch == '\u200c' -> Unit
                ch.isDigit() -> sb.append(ch)
                else -> return null
            }
        }
        if (sb.isEmpty()) return null
        val value = sb.toString().toDoubleOrNull() ?: return null
        return value.takeIf { it.isFinite() && abs(it) < Double.MAX_VALUE }
    }
}

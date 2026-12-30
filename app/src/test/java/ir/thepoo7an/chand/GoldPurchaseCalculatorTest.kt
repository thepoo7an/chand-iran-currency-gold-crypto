package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.GoldKarat
import ir.thepoo7an.chand.data.GoldPurchaseCalculator
import ir.thepoo7an.chand.data.GoldPurchaseInput
import ir.thepoo7an.chand.ui.components.converter.formatGoldPurchaseBreakdown
import ir.thepoo7an.chand.ui.strings.GoldCalculatorStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoldPurchaseCalculatorTest {

    private val gram18 = 100_000_000.0
    private val gram24 = 133_333_333.0

    @Test
    fun `breakdown adds wage, profit and tax on top of the gold value`() {
        val quote = GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(
                weightGrams = 10.0,
                karat = GoldKarat.K18,
                wagePerGramToman = 500_000.0,
                profitPercent = 5.0,
                taxPercent = 9.0
            ),
            gram18Toman = gram18,
            gram24Toman = gram24
        )!!
        assertEquals(1_000_000_000.0, quote.goldValueToman, 0.001)
        assertEquals(5_000_000.0, quote.wageToman, 0.001)
        // profit = (gold + wage) * 5% = 1,005,000,000 * 0.05
        assertEquals(50_250_000.0, quote.profitToman, 0.001)
        // tax = (wage + profit) * 9% = 55,250,000 * 0.09
        assertEquals(4_972_500.0, quote.taxToman, 0.001)
        assertEquals(1_060_222_500.0, quote.totalToman, 0.001)
    }

    @Test
    fun `zero wage profit and tax leave only the gold value`() {
        val quote = GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(weightGrams = 2.5, karat = GoldKarat.K18),
            gram18Toman = gram18,
            gram24Toman = gram24
        )!!
        assertEquals(250_000_000.0, quote.totalToman, 0.001)
        assertEquals(0.0, quote.wageToman, 0.0)
        assertEquals(0.0, quote.profitToman, 0.0)
        assertEquals(0.0, quote.taxToman, 0.0)
    }

    @Test
    fun `24 karat uses the 24 karat price, not the 18 karat one`() {
        val quote = GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(weightGrams = 1.0, karat = GoldKarat.K24),
            gram18Toman = gram18,
            gram24Toman = gram24
        )!!
        assertEquals(gram24, quote.goldValueToman, 0.001)
    }

    @Test
    fun `missing or non-positive price for the chosen karat gives no quote`() {
        val input = GoldPurchaseInput(weightGrams = 1.0, karat = GoldKarat.K24)
        assertNull(GoldPurchaseCalculator.calculate(input, gram18Toman = gram18, gram24Toman = null))
        assertNull(GoldPurchaseCalculator.calculate(input, gram18Toman = gram18, gram24Toman = 0.0))
        assertNull(GoldPurchaseCalculator.calculate(input, gram18Toman = gram18, gram24Toman = Double.NaN))
    }

    @Test
    fun `invalid inputs give no quote`() {
        fun quoteOf(input: GoldPurchaseInput) =
            GoldPurchaseCalculator.calculate(input, gram18Toman = gram18, gram24Toman = gram24)

        assertNull(quoteOf(GoldPurchaseInput(0.0, GoldKarat.K18)))
        assertNull(quoteOf(GoldPurchaseInput(-1.0, GoldKarat.K18)))
        assertNull(quoteOf(GoldPurchaseInput(Double.NaN, GoldKarat.K18)))
        assertNull(quoteOf(GoldPurchaseInput(GoldPurchaseCalculator.MAX_WEIGHT_GRAMS + 1, GoldKarat.K18)))
        assertNull(quoteOf(GoldPurchaseInput(1.0, GoldKarat.K18, wagePerGramToman = -1.0)))
        assertNull(quoteOf(GoldPurchaseInput(1.0, GoldKarat.K18, wagePerGramToman = GoldPurchaseCalculator.MAX_WAGE_PER_GRAM_TOMAN + 1.0)))
        assertNull(GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(GoldPurchaseCalculator.MAX_WEIGHT_GRAMS, GoldKarat.K18),
            gram18Toman = Double.MAX_VALUE,
            gram24Toman = gram24
        ))
        assertNull(quoteOf(GoldPurchaseInput(1.0, GoldKarat.K18, profitPercent = -1.0)))
        assertNull(quoteOf(GoldPurchaseInput(1.0, GoldKarat.K18, profitPercent = 101.0)))
        assertNull(quoteOf(GoldPurchaseInput(1.0, GoldKarat.K18, taxPercent = Double.POSITIVE_INFINITY)))
    }

    @Test
    fun `parses Latin and Persian typed numbers`() {
        assertEquals(10.5, GoldPurchaseCalculator.parseDecimalInput("10.5")!!, 0.0)
        assertEquals(10.5, GoldPurchaseCalculator.parseDecimalInput("۱۰٫۵")!!, 0.0)
        assertEquals(10.5, GoldPurchaseCalculator.parseDecimalInput("١٠٫٥")!!, 0.0)
        assertEquals(1_000_000.0, GoldPurchaseCalculator.parseDecimalInput("1,000,000")!!, 0.0)
        assertEquals(1_000_000.0, GoldPurchaseCalculator.parseDecimalInput("۱٬۰۰۰٬۰۰۰")!!, 0.0)
    }

    @Test
    fun `blank or unreadable input is not a number`() {
        assertNull(GoldPurchaseCalculator.parseDecimalInput(""))
        assertNull(GoldPurchaseCalculator.parseDecimalInput("   "))
        assertNull(GoldPurchaseCalculator.parseDecimalInput("abc"))
        assertNull(GoldPurchaseCalculator.parseDecimalInput("1.2.3"))
        assertNull(GoldPurchaseCalculator.parseDecimalInput("-5"))
    }

    @Test
    fun `Persian strings use Persian digits only`() {
        val fa = GoldCalculatorStrings.FA
        val visible = listOf(
            fa.enterWeight, fa.noPrice, fa.invalidPercent, fa.staleBasis,
            fa.karat18, fa.karat24, fa.disclaimer, fa.perGramLabel,
            fa.copyBreakdownAction
        )
        visible.forEach { text ->
            assertEquals("no Latin digit in: $text", false, text.any { it in '0'..'9' })
        }
    }

    @Test
    fun `breakdown copy text includes active lines and omits zero optional fees`() {
        val input = GoldPurchaseInput(
            weightGrams = 10.0,
            karat = GoldKarat.K18,
            wagePerGramToman = 500_000.0,
            profitPercent = 5.0,
            taxPercent = 9.0
        )
        val quote = GoldPurchaseCalculator.calculate(input, gram18, gram24)!!
        val faText = formatGoldPurchaseBreakdown(
            quote = quote,
            weightGrams = 10.0,
            karat = GoldKarat.K18,
            gramPriceToman = gram18,
            strings = GoldCalculatorStrings.FA,
            usePersianDigits = true
        )
        assertTrue(faText.contains(GoldCalculatorStrings.FA.title))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.karat18))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.wageTotalLabel))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.profitTotalLabel))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.taxTotalLabel))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.perGramLabel))
        assertTrue(faText.contains(GoldCalculatorStrings.FA.totalLabel))

        val bareQuote = GoldPurchaseCalculator.calculate(
            GoldPurchaseInput(weightGrams = 2.0, karat = GoldKarat.K24),
            gram18,
            gram24
        )!!
        val enBare = formatGoldPurchaseBreakdown(
            quote = bareQuote,
            weightGrams = 2.0,
            karat = GoldKarat.K24,
            gramPriceToman = gram24,
            strings = GoldCalculatorStrings.EN,
            usePersianDigits = false
        )
        assertTrue(enBare.contains(GoldCalculatorStrings.EN.karat24))
        assertFalse(enBare.contains("${GoldCalculatorStrings.EN.wageTotalLabel}:"))
        assertFalse(enBare.contains("${GoldCalculatorStrings.EN.profitTotalLabel}:"))
        assertFalse(enBare.contains("${GoldCalculatorStrings.EN.taxTotalLabel}:"))
    }
}

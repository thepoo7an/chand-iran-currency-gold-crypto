package ir.thepoo7an.chand

import ir.thepoo7an.chand.ui.strings.ProviderLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Provider rows must never truncate: the long attribution forms get short, deterministic labels in
 * both languages, and unknown providers are never renamed. A median is called a median (`میانه`),
 * never an average (`میانگین`).
 */
class ProviderLabelsTest {

    @Test
    fun `the calculated median attribution becomes a short label`() {
        assertEquals("Median", ProviderLabels.short("Calculated Median (Wallex+Bitpin+Nobitex)", isFa = false))
        assertEquals("میانه", ProviderLabels.short("Calculated Median (Wallex+Bitpin+Nobitex)", isFa = true))
        assertEquals("Median", ProviderLabels.short("Calculated Median", isFa = false))
    }

    @Test
    fun `a median is never labelled as an average in Persian`() {
        listOf(
            "Calculated Median",
            "Calculated Median (Wallex + Nobitex)",
            "Calculated Median (Bitpin+Wallex)"
        ).forEach { raw ->
            assertFalse(ProviderLabels.short(raw, isFa = true).contains("میانگین"))
            assertFalse(ProviderLabels.usdSourceShort(raw, isFa = true).contains("میانگین"))
        }
        assertEquals("میانه", ProviderLabels.usdSourceShort("Calculated Avg (Wallex+Bitpin)", isFa = true))
    }

    @Test
    fun `every short label fits a 320dp row`() {
        val long = listOf(
            "Calculated Median (Wallex+Bitpin+Nobitex)",
            "Free Market (USDT 24/7)",
            "PAXG (Wallex) + USD",
            "Device"
        )
        long.forEach { raw ->
            listOf(false, true).forEach { isFa ->
                val short = ProviderLabels.short(raw, isFa)
                assertTrue(
                    "\"$short\" (from \"$raw\") must stay short enough for a 320dp row",
                    short.length <= 20
                )
            }
        }
    }

    @Test
    fun `a dynamically composed calculated median is classified by rule`() {
        // The network layer appends whatever providers answered, so the alias table alone cannot
        // cover the string; the rule keeps the label fixed for the whole class.
        assertEquals("Median", ProviderLabels.short("Calculated Median (Wallex + Nobitex)", false))
        assertEquals("میانه", ProviderLabels.short("Calculated Median (Wallex + Nobitex)", true))
        assertTrue(ProviderLabels.isCalculatedMedian("Calculated Median (Wallex)"))
        assertTrue(!ProviderLabels.isCalculatedMedian("Wallex"))
    }

    @Test
    fun `a provider we do not know is passed through trimmed`() {
        assertEquals("Wallex", ProviderLabels.short("  Wallex  ", isFa = false))
        assertEquals("", ProviderLabels.short("   ", isFa = false))
    }

    @Test
    fun `this device's recorded samples have their own short label`() {
        assertEquals("This device", ProviderLabels.short("Device", isFa = false))
        assertEquals("ثبت‌شده در دستگاه", ProviderLabels.short("Device", isFa = true))
    }

    @Test
    fun `a long summary is shortened segment by segment and keeps its order`() {
        val summary = "Calculated Median (Wallex+Bitpin) • Nobitex • Wallex"

        assertEquals(
            "Median • Nobitex • Wallex",
            ProviderLabels.shortSummary(summary, isFa = false)
        )
        assertEquals(
            "میانه • Nobitex • Wallex",
            ProviderLabels.shortSummary(summary, isFa = true)
        )
    }
}

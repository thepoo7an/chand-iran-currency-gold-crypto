package ir.thepoo7an.chand.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The converter keypad's editing rules, moved out of MarketViewModel.onKeypadPress unchanged. */
class ConverterKeypadTest {

    @Test
    fun `a digit replaces a lone zero and is appended otherwise`() {
        assertEquals("7", ConverterKeypad.apply("0", "7"))
        assertEquals("7", ConverterKeypad.apply("", "7"))
        assertEquals("127", ConverterKeypad.apply("12", "7"))
    }

    @Test
    fun `C clears to zero and backspace never leaves an empty amount`() {
        assertEquals("0", ConverterKeypad.apply("1234", "C"))
        assertEquals("123", ConverterKeypad.apply("1234", "BACKSPACE"))
        assertEquals("0", ConverterKeypad.apply("4", "BACKSPACE"))
        assertEquals("0", ConverterKeypad.apply("", "BACKSPACE"))
    }

    @Test
    fun `one decimal point at most, and only while the amount is short enough`() {
        assertEquals("12.", ConverterKeypad.apply("12", "."))
        assertEquals("0.", ConverterKeypad.apply("", "."))
        assertNull("a second point changes nothing", ConverterKeypad.apply("1.5", "."))
        assertNull("no point at 15 characters", ConverterKeypad.apply("1".repeat(15), "."))
        assertEquals("1".repeat(14) + ".", ConverterKeypad.apply("1".repeat(14), "."))
    }

    @Test
    fun `triple zero is a no-op on zero and respects the 16 character limit`() {
        assertEquals("0", ConverterKeypad.apply("0", "000"))
        assertEquals("0", ConverterKeypad.apply("", "000"))
        assertEquals("5000", ConverterKeypad.apply("5", "000"))
        assertEquals("1".repeat(13) + "000", ConverterKeypad.apply("1".repeat(13), "000"))
        assertNull(ConverterKeypad.apply("1".repeat(14), "000"))
    }

    @Test
    fun `digits stop at 16 characters and unknown keys change nothing`() {
        assertNull(ConverterKeypad.apply("1".repeat(16), "2"))
        assertEquals("1".repeat(16), ConverterKeypad.apply("1".repeat(15), "1"))
        assertNull(ConverterKeypad.apply("12", "x"))
        assertNull(ConverterKeypad.apply("12", "12"))
        assertNull(ConverterKeypad.apply("12", ""))
    }
}

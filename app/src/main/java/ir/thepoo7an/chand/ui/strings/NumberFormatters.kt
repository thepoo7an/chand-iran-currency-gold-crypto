package ir.thepoo7an.chand.ui.strings

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.network.ProviderParsing
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

object NumberFormatters {
    private val usSymbols = DecimalFormatSymbols(Locale.US)

    /**
     * Persian digits with the separators Persian typography actually uses: `٬` (U+066C) between
     * thousands and `٫` (U+066B) before the decimals. `۲۹۲,۸۹۰` mixes Persian digits with a Latin
     * comma, which is the same inconsistency as writing `M` after Persian digits.
     */
    private val faSymbols = DecimalFormatSymbols(Locale.US).apply {
        zeroDigit = '۰'
        groupingSeparator = '٬'
        decimalSeparator = '٫'
    }

    private class Formats(symbols: DecimalFormatSymbols) {
        val integer = DecimalFormat("#,##0", symbols)
        val two = DecimalFormat("#,##0.##", symbols)
        val four = DecimalFormat("#,##0.####", symbols)
        val eight = DecimalFormat("#,##0.########", symbols)
    }

    private val usFormats = Formats(usSymbols)
    private val faFormats = Formats(faSymbols)

    private fun formats(usePersianDigits: Boolean): Formats =
        if (usePersianDigits) faFormats else usFormats

    private fun zero(usePersianDigits: Boolean): String = if (usePersianDigits) "۰" else "0"

    /** Longest price text the widget hero renders before it starts rounding the decimals away. */
    private const val WIDGET_MAX_PRICE_CHARS = 9

    /**
     * The compact scale marker: a letter in English (`K`, `M`, `B`) and the word itself in Persian
     * (`هزار`, `میلیون`, `میلیارد`). A Latin letter after Persian digits reads as a half-converted
     * number, so the persianised formatting never emits one.
     */
    private fun scaleSuffix(usePersianDigits: Boolean, letter: String, word: String): String =
        if (usePersianDigits) " $word" else letter

    fun toPersianDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    '0' -> '۰'
                    '1' -> '۱'
                    '2' -> '۲'
                    '3' -> '۳'
                    '4' -> '۴'
                    '5' -> '۵'
                    '6' -> '۶'
                    '7' -> '۷'
                    '8' -> '۸'
                    '9' -> '۹'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun applyDigits(text: String, usePersianDigits: Boolean): String =
        if (usePersianDigits) toPersianDigits(text) else text

    fun formatToman(amount: Double, usePersianDigits: Boolean): String {
        if (!amount.isFinite()) return zero(usePersianDigits)
        val f = formats(usePersianDigits)
        return when {
            abs(amount) >= 100.0 -> f.integer.format(amount)
            abs(amount) >= 1.0 -> f.two.format(amount)
            else -> f.four.format(amount)
        }
    }

    /**
     * High-precision formatter for Converter outputs (supports small fractional crypto units
     * like Toman -> 0.00001425 BTC while keeping clean grouping for large values).
     */
    fun formatConverterAmount(amount: Double, usePersianDigits: Boolean): String {
        val absAmt = abs(amount)
        // At 1M and above the converter obeys the shared price policy; below it keeps the extra
        // precision the converter really needs (0.00001425 BTC is not a rounding error).
        if (amount.isFinite() && absAmt >= 1_000_000.0) return formatPrice(amount, usePersianDigits)
        if (!amount.isFinite()) return zero(usePersianDigits)
        val f = formats(usePersianDigits)
        return when {
            absAmt == 0.0 -> zero(usePersianDigits)
            absAmt >= 100.0 -> f.integer.format(amount)
            absAmt >= 1.0 -> f.two.format(amount)
            absAmt >= 0.01 -> f.four.format(amount)
            else -> f.eight.format(amount)
        }
    }

    /**
     * The single number-formatting policy for **every price surface**: asset cards, list rows,
     * sparkline/chart axis labels, widgets and the converter.
     *
     * - below 1M: the full integer with thousands separators (`292,890`)
     * - 1M and above: compact with at most two decimals (`12.9M`, `255.56M`, `61.25B`)
     *
     * The old card formatter only compacted at 100M, which is why `$292,890` and `255.56M` could sit
     * next to each other on the same screen.
     */
    fun formatPrice(amount: Double, usePersianDigits: Boolean): String {
        if (!amount.isFinite()) return zero(usePersianDigits)
        val f = formats(usePersianDigits)
        val absAmt = abs(amount)
        return when {
            absAmt >= 1_000_000_000.0 ->
                f.two.format(amount / 1_000_000_000.0) + scaleSuffix(usePersianDigits, "B", "میلیارد")
            absAmt >= 1_000_000.0 ->
                f.two.format(amount / 1_000_000.0) + scaleSuffix(usePersianDigits, "M", "میلیون")
            absAmt >= 100.0 -> f.integer.format(amount)
            absAmt >= 1.0 -> f.two.format(amount)
            else -> f.four.format(amount)
        }
    }

    /** Backwards-compatible alias: cards and axis labels share [formatPrice] by definition. */
    fun formatCardPrice(amount: Double, usePersianDigits: Boolean): String =
        formatPrice(amount, usePersianDigits)

    /**
     * The widget hero: `۶۱٫۲۵ میلیارد` is roughly twice the characters of `61.25B`, and a 1x1 cell
     * cannot show it at a readable size - the price auto-sizes down to the status line's size. Past
     * [WIDGET_MAX_PRICE_CHARS] the decimals are dropped instead, so the *word* is what survives:
     * `۶۱ میلیارد` rather than a 6sp `۶۱٫۲۵ میلیارد`. English is unaffected (`61.25B` is short).
     */
    fun formatWidgetPrice(amount: Double, usePersianDigits: Boolean): String {
        val full = formatPrice(amount, usePersianDigits)
        if (full.length <= WIDGET_MAX_PRICE_CHARS) return full
        val absAmt = abs(amount)
        val f = formats(usePersianDigits)
        return when {
            absAmt >= 1_000_000_000.0 ->
                f.integer.format(amount / 1_000_000_000.0) + scaleSuffix(usePersianDigits, "B", "میلیارد")
            absAmt >= 1_000_000.0 ->
                f.integer.format(amount / 1_000_000.0) + scaleSuffix(usePersianDigits, "M", "میلیون")
            else -> full
        }
    }

    /**
     * Compact magnitude without digit conversion, for deltas and axis ticks: `950`, `322.3K`,
     * `12.9M`. Shares the >=1M compaction rule with [formatPrice] so a delta and a price can never
     * disagree about scale.
     */
    fun formatCompactMagnitude(amount: Double, usePersianDigits: Boolean = false): String {
        if (!amount.isFinite()) return zero(usePersianDigits)
        val f = formats(usePersianDigits)
        val absAmt = abs(amount)
        return when {
            absAmt >= 1_000_000_000.0 ->
                f.two.format(amount / 1_000_000_000.0) + scaleSuffix(usePersianDigits, "B", "میلیارد")
            absAmt >= 1_000_000.0 ->
                f.two.format(amount / 1_000_000.0) + scaleSuffix(usePersianDigits, "M", "میلیون")
            absAmt >= 1_000.0 ->
                f.two.format(amount / 1_000.0) + scaleSuffix(usePersianDigits, "K", "هزار")
            absAmt >= 1.0 -> f.integer.format(amount)
            absAmt > 0.0 -> f.four.format(amount)
            else -> zero(usePersianDigits)
        }
    }

    /**
     * Delta chip text: the absolute move **and** its percentage, e.g. `↑322.3K • +1.2%`.
     *
     * The absolute part uses the shared compact scale ([formatCompactMagnitude]) so a delta can never
     * be invisible next to a 25.8M price, and the percentage is always signed.
     */
    fun formatDeltaWithArrow(
        changeToman: Double,
        changePct: Double,
        usePersianDigits: Boolean
    ): String {
        val arrow = when {
            changeToman > 0.001 || changePct > 0.005 -> "↑"
            changeToman < -0.001 || changePct < -0.005 -> "↓"
            else -> "• "
        }
        val magnitude = if (abs(changeToman) >= 1.0 && changeToman.isFinite()) {
            formatCompactMagnitude(abs(changeToman), usePersianDigits)
        } else {
            ""
        }
        val percent = formatSignedPercent(changePct, usePersianDigits = usePersianDigits)
        val body = when {
            magnitude.isNotEmpty() -> "$magnitude • $percent"
            else -> percent
        }
        return "$arrow$body"
    }

    /**
     * Signed percentage with one decimal by default: `+1.2%`, `-0.7%`, `0.0%` - and `+۱٫۲٪` when the
     * digits are Persian, because a Latin `%` and a Latin decimal point inside a Persian line are the
     * same inconsistency as a Latin `M` after Persian digits.
     */
    fun formatSignedPercent(change: Double, decimals: Int = 1, usePersianDigits: Boolean = false): String {
        val body = String.format(Locale.US, "%.${decimals}f", if (change.isFinite()) abs(change) else 0.0)
        val sign = when {
            !change.isFinite() -> ""
            change > 0.005 -> "+"
            change < -0.005 -> "-"
            else -> ""
        }
        return if (usePersianDigits) {
            "$sign${toPersianDigits(body).replace('.', '٫')}٪"
        } else {
            "$sign$body%"
        }
    }

    fun formatUsd(amount: Double, usePersianDigits: Boolean): String {
        val f = formats(usePersianDigits)
        val formatted = when {
            !amount.isFinite() -> zero(usePersianDigits)
            abs(amount) >= 100.0 -> f.integer.format(amount)
            abs(amount) >= 1.0 -> f.two.format(amount)
            else -> f.four.format(amount)
        }
        return "$$formatted"
    }

    fun formatUsdDeltaWithArrow(
        changeUsd: Double?,
        changePct: Double,
        usePersianDigits: Boolean
    ): String {
        val arrow = when {
            (changeUsd != null && changeUsd > 0.0001) || changePct > 0.005 -> "↑"
            (changeUsd != null && changeUsd < -0.0001) || changePct < -0.005 -> "↓"
            else -> "• "
        }
        // Oil is quoted in USD per barrel, so its absolute part stays in dollars — but it carries the
        // percentage too, exactly like the Toman chips.
        val magnitude = if (changeUsd != null && changeUsd.isFinite() && abs(changeUsd) >= 0.01) {
            "$" + formats(usePersianDigits).two.format(abs(changeUsd))
        } else {
            ""
        }
        val percent = formatSignedPercent(changePct, usePersianDigits = usePersianDigits)
        val body = if (magnitude.isNotEmpty()) "$magnitude • $percent" else percent
        return "$arrow$body"
    }

    fun formatPercent(change: Double, usePersianDigits: Boolean): String =
        formatSignedPercent(change, decimals = 2, usePersianDigits = usePersianDigits)

    fun formatTime(millis: Long, usePersianDigits: Boolean): String {
        if (millis <= 0L) return ""
        return applyDigits(tehranDateFormat("HH:mm").format(Date(millis)), usePersianDigits)
    }

    fun formatJalaliDateTime(millis: Long, usePersianDigits: Boolean): String {
        if (millis <= 0L) return ""
        val cal = tehranCalendar(millis)
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val timeFmt = tehranDateFormat("h:mm a").format(Date(millis))
        val dateStr = "$jm/$jd/$jy, $timeFmt"
        return applyDigits(dateStr, usePersianDigits)
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
            ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + (days / 31) else 7 + ((days - 186) / 30)
        val jd = 1 + if (days < 186) (days % 31) else ((days - 186) % 30)
        return Triple(jy, jm, jd)
    }

    fun formatChartJalaliDate(
        timestampSec: Long,
        usePersianDigits: Boolean,
        includeTime: Boolean,
        includeYear: Boolean
    ): String {
        if (timestampSec <= 0L) return ""
        val millis = timestampSec * 1000L
        val cal = tehranCalendar(millis)
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val datePart = if (includeYear) "$jm/$jd/$jy" else "$jm/$jd"
        val out = if (includeTime) {
            val timeStr = tehranDateFormat("HH:mm").format(Date(millis))
            if (includeYear) "$datePart $timeStr" else timeStr
        } else {
            datePart
        }
        return applyDigits(out, usePersianDigits)
    }

    private val jalaliMonthNames = arrayOf(
        "فروردین",
        "اردیبهشت",
        "خرداد",
        "تیر",
        "مرداد",
        "شهریور",
        "مهر",
        "آبان",
        "آذر",
        "دی",
        "بهمن",
        "اسفند"
    )

    private fun persianMonthName(monthOneBased: Int): String =
        jalaliMonthNames.getOrElse(monthOneBased - 1) { "" }

    private fun persianWeekdayName(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.SATURDAY -> "شنبه"
        Calendar.SUNDAY -> "یکشنبه"
        Calendar.MONDAY -> "دوشنبه"
        Calendar.TUESDAY -> "سه‌شنبه"
        Calendar.WEDNESDAY -> "چهارشنبه"
        Calendar.THURSDAY -> "پنج‌شنبه"
        Calendar.FRIDAY -> "جمعه"
        else -> ""
    }

    /**
     * The market header names the day on Iran's wall clock, not the device's: the prices are Tehran
     * market prices, so a phone set to another zone must still flip the date at Tehran midnight.
     * Iran has had no daylight saving since 2022, so this is the fixed UTC+03:30 offset
     * ([ProviderParsing.TEHRAN_FIXED_OFFSET]).
     */
    private val tehranTimeZone: TimeZone = TimeZone.getTimeZone(ProviderParsing.TEHRAN_FIXED_OFFSET)

    private fun tehranCalendar(millis: Long): Calendar =
        Calendar.getInstance(tehranTimeZone, Locale.US).apply { timeInMillis = millis }

    private fun tehranDateFormat(pattern: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = tehranTimeZone }

    /**
     * Primary daily calendar date for the top market header, e.g. `"۱۴ آذر"` in Persian
     * or `"Dec 5"` in English.
     */
    fun formatDailyHeaderDate(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val safeMillis = if (millis > 0L) millis else System.currentTimeMillis()
        val raw = if (language == AppLanguage.FA) {
            val cal = tehranCalendar(safeMillis)
            val gy = cal.get(Calendar.YEAR)
            val gm = cal.get(Calendar.MONTH) + 1
            val gd = cal.get(Calendar.DAY_OF_MONTH)
            val (_, jm, jd) = gregorianToJalali(gy, gm, gd)
            "$jd ${persianMonthName(jm)}"
        } else {
            tehranDateFormat("MMM d").format(Date(safeMillis))
        }
        return applyDigits(raw, usePersianDigits)
    }

    /**
     * Secondary weekday + year subtitle shown beneath the daily date in the market header,
     * e.g. `"شنبه، ۱۴۰۵"` in Persian or `"Saturday, 2026"` in English.
     */
    fun formatDailyHeaderSubtitle(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val safeMillis = if (millis > 0L) millis else System.currentTimeMillis()
        val raw = if (language == AppLanguage.FA) {
            val cal = tehranCalendar(safeMillis)
            val gy = cal.get(Calendar.YEAR)
            val gm = cal.get(Calendar.MONTH) + 1
            val gd = cal.get(Calendar.DAY_OF_MONTH)
            val (jy, _, _) = gregorianToJalali(gy, gm, gd)
            val weekday = persianWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
            if (weekday.isNotEmpty()) "$weekday، $jy" else jy.toString()
        } else {
            tehranDateFormat("EEEE, yyyy").format(Date(safeMillis))
        }
        return applyDigits(raw, usePersianDigits)
    }

    private val jalaliMonthNamesEn = arrayOf(
        "Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar",
        "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"
    )

    /**
     * Full Jalali date on Tehran's wall clock for the shared price card: `"یکشنبه ۱۵ آذر ۱۴۰۵"` in
     * Persian, `"Sunday, 15 Azar 1405 (Dec 6, 2026)"` in English.
     */
    fun formatShareCardDate(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val cal = tehranCalendar(millis)
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val raw = if (language == AppLanguage.FA) {
            val weekday = persianWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
            listOf(weekday, "$jd ${persianMonthName(jm)} $jy").filter { it.isNotEmpty() }.joinToString(" ")
        } else {
            val weekday = tehranDateFormat("EEEE").format(Date(millis))
            val month = jalaliMonthNamesEn.getOrElse(jm - 1) { "" }
            "$weekday, $jd $month $jy (${tehranDateFormat("MMM d, yyyy").format(Date(millis))})"
        }
        return applyDigits(raw, usePersianDigits)
    }

    /** Short Jalali day and month on Tehran's wall clock: `"۱۴ آذر"` / `"14 Azar"`. */
    fun formatShareCardDayMonth(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val cal = tehranCalendar(millis)
        val (_, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val month = if (language == AppLanguage.FA) persianMonthName(jm) else jalaliMonthNamesEn.getOrElse(jm - 1) { "" }
        return applyDigits("$jd $month", usePersianDigits)
    }

    /** True when both instants fall on the same calendar day in Tehran. */
    fun isSameTehranDay(a: Long, b: Long): Boolean {
        val ca = tehranCalendar(a)
        val cb = tehranCalendar(b)
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Human-friendly label for converter preset chips, especially Toman magnitudes.
     */
    fun formatCompactPresetLabel(
        rawPreset: String,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val value = rawPreset.toDoubleOrNull() ?: return applyDigits(rawPreset, usePersianDigits)
        // The preset chips are Persian text by definition, so the separators follow the digits: a
        // Persian label with a Latin comma (`۲۵,۰۰۰`) is the same half-converted look as `۲۵M`.
        val fa = language == AppLanguage.FA
        val f = formats(fa || usePersianDigits)
        return when {
            value >= 1_000_000_000.0 -> f.two.format(value / 1_000_000_000.0) + if (fa) " میلیارد" else "B"
            value >= 1_000_000.0 -> f.two.format(value / 1_000_000.0) + if (fa) " میلیون" else "M"
            value >= 10_000.0 -> f.two.format(value / 1_000.0) + if (fa) " هزار" else "K"
            else -> f.integer.format(value)
        }
    }
}

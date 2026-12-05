package ir.thepoo7an.chand.ui.strings

import java.util.Calendar
import java.util.TimeZone

/**
 * Date and time of a chart point, always on the Tehran clock and the Jalali calendar, whatever the device's
 * own time zone is: `۱۴ آذر ۱۴۰۵، ۱۱:۰۵` in Persian, `14 Azar 1405, 11:05` in English, with Persian digits
 * when the user chose them. The zone is the fixed UTC+03:30 the TGJU parser uses (Iran has had no daylight
 * saving time since 2022, and older Android tz data would add a wrong summer hour).
 */
object ChartDateFormat {

    private val TEHRAN: TimeZone = TimeZone.getTimeZone("GMT+03:30")

    private val MONTHS_FA = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )
    private val MONTHS_EN = arrayOf(
        "Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar",
        "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"
    )

    /** Jalali (year, month 1..12, day) and Tehran (hour, minute, second) of [timestampSec]. */
    data class Parts(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int)

    fun parts(timestampSec: Long): Parts {
        val cal = Calendar.getInstance(TEHRAN).apply { timeInMillis = timestampSec * 1000L }
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        return Parts(jy, jm, jd, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND))
    }

    /**
     * Full label of a scrubbed point: day, month name, year and - unless [includeTime] is false (a daily
     * close, whose clock time is only a stamping convention) - the Tehran time.
     */
    fun formatPoint(
        timestampSec: Long,
        isFa: Boolean,
        usePersianDigits: Boolean,
        includeTime: Boolean,
        includeYear: Boolean = true
    ): String {
        if (timestampSec <= 0L) return ""
        val p = parts(timestampSec)
        val month = (if (isFa) MONTHS_FA else MONTHS_EN).getOrElse(p.month - 1) { "" }
        val date = if (includeYear) "${p.day} $month ${p.year}" else "${p.day} $month"
        val text = if (includeTime) {
            val time = "%02d:%02d".format(java.util.Locale.US, p.hour, p.minute)
            if (isFa) "$date، $time" else "$date, $time"
        } else {
            date
        }
        return NumberFormatters.applyDigits(text, usePersianDigits)
    }

    /** Short axis label: the Tehran time for intraday points, the Jalali day and month otherwise. */
    fun formatAxis(
        timestampSec: Long,
        isFa: Boolean,
        usePersianDigits: Boolean,
        timeOnly: Boolean,
        includeYear: Boolean = false
    ): String {
        if (timestampSec <= 0L) return ""
        if (!timeOnly) return formatPoint(timestampSec, isFa, usePersianDigits, includeTime = false, includeYear = includeYear)
        val p = parts(timestampSec)
        return NumberFormatters.applyDigits("%02d:%02d".format(java.util.Locale.US, p.hour, p.minute), usePersianDigits)
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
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
}

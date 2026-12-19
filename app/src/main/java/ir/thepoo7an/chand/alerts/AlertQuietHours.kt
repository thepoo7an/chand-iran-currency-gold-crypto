package ir.thepoo7an.chand.alerts

import ir.thepoo7an.chand.network.ProviderParsing
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Evaluates Tehran-wall-clock quiet hours and temporary notification snooze for price alerts.
 * Alert hysteresis still runs normally during quiet hours; only notification delivery is suppressed.
 */
object AlertQuietHours {
    private val tehranTimeZone: TimeZone = TimeZone.getTimeZone(ProviderParsing.TEHRAN_FIXED_OFFSET)

    fun isSnoozed(nowMillis: Long, snoozedUntilMillis: Long): Boolean =
        snoozedUntilMillis > 0L && nowMillis < snoozedUntilMillis

    fun isWithinQuietWindow(nowMillis: Long, startHour: Int, endHour: Int): Boolean {
        val s = startHour.coerceIn(0, 23)
        val e = endHour.coerceIn(0, 23)
        if (s == e) return false
        val cal = Calendar.getInstance(tehranTimeZone, Locale.US).apply { timeInMillis = nowMillis }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return if (s < e) {
            hour in s until e
        } else {
            // Overnight wrap, e.g. 23 -> 8 means 23:00..23:59 and 00:00..07:59
            hour >= s || hour < e
        }
    }

    fun shouldSuppressNotification(
        nowMillis: Long,
        quietHoursEnabled: Boolean,
        startHour: Int,
        endHour: Int,
        snoozedUntilMillis: Long
    ): Boolean {
        if (isSnoozed(nowMillis, snoozedUntilMillis)) return true
        return quietHoursEnabled && isWithinQuietWindow(nowMillis, startHour, endHour)
    }

    fun formatHour(hour: Int): String = String.format(Locale.US, "%02d:00", hour.coerceIn(0, 23))
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.alerts.AlertQuietHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlertQuietHoursTest {

    private fun tehranTime(hour: Int, minute: Int = 0): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("GMT+03:30")).apply {
            set(2026, Calendar.MAY, 10, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun `overnight quiet window 23 to 08 wraps across midnight in Tehran time`() {
        assertTrue(AlertQuietHours.isWithinQuietWindow(tehranTime(23, 15), 23, 8))
        assertTrue(AlertQuietHours.isWithinQuietWindow(tehranTime(0, 0), 23, 8))
        assertTrue(AlertQuietHours.isWithinQuietWindow(tehranTime(7, 59), 23, 8))
        assertFalse(AlertQuietHours.isWithinQuietWindow(tehranTime(8, 0), 23, 8))
        assertFalse(AlertQuietHours.isWithinQuietWindow(tehranTime(15, 30), 23, 8))
    }

    @Test
    fun `daytime quiet window 13 to 16 suppresses only interior hours`() {
        assertFalse(AlertQuietHours.isWithinQuietWindow(tehranTime(12, 59), 13, 16))
        assertTrue(AlertQuietHours.isWithinQuietWindow(tehranTime(13, 0), 13, 16))
        assertTrue(AlertQuietHours.isWithinQuietWindow(tehranTime(15, 59), 13, 16))
        assertFalse(AlertQuietHours.isWithinQuietWindow(tehranTime(16, 0), 13, 16))
    }

    @Test
    fun `equal start and end disables quiet window`() {
        assertFalse(AlertQuietHours.isWithinQuietWindow(tehranTime(10, 0), 10, 10))
    }

    @Test
    fun `snooze suppresses notifications regardless of quiet hours toggle`() {
        val now = tehranTime(14, 0)
        assertTrue(
            AlertQuietHours.shouldSuppressNotification(
                nowMillis = now,
                quietHoursEnabled = false,
                startHour = 23,
                endHour = 8,
                snoozedUntilMillis = now + 60_000L
            )
        )
        assertFalse(
            AlertQuietHours.shouldSuppressNotification(
                nowMillis = now,
                quietHoursEnabled = false,
                startHour = 23,
                endHour = 8,
                snoozedUntilMillis = now - 1L
            )
        )
        assertEquals("08:00", AlertQuietHours.formatHour(8))
        assertEquals("23:00", AlertQuietHours.formatHour(23))
    }
}

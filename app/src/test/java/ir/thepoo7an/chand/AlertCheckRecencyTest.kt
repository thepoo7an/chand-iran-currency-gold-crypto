package ir.thepoo7an.chand

import ir.thepoo7an.chand.alerts.AlertCheckRecency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The alerts screen used to promise "checked every 15 minutes" while the real scheduler is a best-effort
 * WorkManager job. These tests pin the two honest halves: an accurate age for the last live check, and a
 * disclosure sentence that says the interval is a floor.
 */
class AlertCheckRecencyTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `no live check yet has no age to show`() {
        assertNull(AlertCheckRecency.relativeLabel(now, 0L, isFa = true))
    }

    @Test
    fun `a clock that jumped back does not produce a negative age`() {
        assertNull(AlertCheckRecency.relativeLabel(now, now + 60L * 60L * 1000L, isFa = true))
    }

    @Test
    fun `fresh and stale checks are described in Persian with Persian digits`() {
        val justNow = AlertCheckRecency.relativeLabel(now, now - 30_000L, isFa = true)
        assertEquals("آخرین بررسی: همین حالا", justNow)

        val minutes = AlertCheckRecency.relativeLabel(now, now - 12L * 60_000L, isFa = true)
        assertEquals("آخرین بررسی: ۱۲ دقیقه پیش", minutes)

        val hours = AlertCheckRecency.relativeLabel(now, now - 3L * 60L * 60_000L, isFa = true)
        assertEquals("آخرین بررسی: ۳ ساعت پیش", hours)

        val days = AlertCheckRecency.relativeLabel(now, now - 2L * 24L * 60L * 60_000L, isFa = true)
        assertEquals("آخرین بررسی: ۲ روز پیش", days)
    }

    @Test
    fun `the English labels use Latin digits`() {
        assertEquals("Last check: just now", AlertCheckRecency.relativeLabel(now, now - 30_000L, isFa = false))
        assertEquals(
            "Last check: 12 min ago",
            AlertCheckRecency.relativeLabel(now, now - 12L * 60_000L, isFa = false)
        )
        assertEquals(
            "Last check: 3 h ago",
            AlertCheckRecency.relativeLabel(now, now - 3L * 60L * 60_000L, isFa = false)
        )
    }

    @Test
    fun `the disclosure names the floor and never promises real time`() {
        val fa = AlertCheckRecency.disclosureText(isFa = true, dataSaverMayStretch = false)
        assertTrue(fa, fa.contains("۱۵ دقیقه"))
        assertTrue(fa, fa.contains("لحظه‌ای نیستند"))
        assertFalse(fa, fa.contains("صرفه‌جویی داده فعال"))

        val faSaver = AlertCheckRecency.disclosureText(isFa = true, dataSaverMayStretch = true)
        assertTrue(faSaver, faSaver.contains("یک ساعت"))

        val en = AlertCheckRecency.disclosureText(isFa = false, dataSaverMayStretch = false)
        assertTrue(en, en.contains("15 minutes is the floor"))
        assertTrue(en, en.contains("not real-time"))

        val enSaver = AlertCheckRecency.disclosureText(isFa = false, dataSaverMayStretch = true)
        assertTrue(enSaver, enSaver.contains("stretch to an hour"))
    }

    @Test
    fun `the summary carries both halves and the documented interval`() {
        assertEquals(15L, AlertCheckRecency.BACKGROUND_INTERVAL_MINUTES.toLong())
        val summary = AlertCheckRecency.summarize(
            nowMillis = now,
            lastCheckAtMillis = now - 20L * 60_000L,
            isFa = true,
            dataSaverMayStretch = false
        )
        assertEquals("آخرین بررسی: ۲۰ دقیقه پیش", summary.lastCheckLabel)
        assertTrue(summary.disclosure.contains("۱۵ دقیقه"))

        val neverChecked = AlertCheckRecency.summarize(
            nowMillis = now,
            lastCheckAtMillis = 0L,
            isFa = false,
            dataSaverMayStretch = false
        )
        assertNull(neverChecked.lastCheckLabel)
        assertTrue(neverChecked.disclosure.contains("best-effort"))
    }
}

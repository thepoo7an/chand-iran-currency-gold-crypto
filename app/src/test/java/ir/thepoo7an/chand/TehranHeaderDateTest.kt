package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The market header names the day on Tehran's wall clock (fixed UTC+03:30), whatever zone the
 * device is set to: 21:00 UTC on Dec 5 is already 00:30 on Dec 6 (15 Azar, Sunday) in Tehran.
 */
class TehranHeaderDateTest {

    private lateinit var originalZone: TimeZone

    @Before
    fun rememberZone() {
        originalZone = TimeZone.getDefault()
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
    }

    private fun date(millis: Long, language: AppLanguage) =
        NumberFormatters.formatDailyHeaderDate(millis, language, usePersianDigits = language == AppLanguage.FA)

    private fun subtitle(millis: Long, language: AppLanguage) =
        NumberFormatters.formatDailyHeaderSubtitle(millis, language, usePersianDigits = language == AppLanguage.FA)

    @Test
    fun `just after Tehran midnight the header already shows the next day on any device zone`() {
        for (zone in listOf("UTC", "America/Los_Angeles", "Asia/Tehran", "Asia/Tokyo")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            assertEquals(zone, "۱۵ آذر", date(DEC5_2100_UTC, AppLanguage.FA))
            assertEquals(zone, "یکشنبه، ۱۴۰۵", subtitle(DEC5_2100_UTC, AppLanguage.FA))
            assertEquals(zone, "Dec 6", date(DEC5_2100_UTC, AppLanguage.EN))
            assertEquals(zone, "Sunday, 2026", subtitle(DEC5_2100_UTC, AppLanguage.EN))
        }
    }

    @Test
    fun `one minute before Tehran midnight the header still shows the same day on any device zone`() {
        for (zone in listOf("UTC", "America/Los_Angeles", "Asia/Tehran", "Asia/Tokyo")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            assertEquals(zone, "۱۴ آذر", date(DEC5_2029_UTC, AppLanguage.FA))
            assertEquals(zone, "شنبه، ۱۴۰۵", subtitle(DEC5_2029_UTC, AppLanguage.FA))
            assertEquals(zone, "Dec 5", date(DEC5_2029_UTC, AppLanguage.EN))
            assertEquals(zone, "Saturday, 2026", subtitle(DEC5_2029_UTC, AppLanguage.EN))
        }
    }

    private companion object {
        /** 2026-12-05 21:00 UTC = 2026-12-06 00:30 Tehran. */
        const val DEC5_2100_UTC = 1_796_504_400_000L

        /** 2026-12-05 20:29 UTC = 2026-12-05 23:59 Tehran. */
        const val DEC5_2029_UTC = 1_796_502_540_000L
    }
}

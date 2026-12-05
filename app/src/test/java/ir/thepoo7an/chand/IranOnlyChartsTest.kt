package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.ProviderParsing
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.TimeZone

/**
 * Iranian-only sources and chart accuracy: TGJU intraday ticks (24H), TGJU daily highs/lows, exchange candles
 * stamped at their close, the last-good memo, the Tehran/Jalali chart labels, and a scan that keeps foreign
 * price hosts out of the app.
 *
 * Fixtures are real responses captured 2026-12-03..05 (trimmed, values unchanged):
 * `tgju/today_table_geram18.json`, `tgju/summary_table_price_eur.json`, `tgju/summary_table_oil_brent.json`,
 * `wallex/udf_btctmn_ohlc.json`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class IranOnlyChartsTest {

    private companion object {
        fun fixture(path: String): String = requireNotNull(
            IranOnlyChartsTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        /** 2026-12-05 16:00 Tehran (12:30 UTC). */
        const val NOW_1600_TEHRAN_MILLIS = 1_796_473_800_000L

        /** 2026-12-05 12:00 Tehran (08:30 UTC). */
        const val NOW_1200_TEHRAN_MILLIS = 1_796_459_400_000L

        /** 2026-12-05 11:00:08 Tehran, the oldest tick of the geram18 fixture. */
        const val FIRST_TICK_SEC = 1_796_455_808L

        /** 2026-12-05 13:01:25 Tehran, the newest tick of the geram18 fixture. */
        const val LAST_TICK_SEC = 1_796_463_085L
    }

    // ------------------------------------------------------------------ TGJU today-table (24H)

    @Test
    fun `TGJU today table gives today's ticks oldest first in Toman at the Tehran time they were recorded`() {
        val raw = fixture("tgju/today_table_geram18.json")
        val ticks = TgjuMarketService.parseTodayPayload(raw, slug = "geram18", nowMillis = NOW_1600_TEHRAN_MILLIS)

        // 10 rows; ticks sharing a 5-minute bucket are thinned to that bucket's first, lowest, highest and last.
        // 13:00 bucket 6 -> 3, 11:45 bucket 1, 11:00 bucket 3 -> 2 (11:00:19 is neither first, low, high nor last).
        assertEquals(6, ticks.size)
        assertEquals(ticks.sortedBy { it.timestampSec }, ticks)
        assertEquals(FIRST_TICK_SEC, ticks.first().timestampSec)
        assertEquals(LAST_TICK_SEC, ticks.last().timestampSec)
        // Rial / 10: 265,137,000 Rial at 13:01:25 = 26,513,700 Toman.
        assertEquals(26_513_700.0, ticks.last().priceToman, 0.001)
        assertEquals(26_835_500.0, ticks.maxOf { it.priceToman }, 0.001)
        assertEquals(26_362_200.0, ticks.minOf { it.priceToman }, 0.001)
        ticks.forEach { t ->
            val p = ChartDateFormat.parts(t.timestampSec)
            assertEquals("every tick is on 14 Azar 1405", Triple(1405, 9, 14), Triple(p.year, p.month, p.day))
        }
    }

    @Test
    fun `TGJU today rows later than now are dropped, not guessed into another day`() {
        val raw = fixture("tgju/today_table_geram18.json")
        val rows = JSONObject(raw).getJSONArray("data")
        val expected = (0 until rows.length()).count { rows.getJSONArray(it).getString(1) <= "12:05:00" }
        assertTrue("fixture must straddle 12:00", expected in 1 until rows.length())

        val ticks = TgjuMarketService.parseTodayPayload(raw, slug = "geram18", nowMillis = NOW_1200_TEHRAN_MILLIS)
        assertEquals("the 4 morning rows (four or fewer ticks are never thinned)", expected, ticks.size)
        assertEquals("11:47:29 Tehran is the newest kept tick", 1_796_458_649L, ticks.last().timestampSec)
        assertTrue(ticks.all { it.timestampSec <= NOW_1200_TEHRAN_MILLIS / 1000L + 300L })
        assertEquals(FIRST_TICK_SEC, ticks.first().timestampSec)
    }

    @Test
    fun `TGJU today table ignores malformed rows and an empty or broken payload`() {
        val payload = """
            {"data": [
              ["265,000,000", "10:00:00", "-", "-"],
              ["0", "10:01:00", "-", "-"],
              ["abc", "10:02:00", "-", "-"],
              ["265,100,000", "not a time", "-", "-"],
              ["265,200,000"],
              ["265,300,000", "10:03:00", "-", "-"]
            ]}
        """.trimIndent()
        val ticks = TgjuMarketService.parseTodayPayload(payload, slug = "geram18", nowMillis = NOW_1600_TEHRAN_MILLIS)
        assertEquals(listOf(26_500_000.0, 26_530_000.0), ticks.map { it.priceToman })
        assertTrue(TgjuMarketService.parseTodayPayload("""{"data": []}""", "geram18", NOW_1600_TEHRAN_MILLIS).isEmpty())
        assertTrue(TgjuMarketService.parseTodayPayload("<html>403</html>", "geram18", NOW_1600_TEHRAN_MILLIS).isEmpty())
        // ons is USD: no Rial division.
        val ons = TgjuMarketService.parseTodayPayload(
            """{"data": [["4,205.12", "10:00:00", "-", "-"]]}""", slug = "ons", nowMillis = NOW_1600_TEHRAN_MILLIS
        )
        assertEquals(4_205.12, ons.single().priceToman, 1e-9)
    }

    @Test
    fun `thinning keeps the first, last, highest and lowest real tick of every bucket and the day's extremes`() {
        val t0 = 1_796_450_000L
        val ticks = (0 until 1_800).map { i ->
            val wave = 100_000.0 + 500.0 * kotlin.math.sin(i / 37.0)
            val price = when (i) {
                777 -> 104_321.0   // the day's high, mid-bucket
                1_234 -> 95_111.0  // the day's low, mid-bucket
                else -> wave
            }
            AssetHistoryPoint(t0 + i * 10L, price)
        }
        val thinned = TgjuMarketService.thinTicks(ticks, TgjuMarketService.INTRADAY_BUCKET_SEC)

        val buckets = ticks.map { Math.floorDiv(it.timestampSec, TgjuMarketService.INTRADAY_BUCKET_SEC) }.distinct().size
        assertTrue("at most 4 ticks per 5-minute bucket", thinned.size <= 4 * buckets)
        assertTrue("actually thinned", thinned.size < ticks.size / 5)
        assertEquals(104_321.0, thinned.maxOf { it.priceToman }, 0.0)
        assertEquals(95_111.0, thinned.minOf { it.priceToman }, 0.0)
        assertEquals(ticks.first(), thinned.first())
        assertEquals(ticks.last(), thinned.last())
        assertEquals(thinned.sortedBy { it.timestampSec }, thinned)
        assertTrue("nothing is averaged or invented", ticks.containsAll(thinned))
        // Small series are returned as they are.
        assertEquals(ticks.take(4), TgjuMarketService.thinTicks(ticks.take(4), 300L))
    }

    // ------------------------------------------------------------------ TGJU daily table high / low

    @Test
    fun `TGJU daily table high and low are the real day extremes, not the closes`() {
        val eur = TgjuMarketService.parseTableSeries(fixture("tgju/summary_table_price_eur.json"), slug = "price_eur")
        assertEquals(5, eur.points.size)
        assertEquals(eur.points.sortedBy { it.timestampSec }, eur.points)
        assertEquals("close of 2026-12-03", 328_040.0, eur.points.last().priceToman, 0.001)
        assertEquals("high of 2026-11-29 (3,334,900 Rial)", 333_490.0, eur.highestHigh!!, 0.001)
        assertEquals("low of 2026-12-01 (3,212,700 Rial)", 321_270.0, eur.lowestLow!!, 0.001)
        assertTrue(eur.highestHigh!! > eur.points.maxOf { it.priceToman })
        assertTrue(eur.lowestLow!! < eur.points.minOf { it.priceToman })
    }

    @Test
    fun `TGJU Brent daily table is in USD per barrel with its real highs and lows`() {
        val brent = TgjuMarketService.parseTableSeries(fixture("tgju/summary_table_oil_brent.json"), slug = "oil_brent")
        assertEquals(14, brent.points.size)
        assertEquals("close of 2026-12-04", 91.3493, brent.points.last().priceToman, 1e-9)
        assertEquals(98.0, brent.highestHigh!!, 1e-9)
        assertEquals(87.5056, brent.lowestLow!!, 1e-9)
        assertTrue(brent.points.all { it.priceToman in 50.0..150.0 })
    }

    // ------------------------------------------------------------------ exchange candles

    @Test
    fun `candles are stamped at their close time, the open bar at the fetch time, with the bars' real high and low`() {
        val raw = fixture("wallex/udf_btctmn_ohlc.json")
        val opens = JSONObject(raw).getJSONArray("t").let { arr -> (0 until arr.length()).map { arr.getLong(it) } }
        val fetchedAt = opens.last() + 1_800L
        val series = ProviderParsing.parseUdfSeries(raw, divisor = 1.0, barSeconds = 3_600L, fetchedAtSec = fetchedAt)

        assertEquals(opens.dropLast(1).map { it + 3_600L } + fetchedAt, series.points.map { it.timestampSec })
        assertEquals(12_850_000_000.0, series.points.last().priceToman, 0.5)
        assertEquals("highest bar high", 14_299_999_900.0, series.highestHigh!!, 0.5)
        assertEquals("lowest bar low", 12_850_000_000.0, series.lowestLow!!, 0.5)
        assertTrue("no point is stamped in the future", series.points.all { it.timestampSec <= fetchedAt })

        // A Rial pair is divided into Toman, highs and lows included.
        val rial = ProviderParsing.parseUdfSeries(raw, divisor = 10.0, barSeconds = 3_600L, fetchedAtSec = fetchedAt)
        assertEquals(1_429_999_990.0, rial.highestHigh!!, 0.5)
        assertTrue(ProviderParsing.parseUdfSeries("""{"s":"no_data"}""", 1.0, 3_600L, fetchedAt).points.isEmpty())
    }

    // ------------------------------------------------------------------ last-good memo

    @Test
    fun `an empty or failed extras fetch never replaces the last good series while it is younger than the window`() = runTest {
        var now = 1_000_000L
        val memo = LiveExtrasMemo(clock = { now })
        var calls = 0
        var next: List<Double> = listOf(1.0, 2.0, 3.0)
        suspend fun get() = memo.getOrFetch(
            key = "spark|BTC",
            ttlMillis = 0L,
            keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
            isEmpty = { it.isEmpty() },
            fetch = { calls++; next }
        )

        assertEquals(listOf(1.0, 2.0, 3.0), get())
        next = emptyList()
        now += 60_000L
        assertEquals("empty answer -> last good", listOf(1.0, 2.0, 3.0), get())
        assertEquals("an empty answer is not remembered: asked again", 2, calls)
        now += 60_000L
        get()
        assertEquals(3, calls)

        now += LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS
        assertTrue("after the window an empty answer is shown as empty", get().isEmpty())

        next = listOf(9.0, 8.0)
        assertEquals(listOf(9.0, 8.0), get())
        memo.clear()
        next = emptyList()
        assertTrue(get().isEmpty())
    }

    // ------------------------------------------------------------------ Tehran / Jalali labels

    @Test
    fun `chart labels use the Tehran clock and the Jalali calendar whatever the device zone is`() {
        val original = TimeZone.getDefault()
        try {
            for (zone in listOf("America/Los_Angeles", "UTC", "Asia/Tokyo", "Asia/Tehran")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                // 2026-12-05 07:35 UTC = 11:05 Tehran, 14 Azar 1405.
                assertEquals(
                    "۱۴ آذر ۱۴۰۵، ۱۱:۰۵",
                    ChartDateFormat.formatPoint(1_796_456_100L, isFa = true, usePersianDigits = true, includeTime = true)
                )
                assertEquals(
                    "14 Azar 1405, 11:05",
                    ChartDateFormat.formatPoint(1_796_456_100L, isFa = false, usePersianDigits = false, includeTime = true)
                )
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `Jalali dates match TGJU's own Jalali column and the day turns at Tehran midnight`() {
        // TGJU summary rows: 2026/12/02 = 1405/09/11, 2026/11/29 = 1405/09/08 (stamped 17:00 Tehran).
        val eur = TgjuMarketService.parseTableSeries(fixture("tgju/summary_table_price_eur.json"), slug = "price_eur")
        val labels = eur.points.map {
            ChartDateFormat.formatPoint(it.timestampSec, isFa = false, usePersianDigits = false, includeTime = false)
        }
        assertEquals(listOf("8 Azar 1405", "9 Azar 1405", "10 Azar 1405", "11 Azar 1405", "12 Azar 1405"), labels)

        // 2026-12-04 20:29 UTC = 23:59 Tehran (13 Azar); 21:00 UTC = 00:30 Tehran (14 Azar).
        assertEquals("13 Azar", ChartDateFormat.formatAxis(1_796_416_140L, false, false, timeOnly = false))
        assertEquals("14 Azar", ChartDateFormat.formatAxis(1_796_418_000L, false, false, timeOnly = false))
        assertEquals("00:30", ChartDateFormat.formatAxis(1_796_418_000L, false, false, timeOnly = true))
        assertEquals("۰۰:۳۰", ChartDateFormat.formatAxis(1_796_418_000L, true, true, timeOnly = true))
        assertEquals("", ChartDateFormat.formatPoint(0L, true, true, includeTime = true))
    }

    // ------------------------------------------------------------------ no foreign price hosts

    @Test
    fun `no foreign price host appears anywhere in the app sources`() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val sources = root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java", "xml", "json") }.toList()
        assertTrue("scanned the app sources", sources.size > 50)

        val allowedHosts = listOf(
            // Iranian price sources
            "tgju.org", "nobitex.ir", "wallex.ir", "bitpin.ir",
            // live config and app updater only (no prices)
            "github.com", "githubusercontent.com", "jsdelivr.net",
            // XML namespaces
            "schemas.android.com", "developer.android.com", "www.w3.org"
        )
        val forbidden = listOf(
            "binance", "coingecko", "frankfurter", "er-api.com", "currency-api", "fawazahmed0",
            "gold-api", "goldapi", "yahoo.com", "cnbc.com", "eia.gov", "exchangerate"
        )
        val hostRegex = Regex("""https?://([A-Za-z0-9.-]+)""")
        val offenders = mutableListOf<String>()
        sources.forEach { file ->
            val text = file.readText()
            hostRegex.findAll(text).forEach { m ->
                val host = m.groupValues[1].lowercase()
                if (allowedHosts.none { host == it || host.endsWith(".$it") }) offenders += "${file.name}: $host"
            }
            val lower = text.lowercase()
            forbidden.filter { lower.contains(it) }.forEach { offenders += "${file.name}: mentions $it" }
        }
        assertTrue("Foreign price hosts in app sources:\n" + offenders.joinToString("\n"), offenders.isEmpty())
        assertFalse(offenders.any())
    }
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.ForeignFxCrossRateService
import ir.thepoo7an.chand.network.IranFirstPolicy
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.ProviderParsing
import ir.thepoo7an.chand.ui.strings.ChartDateFormat
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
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
 * Iranian-only sources and chart accuracy: exchange candles stamped at their close, the last-good memo,
 * the Tehran/Jalali chart labels, and a scan that keeps foreign and removed price hosts out of the app.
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

        // Bitpin candles series also stamps closed bars at close time and keeps real bar high/low.
        val bitpinRaw = fixture("bitpin/candles_paxg_usdt_1h.json")
        val bitpinArr = JSONArray(bitpinRaw)
        val bitpinOpens = (0 until bitpinArr.length()).map { bitpinArr.getJSONObject(it).getDouble("ts").toLong() }
        val bitpinFetchedAt = bitpinOpens.last() + 1_200L
        val bitpinSeries = BitpinMarketService.parseCandlesSeries(
            raw = bitpinRaw,
            expectedResolution = "1h",
            barSeconds = 3_600L,
            fetchedAtSec = bitpinFetchedAt,
            spikeThresholdPct = 0.0
        )
        assertEquals(bitpinOpens.dropLast(1).map { it + 3_600L } + bitpinFetchedAt, bitpinSeries.points.map { it.timestampSec })
        assertEquals(3_732.68, bitpinSeries.highestHigh!!, 0.01)
        assertEquals(3_625.0, bitpinSeries.lowestLow!!, 0.01)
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
    fun `Jalali dates match the Iranian calendar and the day turns at Tehran midnight`() {
        // 2026-11-29..2026-12-03 at 17:00 Tehran (13:30 UTC) -> 8..12 Azar 1405.
        val nov29At1700TehranSec = 1_795_959_000L
        val labels = (0 until 5).map { day ->
            ChartDateFormat.formatPoint(
                nov29At1700TehranSec + day * 86_400L,
                isFa = false,
                usePersianDigits = false,
                includeTime = false
            )
        }
        assertEquals(listOf("8 Azar 1405", "9 Azar 1405", "10 Azar 1405", "11 Azar 1405", "12 Azar 1405"), labels)

        // 2026-12-04 20:29 UTC = 23:59 Tehran (13 Azar); 21:00 UTC = 00:30 Tehran (14 Azar).
        assertEquals("13 Azar", ChartDateFormat.formatAxis(1_796_416_140L, false, false, timeOnly = false))
        assertEquals("14 Azar", ChartDateFormat.formatAxis(1_796_418_000L, false, false, timeOnly = false))
        assertEquals("00:30", ChartDateFormat.formatAxis(1_796_418_000L, false, false, timeOnly = true))
        assertEquals("۰۰:۳۰", ChartDateFormat.formatAxis(1_796_418_000L, true, true, timeOnly = true))
        assertEquals(
            "۱۳–۱۴ آذر ۱۴۰۵",
            ChartDateFormat.formatDateRangeSpan(1_796_416_140L, 1_796_418_000L, isFa = true, usePersianDigits = true)
        )
        assertEquals(
            "14 Azar 1405",
            ChartDateFormat.formatDateRangeSpan(1_796_418_000L, 1_796_456_100L, isFa = false, usePersianDigits = false)
        )
        assertEquals("", ChartDateFormat.formatPoint(0L, true, true, includeTime = true))
    }

    // ------------------------------------------------------------------ no foreign price hosts

    @Test
    fun `no foreign price host or TGJU reference appears anywhere in the app sources`() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val sources = root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java", "xml", "json") }.toList()
        assertTrue("scanned the app sources", sources.size > 50)

        val allowedHosts = listOf(
            // Iranian price sources
            "nobitex.ir", "wallex.ir", "bitpin.ir",
            // live config and app updater (no prices), and the jsDelivr mirror of the fiat cross rates
            "github.com", "githubusercontent.com", "jsdelivr.net",
            // XML namespaces
            "schemas.android.com", "developer.android.com", "www.w3.org"
        )
        // Owner exception 2026-12-06: the daily USD cross rates of the non-USD fiats may come from exactly these
        // foreign hosts, and only from the one service file that fetches them.
        val fiatCrossRateFile = "ForeignFxCrossRateService.kt"
        val fiatCrossRateHosts = listOf("currency-api.pages.dev")
        val fiatCrossRateOnlyMentions = listOf("currency-api", "fawazahmed0")
        // Owner exception 2026-11-27: the CBI coins (سکه امامی/بهار/نیم/ربع/گرمی) are listed on no Iranian
        // exchange, and TGJU - an Iranian aggregator - is the only publisher of their real market price. The
        // exception is deliberately narrow: **only** `TgjuMarketService.kt` may contain a tgju.org host (the one
        // file that speaks to it), and only the files below may mention the provider at all.
        val tgjuHostFile = "TgjuMarketService.kt"
        val tgjuHosts = listOf("call5.tgju.org", "api.tgju.org")
        val tgjuMentionFiles = setOf(
            tgjuHostFile,
            "TgjuCoinOverrides.kt",
            "MarketRemoteDataSource.kt",
            "ProviderHealth.kt",
            "ProviderLabels.kt",
            "GoldUnitBenchmark.kt",
            // Brent (2026-12-15) comes off the same board, so the oil batch type and its mapper now name the
            // provider in their documentation. Both are price *consumers*: the host itself is still the one
            // named file above, which the URL scan enforces below.
            "OilApiService.kt",
            "OilPriceMapper.kt",
            // Remote kill-switch feature flag (`enableTgjuSource`) so the provider can be turned off remotely
            // without an APK update. Neither file contains a host or makes any TGJU request.
            "RemoteConfigModels.kt",
            "RemoteConfigService.kt"
        )
        val forbidden = listOf(
            "tgju", "binance", "coingecko", "frankfurter", "er-api.com",
            "gold-api", "goldapi", "yahoo.com", "cnbc.com", "eia.gov", "exchangerate", "floatrates"
        )
        val hostRegex = Regex("""https?://([A-Za-z0-9.{}-]+)""")
        val offenders = mutableListOf<String>()
        sources.forEach { file ->
            val text = file.readText()
            val isFxFile = file.name == fiatCrossRateFile
            hostRegex.findAll(text).forEach { m ->
                val host = m.groupValues[1].lowercase()
                val allowed = allowedHosts.any { host == it || host.endsWith(".$it") } ||
                    (isFxFile && fiatCrossRateHosts.any { host == it || host.endsWith(".$it") }) ||
                    (file.name == tgjuHostFile && tgjuHosts.any { host == it || host.endsWith(".$it") })
                if (!allowed) offenders += "${file.name}: $host"
            }
            val lower = text.lowercase()
            forbidden
                .filter { lower.contains(it) && !(it == "tgju" && file.name in tgjuMentionFiles) }
                .forEach { offenders += "${file.name}: mentions $it" }
            if (!isFxFile) {
                fiatCrossRateOnlyMentions.filter { lower.contains(it) }.forEach { offenders += "${file.name}: mentions $it" }
            }
        }
        assertTrue("Foreign price hosts in app sources:\n" + offenders.joinToString("\n"), offenders.isEmpty())
        assertFalse(offenders.any())
    }

    @Test
    fun `the only foreign price hosts are the two fiat cross-rate mirrors`() {
        assertTrue(IranFirstPolicy.isFiatCrossRateHost("cdn.jsdelivr.net"))
        assertTrue(IranFirstPolicy.isFiatCrossRateHost("latest.currency-api.pages.dev"))
        assertTrue(IranFirstPolicy.isFiatCrossRateHost("2026-12-05.currency-api.pages.dev"))
        assertFalse(IranFirstPolicy.isFiatCrossRateHost("open.er-api.com"))
        assertFalse(IranFirstPolicy.isFiatCrossRateHost("api.frankfurter.app"))
        assertFalse(IranFirstPolicy.isFiatCrossRateHost("evilcurrency-api.pages.dev"))
        assertTrue(ForeignFxCrossRateService.PRIMARY_URL_TEMPLATE.startsWith("https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@"))
        assertTrue(ForeignFxCrossRateService.FALLBACK_URL_TEMPLATE.startsWith("https://{date}.currency-api.pages.dev/"))
        // Both stay foreign: short timeouts, no retry when unreachable.
        assertTrue(IranFirstPolicy.isFastFailHost("cdn.jsdelivr.net"))
        assertTrue(IranFirstPolicy.isFastFailHost("latest.currency-api.pages.dev"))
    }
}

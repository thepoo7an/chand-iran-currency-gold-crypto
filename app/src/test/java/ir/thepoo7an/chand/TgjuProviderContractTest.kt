package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.TgjuMarketService
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

/**
 * Provider contract test for TGJU: recorded `ajax.json` and `summary-table-data` payloads under
 * `app/src/test/resources/fixtures/tgju/`.
 *
 * Properties this test protects: Rial → Toman on every field, `dt` signs the change, a quote
 * without `ts` reports an unknown timestamp rather than the fetch time, a zero or empty price is
 * skipped, table rows land at 17:00 Tehran on their Gregorian date in chronological order with the
 * per-slug unit scale, and every failure (timeout, Cloudflare 403, 5xx, malformed body) degrades
 * to nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TgjuProviderContractTest {

    private companion object {
        /** Fetch time the tests pretend "now" is; never the timestamp of a quote. */
        const val NOW = 1_795_790_000_000L

        /** `2026-11-27 15:20:50` in Asia/Tehran (UTC+03:30). */
        const val USD_TS = 1_795_780_250_000L

        /** 17:00 Tehran on 2026-11-22 and 2026-11-27, in seconds. */
        const val FIRST_ROW_SEC = 1_795_354_200L
        const val LAST_ROW_SEC = 1_795_786_200L

        fun fixture(name: String): String = requireNotNull(
            TgjuProviderContractTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/tgju/$name")
        ) { "fixtures/tgju/$name is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }
    }

    @Before
    fun setUp() {
        LiveConfigRegistry.resetToDefault()
    }

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
    }

    private fun recordingClient(
        payload: String,
        requested: MutableList<HttpUrl>,
        code: Int = 200
    ): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    requested.add(chain.request().url)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Error")
                        .body(payload.toResponseBody(null))
                        .build()
                }
            )
            .build()

    // --- quotes --------------------------------------------------------------------------------

    @Test
    fun `the recorded ajax payload yields Toman quotes keyed by slug`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("ajax.json"), NOW)

        assertEquals(setOf("price_dollar_rl", "geram18", "price_eur"), quotes.keys)

        val usd = requireNotNull(quotes["price_dollar_rl"])
        assertEquals(104_050.0, usd.priceToman, 1e-6)
        assertEquals(103_400.0, requireNotNull(usd.openToman), 1e-6)
        assertEquals(104_200.0, requireNotNull(usd.highToman), 1e-6)
        assertEquals(103_050.0, requireNotNull(usd.lowToman), 1e-6)
        assertEquals(650.0, usd.changeToman, 1e-6)
        assertEquals(0.63, usd.changePct, 1e-9)
        assertEquals(USD_TS, usd.timestampMillis)
        assertEquals("2026-11-27 15:20:50", usd.rawTimestamp)
    }

    @Test
    fun `dt low makes the change negative`() {
        val gold = requireNotNull(TgjuMarketService.parseQuotesPayload(fixture("ajax.json"), NOW)["geram18"])

        assertEquals(8_451_200.0, gold.priceToman, 1e-6)
        assertEquals(-18_800.0, gold.changeToman, 1e-6)
        assertEquals(-0.22, gold.changePct, 1e-9)
    }

    @Test
    fun `a quote without ts reports an unknown timestamp, not the fetch time`() {
        val eur = requireNotNull(TgjuMarketService.parseQuotesPayload(fixture("ajax.json"), NOW)["price_eur"])

        assertEquals(120_130.0, eur.priceToman, 1e-6)
        assertEquals("unknown stays 0L", 0L, eur.timestampMillis)
        assertNull("no high published", eur.highToman)
        assertNull("no low published", eur.lowToman)
    }

    @Test
    fun `zero and empty prices are skipped, never published as zero`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("ajax.json"), NOW)

        assertFalse(quotes.containsKey("price_aed"))
        assertFalse(quotes.containsKey("price_try"))
    }

    // --- daily table ---------------------------------------------------------------------------

    @Test
    fun `the recorded table becomes a chronological Toman series at 17-00 Tehran`() {
        val points = TgjuMarketService.parseTablePayload(fixture("summary_table.json"), slug = "price_dollar_rl")

        assertEquals(6, points.size)
        assertEquals(FIRST_ROW_SEC, points.first().timestampSec)
        assertEquals(LAST_ROW_SEC, points.last().timestampSec)
        assertEquals(102_100.0, points.first().priceToman, 1e-6)
        assertEquals(104_050.0, points.last().priceToman, 1e-6)
        assertTrue(points.zipWithNext().all { (a, b) -> a.timestampSec < b.timestampSec })
    }

    @Test
    fun `the unit scale follows the slug`() {
        assertEquals(0.1, TgjuMarketService.tableScaleForSlug("price_dollar_rl"), 0.0)
        assertEquals(0.001, TgjuMarketService.tableScaleForSlug("price_jpy"), 0.0)
        assertEquals(0.0001, TgjuMarketService.tableScaleForSlug("price_iqd"), 0.0)
        assertEquals(1.0, TgjuMarketService.tableScaleForSlug(" ONS "), 0.0)

        val jpy = TgjuMarketService.parseTablePayload(fixture("summary_table.json"), slug = "price_jpy")
        assertEquals(1_040.5, jpy.last().priceToman, 1e-6)
    }

    @Test
    fun `table rows without a usable close or date are dropped`() {
        val payload = """
            {"data":[
              ["0","0","0","0","","","2026/11/27","1405/09/06"],
              ["","","","n/a","","","2026/11/26","1405/09/05"],
              ["1,000","1,000","1,000","1,000","","","not a date","1405/09/04"],
              ["1,000","1,000","1,000","1,000","",""]
            ]}
        """.trimIndent()

        assertTrue(TgjuMarketService.parseTablePayload(payload, slug = "price_dollar_rl").isEmpty())
    }

    @Test
    fun `every range asks for the same number of table rows as before the split`() {
        assertEquals(7, TgjuMarketService.tableLengthFor(TimeRange.H24))
        assertEquals(14, TgjuMarketService.tableLengthFor(TimeRange.D7))
        assertEquals(35, TgjuMarketService.tableLengthFor(TimeRange.M1))
        assertEquals(370, TgjuMarketService.tableLengthFor(TimeRange.Y1))
    }

    // --- malformed JSON ------------------------------------------------------------------------

    @Test
    fun `malformed or unexpected payloads degrade to nothing`() {
        listOf(
            "",
            "not json",
            "{}",
            "[]",
            """{"current":"none","data":"none"}""",
            "<html><title>Just a moment...</title></html>"
        ).forEach { raw ->
            assertTrue("quotes from <$raw>", TgjuMarketService.parseQuotesPayload(raw, NOW).isEmpty())
            assertTrue("table from <$raw>", TgjuMarketService.parseTablePayload(raw, slug = "geram18").isEmpty())
        }
    }

    // --- fetch path ----------------------------------------------------------------------------

    @Test
    fun `fetchQuotes asks the built-in ajax endpoint with a cache-busting timestamp`() = runBlocking {
        val requested = mutableListOf<HttpUrl>()

        val quotes = TgjuMarketService(recordingClient(fixture("ajax.json"), requested)).fetchQuotes(NOW)

        assertEquals(listOf("https://call5.tgju.org/ajax.json?t=$NOW"), requested.map { it.toString() })
        assertEquals(USD_TS, quotes["price_dollar_rl"]?.timestampMillis)
    }

    @Test
    fun `fetchTablePoints builds the documented summary-table URL and parses the series`() = runBlocking {
        val requested = mutableListOf<HttpUrl>()

        val points = TgjuMarketService(recordingClient(fixture("summary_table.json"), requested))
            .fetchTablePoints("price_dollar_rl", 7, AssetCategory.FIAT, TimeRange.D7, nowMillis = NOW)

        assertEquals(
            listOf("https://api.tgju.org/v1/market/indicator/summary-table-data/price_dollar_rl?length=7&t=$NOW"),
            requested.map { it.toString() }
        )
        assertEquals(6, points.size)
    }

    @Test
    fun `live-config endpoint overrides win over the built-in defaults`() = runBlocking {
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(
                    endpoints = RemoteEndpointsConfig(
                        tgjuAjaxUrl = "https://mirror.tgju.example.com/ajax?ts={ts}",
                        tgjuTableUrlTemplate = "https://mirror.tgju.example.com/t/{slug}/{length}?ts={ts}"
                    )
                )
            )
        )
        val ajaxRequests = mutableListOf<HttpUrl>()
        val tableRequests = mutableListOf<HttpUrl>()

        TgjuMarketService(recordingClient(fixture("ajax.json"), ajaxRequests)).fetchQuotes(NOW)
        TgjuMarketService(recordingClient(fixture("summary_table.json"), tableRequests))
            .fetchTablePoints("geram18", 14, AssetCategory.GOLD, TimeRange.D7, nowMillis = NOW)

        assertEquals("https://mirror.tgju.example.com/ajax?ts=$NOW", ajaxRequests.single().toString())
        assertEquals("https://mirror.tgju.example.com/t/geram18/14?ts=$NOW", tableRequests.single().toString())
    }

    // --- unreachable / error responses ---------------------------------------------------------

    @Test
    fun `blocked, rate-limited and server-error answers yield no quotes and no table`() = runBlocking {
        listOf(403, 429, 503).forEach { code ->
            val service = TgjuMarketService(recordingClient("", mutableListOf(), code))
            assertTrue("quotes on HTTP $code", service.fetchQuotes(NOW).isEmpty())
            assertTrue("table on HTTP $code", service.fetchTablePoints("geram18", 7).isEmpty())
        }
    }

    @Test
    fun `a timeout yields no quotes and no table`() = runBlocking {
        val timingOut = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw SocketTimeoutException("timeout") })
            .build()
        val service = TgjuMarketService(timingOut)

        assertTrue(service.fetchQuotes(NOW).isEmpty())
        assertTrue(service.fetchTablePoints("geram18", 7).isEmpty())
    }

    @Test
    fun `a 200 with a Cloudflare challenge page is still nothing`() = runBlocking {
        val service = TgjuMarketService(recordingClient("<html>Just a moment...</html>", mutableListOf()))

        assertTrue(service.fetchQuotes(NOW).isEmpty())
        assertTrue(service.fetchTablePoints("geram18", 7).isEmpty())
    }

    // --- aggregator shims ----------------------------------------------------------------------

    @Test
    fun `the aggregator shims return exactly what the service returns`() {
        val ajax = fixture("ajax.json")
        val table = fixture("summary_table.json")

        assertEquals(
            TgjuMarketService.parseQuotesPayload(ajax, NOW),
            MarketRemoteDataSource.parseTgjuQuotesPayload(ajax, NOW)
        )
        assertEquals(
            TgjuMarketService.parseTablePayload(table, slug = "price_dollar_rl"),
            MarketRemoteDataSource.parseTgjuTablePayload(table, slug = "price_dollar_rl")
        )
        assertEquals(
            TgjuMarketService.tableScaleForSlug("price_iqd"),
            MarketRemoteDataSource.tgjuTableScaleForSlug("price_iqd"),
            0.0
        )
    }
}

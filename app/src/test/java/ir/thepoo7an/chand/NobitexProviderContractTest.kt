package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.NobitexMarketService
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Provider contract test for Nobitex: recorded `/v3/orderbook` (real `apiv2.nobitex.ir` response saved
 * 2026-12-03 11:51 UTC as `orderbook_v3.json`), the older `/v2/orderbook` shape (`orderbook.json`) and
 * `/market/udf/history` payloads under `app/src/test/resources/fixtures/nobitex/`.
 *
 * The two properties this test exists to protect: Nobitex publishes Rial (the app works in Toman),
 * and a quote without its own `lastUpdate` must report an unknown timestamp rather than borrowing
 * the fetch time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class NobitexProviderContractTest {

    private companion object {
        /** Fetch time the tests pretend "now" is; never the timestamp of a quote. */
        const val NOW = 1_764_241_800_000L

        /** `lastUpdate` of the recorded orderbook payload. */
        const val QUOTE_SOURCE_TS = 1_764_241_140_000L

        /** `lastUpdate` of the recorded v3 orderbook payload (real, 2026-12-03). */
        const val V3_QUOTE_SOURCE_TS = 1_796_298_709_967L

        const val ORDERBOOK_URL = "https://apiv2.nobitex.ir/v3/orderbook/USDTIRT"
        const val UDF_URL = "https://apiv2.nobitex.ir/market/udf/history"

        fun fixture(name: String): String = requireNotNull(
            NobitexProviderContractTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/nobitex/$name")
        ) { "fixtures/nobitex/$name is missing from the test resources" }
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

    /** An OkHttp client that answers every request with [payload] and records the requested URLs. */
    private fun recordingClient(payload: String, requested: MutableList<String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    requested.add(chain.request().url.toString())
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody(null))
                        .build()
                }
            )
            .build()

    @Test
    fun `the recorded orderbook payload converts Rial to Toman and keeps its source timestamp`() {
        val quote = requireNotNull(NobitexMarketService.parseOrderbookPayload(fixture("orderbook.json"), NOW))

        assertEquals("2987000 Rial is 298700 Toman", 298_700.0, quote.first, 0.001)
        assertEquals(QUOTE_SOURCE_TS, quote.second)
        assertTrue("the fetch time is never the quote timestamp", quote.second != NOW)
    }

    @Test
    fun `an orderbook quote without lastUpdate reports an unknown timestamp, not the fetch time`() {
        val payload = """{"status":"ok","lastTradePrice":"2987000"}"""

        val quote = requireNotNull(NobitexMarketService.parseOrderbookPayload(payload, NOW))

        assertEquals(298_700.0, quote.first, 0.001)
        assertEquals("unknown stays 0L", 0L, quote.second)
    }

    @Test
    fun `orderbook payloads that carry no usable price degrade to nothing`() {
        assertNull(NobitexMarketService.parseOrderbookPayload("", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("{}", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("""{"status":"error","lastTradePrice":"2987000"}""", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("""{"status":"ok"}""", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("""{"status":"ok","lastTradePrice":"0"}""", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("""{"status":"ok","lastTradePrice":"n/a"}""", NOW))
        assertNull(NobitexMarketService.parseOrderbookPayload("<html>502 Bad Gateway</html>", NOW))
    }

    @Test
    fun `the recorded UDF payload becomes a sorted Toman series`() {
        val points = NobitexMarketService.parseUdfPayload(fixture("udf_history.json"))

        assertEquals(6, points.size)
        assertEquals(1_764_237_600L, points.first().timestampSec)
        assertEquals(1_764_239_400L, points.last().timestampSec)
        assertEquals("first close 2987000 Rial", 298_700.0, points.first().priceToman, 0.001)
        assertEquals("last close 2990000 Rial", 299_000.0, points.last().priceToman, 0.001)
        assertTrue(points.zipWithNext().all { (a, b) -> a.timestampSec < b.timestampSec })
    }

    @Test
    fun `a UDF payload without usable points is empty, not a zero-filled series`() {
        assertTrue(NobitexMarketService.parseUdfPayload("""{"s":"no_data"}""").isEmpty())
        assertTrue(NobitexMarketService.parseUdfPayload("""{"s":"ok"}""").isEmpty())
        assertTrue(NobitexMarketService.parseUdfPayload("""{"s":"ok","t":[100,200],"c":["0","-5"]}""").isEmpty())
        assertTrue(NobitexMarketService.parseUdfPayload("""{"s":"ok","t":[0,-1],"c":["710000","715000"]}""").isEmpty())
        assertTrue(NobitexMarketService.parseUdfPayload("not json").isEmpty())
    }

    @Test
    fun `the real v3 orderbook payload converts Rial to Toman and keeps its source timestamp`() {
        val quote = requireNotNull(NobitexMarketService.parseOrderbookPayload(fixture("orderbook_v3.json"), NOW))

        assertEquals("3062980 Rial is 306298 Toman", 306_298.0, quote.first, 0.001)
        assertEquals(V3_QUOTE_SOURCE_TS, quote.second)
    }

    @Test
    fun `fetchOrderbookQuote uses the documented apiv2 v3 endpoint through the retry pipeline`() = runBlocking {
        val requested = mutableListOf<String>()

        val quote = requireNotNull(
            NobitexMarketService(recordingClient(fixture("orderbook_v3.json"), requested))
                .fetchOrderbookQuote(NobitexMarketService.USDT_IRT_SYMBOL, NOW)
        )

        assertEquals(listOf(ORDERBOOK_URL), requested)
        assertEquals(306_298.0, quote.first, 0.001)
        assertEquals("the order book keeps its own lastUpdate", V3_QUOTE_SOURCE_TS, quote.second)
    }

    @Test
    fun `quotes, stats and history share one Nobitex host`() {
        val host = "apiv2.nobitex.ir"
        assertTrue(NobitexMarketService.DEFAULT_ORDERBOOK_URL_PREFIX.startsWith("https://$host/v3/orderbook/"))
        assertTrue(NobitexMarketService.DEFAULT_STATS_URL.startsWith("https://$host/"))
        assertTrue(NobitexMarketService.DEFAULT_UDF_URL.startsWith("https://$host/"))
    }

    @Test
    fun `a live-config v2 orderbook override still parses`() = runBlocking {
        val requested = mutableListOf<String>()
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(
                    endpoints = RemoteEndpointsConfig(
                        nobitexOrderbookUrlTemplate = "https://api.nobitex.ir/v2/orderbook/{symbol}"
                    )
                )
            )
        )

        val quote = requireNotNull(
            NobitexMarketService(recordingClient(fixture("orderbook.json"), requested))
                .fetchOrderbookQuote(NobitexMarketService.USDT_IRT_SYMBOL, NOW)
        )

        assertEquals(listOf("https://api.nobitex.ir/v2/orderbook/USDTIRT"), requested)
        assertEquals(298_700.0, quote.first, 0.001)
        assertEquals(QUOTE_SOURCE_TS, quote.second)
    }

    @Test
    fun `a live-config endpoint override wins over the built-in default`() = runBlocking {
        val requested = mutableListOf<String>()
        val override = "https://mirror.nobitex.example.com/orderbook/{symbol}"
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(
                    endpoints = RemoteEndpointsConfig(nobitexOrderbookUrlTemplate = override)
                )
            )
        )

        NobitexMarketService(recordingClient(fixture("orderbook.json"), requested))
            .fetchOrderbookQuote(NobitexMarketService.USDT_IRT_SYMBOL, NOW)

        assertEquals(listOf("https://mirror.nobitex.example.com/orderbook/USDTIRT"), requested)
    }

    @Test
    fun `fetchUdfHistory builds the documented UDF URL and parses the series`() = runBlocking {
        val requested = mutableListOf<String>()
        val from = 1_764_151_200L
        val to = 1_764_237_600L

        val points = NobitexMarketService(recordingClient(fixture("udf_history.json"), requested))
            .fetchUdfHistory(
                symbol = "USDTIRT",
                range = TimeRange.H24,
                fromSec = from,
                toSec = to,
                category = AssetCategory.FIAT
            )

        assertEquals(
            listOf("$UDF_URL?symbol=USDTIRT&resolution=60&from=$from&to=$to"),
            requested
        )
        assertEquals(6, points.size)
        assertEquals(299_000.0, points.last().priceToman, 0.001)
    }

    @Test
    fun `an unreachable provider yields no quote and no history`() = runBlocking {
        val failing = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("".toResponseBody(null))
                        .build()
                }
            )
            .build()
        val service = NobitexMarketService(failing)

        assertNull(service.fetchOrderbookQuote(NobitexMarketService.USDT_IRT_SYMBOL, NOW))
        assertTrue(
            service.fetchUdfHistory("USDTIRT", TimeRange.H24, 1L, 2L, AssetCategory.FIAT).isEmpty()
        )
    }
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.BinanceMarketService
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketRemoteDataSource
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
 * Provider contract test for Binance: recorded `/api/v3/ticker/24hr` and `/api/v3/klines` payloads
 * under `app/src/test/resources/fixtures/binance/`.
 *
 * Properties this test protects: only USDT pairs become quotes (keyed by base asset, USD side only),
 * a zero price is skipped instead of published, a ticker without `closeTime` reports an unknown
 * timestamp rather than the fetch time, and every failure (timeout, 403/451, malformed body)
 * degrades to nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class BinanceProviderContractTest {

    private companion object {
        /** Fetch time the tests pretend "now" is; never the timestamp of a quote. */
        const val NOW = 1_764_241_800_000L

        /** `closeTime` of every ticker in the recorded payload. */
        const val TICKER_CLOSE_TIME = 1_764_241_740_000L

        fun fixture(name: String): String = requireNotNull(
            BinanceProviderContractTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/binance/$name")
        ) { "fixtures/binance/$name is missing from the test resources" }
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

    /** An OkHttp client that answers every request with [code]/[payload] and records the URLs. */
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

    private fun failingClient(code: Int): OkHttpClient = recordingClient("", mutableListOf(), code)

    // --- valid payload -------------------------------------------------------------------------

    @Test
    fun `the recorded ticker payload yields USD quotes keyed by base asset`() {
        val quotes = BinanceMarketService.parseQuotesPayload(fixture("ticker_24hr.json"), NOW)

        assertEquals(setOf("BTC", "ETH", "PAXG"), quotes.keys)

        val btc = requireNotNull(quotes["BTC"])
        assertNull("Binance never fills the Toman side", btc.priceToman)
        assertEquals(94_020.0, requireNotNull(btc.priceUsd), 1e-6)
        assertEquals(-1.312, btc.changePct, 1e-9)
        assertEquals(95_810.0, requireNotNull(btc.highUsd), 1e-6)
        assertEquals(93_500.5, requireNotNull(btc.lowUsd), 1e-6)
        assertEquals(TICKER_CLOSE_TIME, btc.timestampMillis)
        assertTrue("the fetch time is never the quote timestamp", btc.timestampMillis != NOW)

        assertEquals("PAXG feeds the gold path", 4_048.0, requireNotNull(quotes["PAXG"]?.priceUsd), 1e-6)
    }

    @Test
    fun `a ticker without closeTime reports an unknown timestamp, not the fetch time`() {
        val payload = """[{"symbol":"SOLUSDT","lastPrice":"180.5","priceChangePercent":"2.0"}]"""

        val sol = requireNotNull(BinanceMarketService.parseQuotesPayload(payload, NOW)["SOL"])

        assertEquals(180.5, requireNotNull(sol.priceUsd), 1e-9)
        assertEquals("unknown stays 0L", 0L, sol.timestampMillis)
        assertNull("no high published", sol.highUsd)
    }

    @Test
    fun `the recorded klines payload becomes a sorted USD close series`() {
        val points = BinanceMarketService.parseKlinesPayload(fixture("klines.json"))

        assertEquals(6, points.size)
        assertEquals("close time in seconds", 1_764_223_199L, points.first().timestampSec)
        assertEquals(1_764_241_199L, points.last().timestampSec)
        assertEquals(94_100.0, points.first().priceToman, 1e-6)
        assertEquals(94_400.0, points.last().priceToman, 1e-6)
        assertTrue(points.zipWithNext().all { (a, b) -> a.timestampSec < b.timestampSec })
    }

    // --- zero / invalid prices -----------------------------------------------------------------

    @Test
    fun `zero, negative and non-numeric prices are skipped, never published as zero`() {
        val payload = """
            [
              {"symbol":"TONUSDT","lastPrice":"0.00000000","closeTime":1764241740000},
              {"symbol":"XRPUSDT","lastPrice":"-1","closeTime":1764241740000},
              {"symbol":"DOGEUSDT","lastPrice":"n/a","closeTime":1764241740000},
              {"symbol":"BNBUSDT","closeTime":1764241740000},
              {"symbol":"ETHBTC","lastPrice":"0.0377","closeTime":1764241740000}
            ]
        """.trimIndent()

        assertTrue(BinanceMarketService.parseQuotesPayload(payload, NOW).isEmpty())
        assertFalse(
            "the recorded zero TON ticker is dropped",
            BinanceMarketService.parseQuotesPayload(fixture("ticker_24hr.json"), NOW).containsKey("TON")
        )
    }

    @Test
    fun `klines with zero closes or missing close times are dropped`() {
        val payload = """
            [
              [1764219600000,"1","1","1","0",  "1",1764223199999],
              [1764223200000,"1","1","1","-3", "1",1764226799999],
              [1764226800000,"1","1","1","x",  "1",1764230399999],
              [1764230400000,"1","1","1","100","1",0],
              [1764234000000,"1","1","1","100"]
            ]
        """.trimIndent()

        assertTrue(BinanceMarketService.parseKlinesPayload(payload).isEmpty())
    }

    // --- malformed JSON ------------------------------------------------------------------------

    @Test
    fun `malformed or unexpected payloads degrade to nothing`() {
        listOf(
            "",
            "not json",
            "{}",
            """{"code":0,"msg":"Service unavailable from a restricted location"}""",
            "<html>403 Forbidden</html>",
            "[1,2,3]"
        ).forEach { raw ->
            assertTrue("quotes from <$raw>", BinanceMarketService.parseQuotesPayload(raw, NOW).isEmpty())
            assertTrue("klines from <$raw>", BinanceMarketService.parseKlinesPayload(raw).isEmpty())
        }
    }

    // --- fetch path ----------------------------------------------------------------------------

    @Test
    fun `fetchQuotes asks the built-in ticker endpoint for the default and extra symbols`() = runBlocking {
        val requested = mutableListOf<HttpUrl>()

        val quotes = BinanceMarketService(recordingClient(fixture("ticker_24hr.json"), requested))
            .fetchQuotes(NOW, extraSymbols = listOf("ADAUSDT", "BTCUSDT"))

        assertEquals(1, requested.size)
        val url = requested.single()
        assertEquals("api.binance.com", url.host)
        assertEquals("/api/v3/ticker/24hr", url.encodedPath)
        val expectedSymbols = (BinanceMarketService.DEFAULT_QUOTE_SYMBOLS + "ADAUSDT")
            .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        assertEquals("extras appended, duplicates dropped", expectedSymbols, url.queryParameter("symbols"))
        assertEquals(setOf("BTC", "ETH", "PAXG"), quotes.keys)
        assertEquals(TICKER_CLOSE_TIME, quotes["BTC"]?.timestampMillis)
    }

    @Test
    fun `fetchKlines builds the documented klines URL and parses the series`() = runBlocking {
        val requested = mutableListOf<HttpUrl>()

        val points = BinanceMarketService(recordingClient(fixture("klines.json"), requested))
            .fetchKlines("PAXGUSDT", TimeRange.H24, AssetCategory.GOLD, spikeThresholdPct = 0.0)

        assertEquals(
            listOf("https://api.binance.com/api/v3/klines?symbol=PAXGUSDT&interval=1h&limit=24"),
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
                        binanceTickerUrl = "https://mirror.binance.example.com/ticker?symbols={symbols}",
                        binanceKlinesUrlTemplate =
                            "https://mirror.binance.example.com/k/{symbol}/{interval}/{limit}"
                    )
                )
            )
        )
        val tickerRequests = mutableListOf<HttpUrl>()
        val klineRequests = mutableListOf<HttpUrl>()

        BinanceMarketService(recordingClient(fixture("ticker_24hr.json"), tickerRequests)).fetchQuotes(NOW)
        BinanceMarketService(recordingClient(fixture("klines.json"), klineRequests))
            .fetchKlines("BTCUSDT", TimeRange.D7)

        assertEquals("mirror.binance.example.com", tickerRequests.single().host)
        assertEquals(
            BinanceMarketService.DEFAULT_QUOTE_SYMBOLS.joinToString(prefix = "[", postfix = "]") { "\"$it\"" },
            tickerRequests.single().queryParameter("symbols")
        )
        assertEquals(
            "https://mirror.binance.example.com/k/BTCUSDT/4h/42",
            klineRequests.single().toString()
        )
    }

    // --- unreachable / error responses ---------------------------------------------------------

    @Test
    fun `geo-blocked and server-error answers yield no quotes and no history`() = runBlocking {
        listOf(403, 451, 503).forEach { code ->
            val service = BinanceMarketService(failingClient(code))
            assertTrue("quotes on HTTP $code", service.fetchQuotes(NOW).isEmpty())
            assertTrue("klines on HTTP $code", service.fetchKlines("BTCUSDT", TimeRange.H24).isEmpty())
        }
    }

    @Test
    fun `a timeout yields no quotes and no history`() = runBlocking {
        val timingOut = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw SocketTimeoutException("timeout") })
            .build()
        val service = BinanceMarketService(timingOut)

        assertTrue(service.fetchQuotes(NOW).isEmpty())
        assertTrue(service.fetchKlines("BTCUSDT", TimeRange.H24).isEmpty())
    }

    @Test
    fun `a 200 with a block page is still nothing`() = runBlocking {
        val service = BinanceMarketService(recordingClient("<html>Access denied</html>", mutableListOf()))

        assertTrue(service.fetchQuotes(NOW).isEmpty())
        assertTrue(service.fetchKlines("BTCUSDT", TimeRange.H24).isEmpty())
    }

    // --- aggregator shims ----------------------------------------------------------------------

    @Test
    fun `the aggregator shims return exactly what the service parsers return`() {
        val ticker = fixture("ticker_24hr.json")
        val klines = fixture("klines.json")

        assertEquals(
            BinanceMarketService.parseQuotesPayload(ticker, NOW),
            MarketRemoteDataSource.parseBinanceQuotesPayload(ticker, NOW)
        )
        assertEquals(
            BinanceMarketService.parseKlinesPayload(klines),
            MarketRemoteDataSource.parseBinanceKlinesPayload(klines)
        )
    }
}

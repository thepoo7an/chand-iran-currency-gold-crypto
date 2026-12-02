package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.CoinGeckoMarketService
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

/**
 * Provider contract test for CoinGecko: a recorded `/coins/{id}/market_chart` payload under
 * `app/src/test/resources/fixtures/coingecko/`.
 *
 * Properties this test protects: only `prices` is read (never market caps or volumes), timestamps
 * become seconds, zero / negative / non-numeric prices are dropped instead of published, a long
 * series is thinned without losing its newest point, and every failure (timeout, 429, 5xx,
 * malformed body) degrades to nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoinGeckoProviderContractTest {

    private companion object {
        fun fixture(name: String): String = requireNotNull(
            CoinGeckoProviderContractTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/coingecko/$name")
        ) { "fixtures/coingecko/$name is missing from the test resources" }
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

    // --- valid payload -------------------------------------------------------------------------

    @Test
    fun `the recorded market chart becomes a sorted USD series stamped in seconds`() {
        val points = CoinGeckoMarketService.parseHistoryPayload(fixture("market_chart.json"))

        assertEquals(6, points.size)
        assertEquals("millis become seconds", 1_764_223_200L, points.first().timestampSec)
        assertEquals(1_764_241_200L, points.last().timestampSec)
        assertEquals(94_100.12, points.first().priceToman, 1e-6)
        assertEquals(94_400.25, points.last().priceToman, 1e-6)
        assertTrue(points.zipWithNext().all { (a, b) -> a.timestampSec < b.timestampSec })
        assertTrue("market caps are never read as prices", points.none { it.priceToman > 1_000_000.0 })
    }

    @Test
    fun `a long series is thinned to roughly 120 points and keeps its newest point`() {
        val prices = (1..500).joinToString(",") { i -> "[${i * 60_000L}, ${100.0 + i * 0.01}]" }
        val points = CoinGeckoMarketService.parseHistoryPayload("""{"prices":[$prices]}""")

        assertTrue("thinned, got ${points.size}", points.size in 100..130)
        assertEquals(500L * 60L, points.last().timestampSec)
        assertEquals(60L, points.first().timestampSec)
    }

    // --- zero / invalid prices -----------------------------------------------------------------

    @Test
    fun `zero, negative, non-numeric and untimed prices are dropped, never published as zero`() {
        val payload = """
            {"prices":[
              [1764223200000, 0],
              [1764226800000, -5.0],
              [1764230400000, "n/a"],
              [1764234000000, null],
              [0, 94000.0],
              [1764237600000]
            ]}
        """.trimIndent()

        assertTrue(CoinGeckoMarketService.parseHistoryPayload(payload).isEmpty())
    }

    // --- malformed JSON ------------------------------------------------------------------------

    @Test
    fun `malformed or unexpected payloads degrade to nothing`() {
        listOf(
            "",
            "not json",
            "{}",
            "[]",
            """{"prices":"none"}""",
            """{"status":{"error_code":429,"error_message":"You've exceeded the Rate Limit."}}""",
            "<html>Just a moment...</html>"
        ).forEach { raw ->
            assertTrue("history from <$raw>", CoinGeckoMarketService.parseHistoryPayload(raw).isEmpty())
        }
    }

    // --- fetch path ----------------------------------------------------------------------------

    @Test
    fun `fetchHistory builds the documented market_chart URL and parses the series`() = runBlocking {
        val requested = mutableListOf<HttpUrl>()

        val points = CoinGeckoMarketService(recordingClient(fixture("market_chart.json"), requested))
            .fetchHistory("bitcoin", TimeRange.H24, AssetCategory.CRYPTO)

        assertEquals(
            listOf("https://api.coingecko.com/api/v3/coins/bitcoin/market_chart?vs_currency=usd&days=1"),
            requested.map { it.toString() }
        )
        assertEquals(6, points.size)
    }

    @Test
    fun `every range maps to the same days value as before the split`() {
        assertEquals("1", CoinGeckoMarketService.daysFor(TimeRange.H24))
        assertEquals("7", CoinGeckoMarketService.daysFor(TimeRange.D7))
        assertEquals("30", CoinGeckoMarketService.daysFor(TimeRange.M1))
        assertEquals("365", CoinGeckoMarketService.daysFor(TimeRange.Y1))
    }

    @Test
    fun `the live-config template wins over the built-in default`() = runBlocking {
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(
                    endpoints = RemoteEndpointsConfig(
                        coinGeckoHistoryUrlTemplate = "https://mirror.coingecko.example.com/c/{coinId}/{days}"
                    )
                )
            )
        )
        val requested = mutableListOf<HttpUrl>()

        CoinGeckoMarketService(recordingClient(fixture("market_chart.json"), requested))
            .fetchHistory("ethereum", TimeRange.M1)

        assertEquals("https://mirror.coingecko.example.com/c/ethereum/30", requested.single().toString())
    }

    // --- unreachable / error responses ---------------------------------------------------------

    @Test
    fun `rate-limited, blocked and server-error answers yield no history`() = runBlocking {
        listOf(403, 429, 503).forEach { code ->
            val service = CoinGeckoMarketService(recordingClient("", mutableListOf(), code))
            assertTrue("history on HTTP $code", service.fetchHistory("bitcoin", TimeRange.H24).isEmpty())
        }
    }

    @Test
    fun `a timeout yields no history`() = runBlocking {
        val timingOut = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw SocketTimeoutException("timeout") })
            .build()

        assertTrue(CoinGeckoMarketService(timingOut).fetchHistory("bitcoin", TimeRange.H24).isEmpty())
    }

    // --- aggregator shim -----------------------------------------------------------------------

    @Test
    fun `the aggregator shim returns exactly what the service parser returns`() {
        val chart = fixture("market_chart.json")

        assertEquals(
            CoinGeckoMarketService.parseHistoryPayload(chart),
            MarketRemoteDataSource.parseCoinGeckoHistoryPayload(chart)
        )
    }
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.LiveConfigRegistry
import kotlinx.coroutines.runBlocking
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

/**
 * Contract test for Bitpin's documented `/api/v1/mkt/tickers/` and `/api/v1/mkt/candles/` endpoints.
 *
 * Fixtures are real responses saved on 2026-12-03 (~11:09 UTC) from `api.bitpin.ir`:
 * - `tickers.json`: the entries of the live ticker array for the assets the app shows plus PAXG/XAUT,
 *   ANTON (a base that merely ends in "TON") and RAVE (a listed pair with all-`null` stats). The
 *   entries are copied verbatim; only the other ~1,370 pairs were left out to keep the fixture small.
 * - `candles_paxg_usdt_1h.json`: `?symbol=PAXG_USDT&res=1h` over the previous 24 hours, unmodified.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class BitpinTickersContractTest {

    private companion object {
        const val NOW = 1_796_296_192_000L

        fun fixture(name: String): String = requireNotNull(
            BitpinTickersContractTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/bitpin/$name")
        ) { "fixtures/bitpin/$name is missing from the test resources" }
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
    fun `the ticker array yields Toman and USD sides with high, low and real timestamps`() {
        val quotes = BitpinMarketService.parseQuotesPayload(fixture("tickers.json"), NOW)

        val btc = requireNotNull(quotes["BTC"])
        assertEquals("Bitpin IRT is already Toman", 16_226_057_767.0, btc.priceToman ?: 0.0, 1e-3)
        assertEquals(53_044.62, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals("the Toman change stays the general change", -9.64, btc.changePct, 1e-9)
        assertEquals("the USDT change is exposed on its own", -11.22, btc.usdChangePct ?: 0.0, 1e-9)
        assertEquals(18_161_000_000.0, btc.highToman ?: 0.0, 1e-3)
        assertEquals(16_029_308_984.0, btc.lowToman ?: 0.0, 1e-3)
        assertEquals(60_110.0, btc.highUsd ?: 0.0, 1e-6)
        assertEquals(52_300.0, btc.lowUsd ?: 0.0, 1e-6)
        assertEquals("epoch seconds (with a fraction) are scaled to millis", 1_796_296_154_000L, btc.timestampMillis)

        val usdt = requireNotNull(quotes["USDT"])
        assertEquals(305_432.0, usdt.priceToman ?: 0.0, 1e-6)
        assertNull(usdt.priceUsd)

        assertEquals(3_727.20, quotes.getValue("PAXG").priceUsd ?: 0.0, 1e-6)
        assertEquals(2.7599, quotes.getValue("PAXG").usdChangePct ?: 0.0, 1e-9)
        assertEquals(3_717.47, quotes.getValue("XAUT").priceUsd ?: 0.0, 1e-6)
    }

    @Test
    fun `null stats are skipped and a base ending in TON is not TON`() {
        val quotes = BitpinMarketService.parseQuotesPayload(fixture("tickers.json"), NOW)

        assertFalse("RAVE publishes null prices", quotes.containsKey("RAVE"))
        assertFalse("ANTON_USDT must not become a TON quote", quotes.containsKey("TON"))
        assertTrue(quotes.containsKey("ANTON"))
        assertTrue(
            quotes.keys.containsAll(setOf("BTC", "ETH", "SOL", "BNB", "XRP", "DOGE", "USDT", "PAXG", "XAUT"))
        )
    }

    @Test
    fun `fetchQuotes uses the documented tickers endpoint by default`() = runBlocking {
        val requested = mutableListOf<String>()

        val quotes = BitpinMarketService(recordingClient(fixture("tickers.json"), requested)).fetchQuotes(NOW)

        assertEquals(listOf(BitpinMarketService.DEFAULT_TICKERS_URL), requested)
        assertEquals(53_044.62, quotes.getValue("BTC").priceUsd ?: 0.0, 1e-6)
    }

    @Test
    fun `a live config pointing at the legacy markets listing still parses`() = runBlocking {
        val requested = mutableListOf<String>()
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(endpoints = RemoteEndpointsConfig(bitpinMarketsUrl = BitpinMarketService.LEGACY_MARKETS_URL))
            )
        )

        val quotes = BitpinMarketService(recordingClient(fixture("markets.json"), requested)).fetchQuotes(NOW)

        assertEquals(listOf(BitpinMarketService.LEGACY_MARKETS_URL), requested)
        assertEquals(61_250_000_000.0, quotes.getValue("BTC").priceToman ?: 0.0, 0.01)
    }

    @Test
    fun `candles are parsed in USDT with the requested resolution`() = runBlocking {
        val requested = mutableListOf<String>()

        val points = BitpinMarketService(recordingClient(fixture("candles_paxg_usdt_1h.json"), requested))
            .fetchCandles(
                symbol = "PAXG_USDT",
                range = TimeRange.H24,
                fromSec = 1_796_209_792L,
                toSec = 1_796_296_192L,
                category = AssetCategory.GOLD,
                spikeThresholdPct = 0.0
            )

        assertEquals(
            listOf("${BitpinMarketService.DEFAULT_CANDLES_URL}?symbol=PAXG_USDT&from=1796209792&to=1796296192&res=1h"),
            requested
        )
        assertEquals(25, points.size)
        assertEquals(1_796_293_800L, points.last().timestampSec)
        assertEquals(3_720.71, points.last().priceToman, 1e-6)
    }

    @Test
    fun `candles in another resolution than requested are discarded`() {
        // Bitpin answers an unknown `res` with its default resolution instead of an error.
        val raw = fixture("candles_paxg_usdt_1h.json")

        assertTrue(BitpinMarketService.parseCandlesPayload(raw, expectedResolution = "4h", spikeThresholdPct = 0.0).isEmpty())
        assertTrue(BitpinMarketService.parseCandlesPayload("", "1h").isEmpty())
        assertTrue(BitpinMarketService.parseCandlesPayload("{}", "1h").isEmpty())
        assertEquals("4h", BitpinMarketService.candleResolution(TimeRange.D7))
        assertEquals("1d", BitpinMarketService.candleResolution(TimeRange.Y1))
    }
}

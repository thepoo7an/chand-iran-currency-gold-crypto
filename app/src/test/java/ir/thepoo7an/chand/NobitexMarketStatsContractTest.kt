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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Contract test for Nobitex's documented `/market/stats` endpoint and for USDT-quoted UDF series.
 *
 * Fixtures are real responses saved on 2026-12-03 (~11:09 UTC) from `apiv2.nobitex.ir`:
 * - `market_stats.json`: `?srcCurrency=btc,eth,sol,bnb,xrp,doge,paxg,xaut,usdt&dstCurrency=usdt,rls`
 * - `market_stats_invalid_currency.json`: the HTTP 400 body returned when `ton` was in the list
 * - `udf_history_paxgusdt.json`: `/market/udf/history?symbol=PAXGUSDT&resolution=60` over 24 hours
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class NobitexMarketStatsContractTest {

    private companion object {
        const val STATS_URL =
            "https://apiv2.nobitex.ir/market/stats?srcCurrency=btc,eth,sol,bnb,xrp,doge,paxg,xaut,usdt&dstCurrency=usdt,rls"

        fun fixture(name: String): String = requireNotNull(
            NobitexMarketStatsContractTest::class.java.classLoader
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
    fun `one stats payload yields the USDT side and the Rial side converted to Toman`() {
        val quotes = NobitexMarketService.parseMarketStatsPayload(fixture("market_stats.json"))

        val btc = requireNotNull(quotes["BTC"])
        assertEquals("USDT side is kept as published", 53_299.25, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals("Rial side is divided by 10", 16_380_000_000.0, btc.priceToman ?: 0.0, 1e-3)
        assertEquals("the USDT change is exposed on its own", -10.87, btc.usdChangePct ?: 0.0, 1e-9)
        assertEquals("changePct keeps the Toman-side convention", -9.1, btc.changePct, 1e-9)
        assertEquals(60_121.43, btc.highUsd ?: 0.0, 1e-6)
        assertEquals(52_666.0, btc.lowUsd ?: 0.0, 1e-6)
        assertEquals(18_180_000_000.0, btc.highToman ?: 0.0, 1e-3)
        assertEquals(16_175_099_953.0, btc.lowToman ?: 0.0, 1e-3)
        assertEquals("the stats payload carries no observation time", 0L, btc.timestampMillis)

        val usdt = requireNotNull(quotes["USDT"])
        assertEquals(307_190.0, usdt.priceToman ?: 0.0, 1e-6)
        assertNull("USDT has no USDT pair of its own", usdt.priceUsd)

        val paxg = requireNotNull(quotes["PAXG"])
        assertEquals(3_721.0, paxg.priceUsd ?: 0.0, 1e-6)
        assertEquals(2.7, paxg.usdChangePct ?: 0.0, 1e-9)
        assertEquals(3_603.0, paxg.lowUsd ?: 0.0, 1e-6)
        assertEquals(3_712.7, quotes.getValue("XAUT").priceUsd ?: 0.0, 1e-6)
    }

    @Test
    fun `every requested asset is present and TON is never asked for`() {
        val quotes = NobitexMarketService.parseMarketStatsPayload(fixture("market_stats.json"))

        assertEquals(
            setOf("BTC", "ETH", "SOL", "BNB", "XRP", "DOGE", "PAXG", "XAUT", "USDT"),
            quotes.keys
        )
        assertFalse(
            "one unknown currency fails the whole request, and Nobitex does not list TON",
            "ton" in NobitexMarketService.STATS_SOURCE_CURRENCIES
        )
    }

    @Test
    fun `the InvalidCurrency failure, malformed and closed markets yield no quote`() {
        assertTrue(NobitexMarketService.parseMarketStatsPayload(fixture("market_stats_invalid_currency.json")).isEmpty())
        assertTrue(NobitexMarketService.parseMarketStatsPayload("").isEmpty())
        assertTrue(NobitexMarketService.parseMarketStatsPayload("not json").isEmpty())
        assertTrue(NobitexMarketService.parseMarketStatsPayload("""{"status":"ok"}""").isEmpty())
        val closed = """{"status":"ok","stats":{"btc-usdt":{"isClosed":true,"latest":"50000","dayChange":"1"},""" +
            """"eth-usdt":{"isClosed":false,"latest":"0","dayChange":"1"}}}"""
        assertTrue(NobitexMarketService.parseMarketStatsPayload(closed).isEmpty())
    }

    @Test
    fun `fetchMarketStats builds the documented URL with the fixed currency list`() = runBlocking {
        val requested = mutableListOf<String>()

        val quotes = NobitexMarketService(recordingClient(fixture("market_stats.json"), requested))
            .fetchMarketStats()

        assertEquals(listOf(STATS_URL), requested)
        assertEquals(9, quotes.size)
    }

    @Test
    fun `a live-config stats URL with placeholders wins over the default`() = runBlocking {
        val requested = mutableListOf<String>()
        assertTrue(
            LiveConfigRegistry.applyConfig(
                RemoteAppConfig(
                    endpoints = RemoteEndpointsConfig(
                        nobitexStatsUrl = "https://mirror.nobitex.example.com/stats?src={src}&dst={dst}"
                    )
                )
            )
        )

        NobitexMarketService(recordingClient(fixture("market_stats.json"), requested)).fetchMarketStats()

        assertEquals(
            listOf("https://mirror.nobitex.example.com/stats?src=btc,eth,sol,bnb,xrp,doge,paxg,xaut,usdt&dst=usdt,rls"),
            requested
        )
    }

    @Test
    fun `a USDT-quoted UDF series is kept in USDT instead of being divided as Rial`() = runBlocking {
        val requested = mutableListOf<String>()

        val points = NobitexMarketService(recordingClient(fixture("udf_history_paxgusdt.json"), requested))
            .fetchUdfHistory(
                symbol = "PAXGUSDT",
                range = TimeRange.H24,
                fromSec = 1_796_209_792L,
                toSec = 1_796_296_192L,
                category = AssetCategory.GOLD,
                spikeThresholdPct = 0.0
            )

        assertEquals(1, requested.size)
        assertTrue(requested.single().contains("symbol=PAXGUSDT&resolution=60"))
        assertTrue("got ${points.size} points", points.size >= 20)
        assertEquals(3_721.0, points.last().priceToman, 1e-6)
        assertTrue(points.all { it.priceToman in 3_000.0..4_500.0 })
        assertEquals(1.0, NobitexMarketService.udfDivisorFor("PAXGUSDT"), 0.0)
        assertEquals(10.0, NobitexMarketService.udfDivisorFor("BTCIRT"), 0.0)
        assertNotNull(NobitexMarketService.parseUdfPayload(fixture("udf_history.json")).lastOrNull())
    }
}

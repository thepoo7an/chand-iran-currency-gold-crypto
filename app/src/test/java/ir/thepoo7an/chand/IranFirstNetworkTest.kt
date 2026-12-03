package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.IranFirstPolicy
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.LiveFetchBudget
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.OilApiService
import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Iran first" (draft PR hark/iran-first): on an Iranian IP the Iranian sources must render the screen
 * without waiting for filtered foreign hosts, foreign hosts must fail fast and cool down, Nobitex stats and
 * Wallex markets (no observation time in their payloads) are stamped with the response time, and TGJU's
 * Brent row keeps oil available when every foreign oil source is filtered.
 *
 * Fixtures are real responses: `tgju/ajax_oil_brent.json` is an excerpt (four rows, values unchanged) of
 * `call5.tgju.org/ajax.json` saved 2026-12-03 11:51 UTC; the others are the existing provider fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class IranFirstNetworkTest {

    private companion object {
        const val DATE_HEADER = "Thu, 03 Dec 2026 11:51:41 GMT"
        const val DATE_MILLIS = 1_796_298_701_000L

        /** `ts` of the real `oil_brent` row ("2026-12-03 15:20:52", Tehran). */
        const val BRENT_TS = 1_796_298_652_000L

        fun fixture(path: String): String = requireNotNull(
            IranFirstNetworkTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }
    }

    private val release = CountDownLatch(1)

    @Before
    fun setUp() {
        LiveConfigRegistry.resetToDefault()
    }

    @After
    fun tearDown() {
        release.countDown()
        LiveConfigRegistry.resetToDefault()
    }

    // ------------------------------------------------------------------ host policy

    @Test
    fun `Iranian market hosts are domestic and everything else is foreign`() {
        listOf("api.wallex.ir", "apiv2.nobitex.ir", "api.nobitex.ir", "api.bitpin.ir", "call5.tgju.org", "api.tgju.org", "API.WALLEX.IR.")
            .forEach { assertTrue(it, IranFirstPolicy.isDomesticHost(it)) }
        listOf("api.binance.com", "api.coingecko.com", "cdn.jsdelivr.net", "raw.githubusercontent.com", "api.gold-api.com", "notatgju.org", "ir.example.com", "")
            .forEach { assertFalse(it, IranFirstPolicy.isDomesticHost(it)) }
    }

    @Test
    fun `only foreign non-updater hosts get the short timeouts`() {
        assertTrue(IranFirstPolicy.isFastFailHost("api.binance.com"))
        assertTrue(IranFirstPolicy.isFastFailHost("query1.finance.yahoo.com"))
        assertTrue(IranFirstPolicy.isFastFailHost("raw.githubusercontent.com"))
        assertFalse("domestic", IranFirstPolicy.isFastFailHost("api.wallex.ir"))
        assertFalse("updater API", IranFirstPolicy.isFastFailHost("api.github.com"))
        assertFalse("APK download", IranFirstPolicy.isFastFailHost("github.com"))
        assertFalse("APK download", IranFirstPolicy.isFastFailHost("release-assets.githubusercontent.com"))
        assertFalse("APK download", IranFirstPolicy.isFastFailHost("objects.githubusercontent.com"))
    }

    /** Records the timeouts a request reaches the network with, behind the shared client's interceptors. */
    private fun timeoutsFor(url: String): Pair<Int, Int> {
        var seen = 0 to 0
        val client = NetworkConfig.sharedClient.newBuilder()
            .addInterceptor(Interceptor { chain ->
                seen = chain.connectTimeoutMillis() to chain.readTimeoutMillis()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody(null))
                    .build()
            })
            .build()
        client.newCall(Request.Builder().url(url).build()).execute().close()
        return seen
    }

    @Test
    fun `the shared client shortens a foreign host's connect and read timeouts and leaves the rest alone`() {
        assertEquals(
            IranFirstPolicy.FOREIGN_CONNECT_TIMEOUT_MILLIS to IranFirstPolicy.FOREIGN_READ_TIMEOUT_MILLIS,
            timeoutsFor("https://api.binance.com/api/v3/ticker/24hr")
        )
        val defaults = (NetworkConfig.CONNECT_TIMEOUT_SEC * 1000L).toInt() to (NetworkConfig.READ_TIMEOUT_SEC * 1000L).toInt()
        assertEquals("domestic keeps the profile", defaults, timeoutsFor("https://api.wallex.ir/v1/markets"))
        assertEquals("the updater keeps its own", defaults, timeoutsFor("https://github.com/thepoo7an/x/releases"))
    }

    @Test
    fun `a foreign host that could not be reached is not retried, a domestic one is`() {
        assertFalse(IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", ConnectException("refused")))
        assertFalse(IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", UnknownHostException("x")))
        assertFalse(IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", SocketTimeoutException("connect timed out")))
        assertTrue("a read timeout is not filtering", IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", SocketTimeoutException("Read timed out")))
        assertTrue(IranFirstPolicy.shouldRetryNetworkFailure("api.wallex.ir", ConnectException("refused")))
    }

    private fun refusingClient(attempts: AtomicInteger): OkHttpClient = NetworkConfig.sharedClient.newBuilder()
        .addInterceptor(Interceptor {
            attempts.incrementAndGet()
            throw ConnectException("Connection refused")
        })
        .build()

    @Test
    fun `executeGetWithRetry gives up on an unreachable foreign host after one attempt`() = runBlocking {
        val foreign = AtomicInteger(0)
        val domestic = AtomicInteger(0)

        val f = NetworkConfig.executeGetWithRetry(
            client = refusingClient(foreign),
            url = "https://api.binance.com/api/v3/ticker/24hr",
            profile = NetworkConfig.RequestProfile.FAST_QUOTE
        )
        val d = NetworkConfig.executeGetWithRetry(
            client = refusingClient(domestic),
            url = "https://api.wallex.ir/v1/markets",
            profile = NetworkConfig.RequestProfile.FAST_QUOTE
        )

        assertTrue(f is NetworkOutcome.Failure)
        assertTrue(d is NetworkOutcome.Failure)
        assertEquals("foreign: one attempt", 1, foreign.get())
        assertEquals("domestic: the profile's retry", NetworkConfig.RequestProfile.FAST_QUOTE.defaultMaxAttempts, domestic.get())
    }

    @Test
    fun `a foreign provider cools down after two unreachable cycles, an Iranian one after three`() {
        assertEquals(2, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(ProviderHealth.BINANCE))
        assertEquals(2, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(ProviderHealth.OIL_YAHOO))
        assertEquals(3, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(ProviderHealth.WALLEX))
        assertEquals(3, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(ProviderHealth.TGJU))

        var now = 1_800_000_000_000L
        val registry = ProviderHealthRegistry(clock = { now })
        repeat(2) {
            now += 60_000L
            registry.beginCycle()
            registry.recordFailure(ProviderHealth.BINANCE, ProviderFailureKind.UNREACHABLE, now)
            registry.recordFailure(ProviderHealth.WALLEX, ProviderFailureKind.UNREACHABLE, now)
            registry.finishCycle(deviceOnline = true)
        }

        assertTrue("Binance is set aside", registry.isCoolingDown(ProviderHealth.BINANCE, now))
        assertEquals(now + ProviderCooldownPolicy.UNREACHABLE_COOLDOWN_MILLIS, registry.record(ProviderHealth.BINANCE).cooldownUntilMillis)
        assertFalse("Wallex still has a strike left", registry.isCoolingDown(ProviderHealth.WALLEX, now))
    }

    // ------------------------------------------------------------------ live budget ordering

    @Test
    fun `foreign sources get only the grace once the Iranian essentials are in`() {
        val budget = LiveFetchBudget(quotesMillis = 12_000L, extrasMillis = 15_000L, foreignGraceMillis = 3_500L)
        val start = 1_000_000_000L
        val quotesDeadline = start + 12_000L * 1_000_000L
        val domesticDone = start + 1_000L * 1_000_000L

        assertEquals(domesticDone + 3_500L * 1_000_000L, budget.foreignDeadlineNanos(quotesDeadline, domesticDone, domesticReady = true))
        assertEquals("not ready: the whole budget", quotesDeadline, budget.foreignDeadlineNanos(quotesDeadline, domesticDone, domesticReady = false))
        val late = start + 11_000L * 1_000_000L
        assertEquals("never past the normal deadline", quotesDeadline, budget.foreignDeadlineNanos(quotesDeadline, late, domesticReady = true))
        assertEquals(
            domesticDone + 6_500L * 1_000_000L,
            budget.foreignDeadlineNanos(start + 15_000L * 1_000_000L, domesticDone, true, extraGraceMillis = 3_000L)
        )
        assertTrue(LiveFetchBudget.DEFAULT_FOREIGN_GRACE_MILLIS > IranFirstPolicy.FOREIGN_CONNECT_TIMEOUT_MILLIS)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `the foreign grace cannot be negative`() {
        LiveFetchBudget(foreignGraceMillis = -1L)
    }

    /** Answers Iranian hosts from the recorded fixtures at once; every foreign host hangs like a black hole. */
    private fun iranianNetworkClient(foreignRequests: AtomicInteger): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val url = chain.request().url
            val host = url.host
            val path = url.encodedPath
            val body = when {
                host == "call5.tgju.org" -> fixture("tgju/ajax.json")
                host == "api.tgju.org" -> fixture("tgju/summary_table.json")
                host == "api.wallex.ir" && path.startsWith("/v1/markets") -> fixture("wallex/markets.json")
                host == "api.wallex.ir" && path.startsWith("/v1/udf/history") -> fixture("wallex/udf_history.json")
                host == "api.bitpin.ir" && "candles" in path -> fixture("bitpin/candles_paxg_usdt_1h.json")
                host == "api.bitpin.ir" -> fixture("bitpin/tickers.json")
                host == "apiv2.nobitex.ir" && path.startsWith("/market/stats") -> fixture("nobitex/market_stats.json")
                host == "apiv2.nobitex.ir" && path.startsWith("/v3/orderbook") -> fixture("nobitex/orderbook_v3.json")
                host == "apiv2.nobitex.ir" && "PAXGUSDT" in url.toString() -> fixture("nobitex/udf_history_paxgusdt.json")
                host == "apiv2.nobitex.ir" -> fixture("nobitex/udf_history.json")
                else -> null
            }
            if (body == null) {
                foreignRequests.incrementAndGet()
                release.await(60, TimeUnit.SECONDS)
                throw IOException("released by the test")
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody(null))
                .build()
        })
        .build()

    @Test
    fun `with every foreign host black-holed the refresh publishes Iranian prices long before its budget`() = runBlocking {
        val foreign = AtomicInteger(0)
        val health = ProviderHealthRegistry()
        val budget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L, foreignGraceMillis = 300L)
        val source = MarketRemoteDataSource(client = iranianNetworkClient(foreign), health = health, liveBudget = budget)

        health.beginCycle()
        val started = System.nanoTime()
        val result = withContext(Dispatchers.Default) {
            withTimeout(30_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000L

        assertTrue("foreign hosts were really contacted", foreign.get() > 0)
        assertTrue("published after $elapsedMillis ms, not after the 8 s quotes budget", elapsedMillis < 6_000L)
        assertTrue(result.freshness != DataFreshness.UNAVAILABLE)
        val usd = result.assets.firstOrNull { it.id == "USD" }
        assertNotNull("the Tehran dollar is there", usd)
        assertTrue(usd!!.priceToman > 0.0)
        assertTrue("an Iranian crypto price is there", result.assets.any { it.id == "BTC" && it.priceToman > 0.0 })
        assertEquals(
            "Binance was cut by the grace, recorded as a timeout",
            ProviderFailureKind.TIMEOUT,
            health.record(ProviderHealth.BINANCE).lastFailureKind
        )
    }

    // ------------------------------------------------------------------ response-time stamps

    @Test
    fun `responseTimestampMillis takes Date minus Age, else the local receive time`() {
        assertEquals(DATE_MILLIS - 5_000L, NetworkConfig.responseTimestampMillis(DATE_MILLIS, "5", 42L))
        assertEquals(DATE_MILLIS, NetworkConfig.responseTimestampMillis(DATE_MILLIS, null, 42L))
        assertEquals("garbage Age is ignored", DATE_MILLIS, NetworkConfig.responseTimestampMillis(DATE_MILLIS, "soon", 42L))
        assertEquals("absurd Age is ignored", DATE_MILLIS, NetworkConfig.responseTimestampMillis(DATE_MILLIS, "999999999", 42L))
        assertEquals("no Date: receive time", 42L, NetworkConfig.responseTimestampMillis(null, "5", 42L))
    }

    private fun redirectingClient(server: MockWebServer): OkHttpClient = NetworkConfig.sharedClient.newBuilder()
        .addInterceptor(Interceptor { chain ->
            val original = chain.request()
            val redirected = original.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
            chain.proceed(original.newBuilder().url(redirected).build())
        })
        .build()

    @Test
    fun `Nobitex stats and Wallex quotes are stamped with the response's Date minus Age`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setHeader("Date", DATE_HEADER).setHeader("Age", "4").setBody(fixture("nobitex/market_stats.json")))
            server.enqueue(MockResponse().setHeader("Date", DATE_HEADER).setBody(fixture("wallex/markets.json")))

            val stats = NobitexMarketService(redirectingClient(server)).fetchMarketStats()
            val wallex = WallexMarketService(redirectingClient(server)).fetchQuotes(nowMillis = 1L)

            assertTrue(stats.isNotEmpty())
            stats.values.forEach { assertEquals(DATE_MILLIS - 4_000L, it.timestampMillis) }
            assertTrue(wallex.isNotEmpty())
            wallex.values.forEach { assertEquals(DATE_MILLIS, it.timestampMillis) }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `without a Date header the stamp is the local receive time, never zero`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(fixture("nobitex/market_stats.json").toResponseBody(null))
                    .build()
            })
            .build()
        val before = System.currentTimeMillis()

        val stats = NobitexMarketService(client).fetchMarketStats()

        val after = System.currentTimeMillis()
        assertTrue(stats.isNotEmpty())
        stats.values.forEach { assertTrue("${it.timestampMillis} in [$before, $after]", it.timestampMillis in before..after) }
    }

    @Test
    fun `a bare parse still reports an unknown time and a payload's own time always wins`() {
        NobitexMarketService.parseMarketStatsPayload(fixture("nobitex/market_stats.json"))
            .values.forEach { assertEquals(0L, it.timestampMillis) }
        val own = """{"result":{"symbols":{"ETHTMN":{"baseAsset":"ETH","quoteAsset":"TMN","stats":{"lastPrice":"100","24h_ch":1.0},"updated_at":"2026-12-03T11:00:00Z"}}}}"""
        val eth = WallexMarketService.parseQuotesPayload(own, nowMillis = 1L, responseAtMillis = DATE_MILLIS).getValue("ETH")
        assertTrue("its own time, not the response time", eth.timestampMillis in 1L until DATE_MILLIS)
    }

    // ------------------------------------------------------------------ TGJU Brent

    private val filteredOil = OilApiService.OilMarketBatch(
        quotesByProvider = emptyMap(),
        failedProviders = setOf(OilApiService.SOURCE_YAHOO, OilApiService.SOURCE_CNBC),
        configuredProviders = listOf(OilApiService.SOURCE_YAHOO, OilApiService.SOURCE_CNBC)
    )

    @Test
    fun `TGJU's real Brent row keeps Brent live when every foreign oil source is filtered`() {
        val tgju = TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax_oil_brent.json"))
        val batch = OilApiService.withTgjuBrent(filteredOil, tgju)

        val snapshot = batch.quotesByProvider.getValue(OilApiService.SOURCE_TGJU).getValue("BRENT")
        assertEquals(93.5579, snapshot.priceUsd ?: 0.0, 1e-6)
        assertEquals("USD", snapshot.currency)
        assertEquals("dt=low makes it a fall", -1.93, snapshot.change24hPct ?: 0.0, 1e-9)
        assertEquals(95.89, snapshot.high24hUsd ?: 0.0, 1e-6)
        assertEquals(93.49, snapshot.low24hUsd ?: 0.0, 1e-6)
        assertEquals(BRENT_TS, snapshot.sourceTimestampMillis)

        val assets = MarketPriceMapper.mapOilAssets(
            batch = batch,
            usdToman = 294_050.0,
            usdBasisFreshness = DataFreshness.LIVE,
            cachedAssetsById = emptyMap(),
            nowMillis = BRENT_TS + 60_000L
        )
        val brent = assets.first { it.id == "BRENT" }
        assertEquals(93.5579, brent.priceUsd ?: 0.0, 1e-6)
        assertEquals(DataFreshness.LIVE, brent.freshness)
        val wti = assets.first { it.id == "WTI" }
        assertTrue("TGJU never prices WTI", wti.candidates.none { it.sourceName == OilApiService.SOURCE_TGJU })
    }

    @Test
    fun `TGJU failing or publishing no Brent adds nothing`() {
        val failed = OilApiService.withTgjuBrent(filteredOil, emptyMap())
        assertTrue(OilApiService.SOURCE_TGJU in failed.failedProviders)
        assertTrue(failed.quotesByProvider.isEmpty())

        val noBrent = OilApiService.withTgjuBrent(
            filteredOil,
            TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax.json"))
        )
        assertFalse(OilApiService.SOURCE_TGJU in noBrent.failedProviders)
        assertTrue(noBrent.quotesByProvider.isEmpty())
        assertEquals(1, noBrent.configuredProviders.count { it == OilApiService.SOURCE_TGJU })
    }
}

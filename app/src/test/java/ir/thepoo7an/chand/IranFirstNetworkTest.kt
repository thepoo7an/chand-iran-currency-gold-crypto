package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.network.ForeignFxCrossRateService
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
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Iran first": on an Iranian IP the Iranian sources (Wallex, Bitpin, Nobitex) render the screen
 * without waiting for filtered foreign hosts, foreign hosts fail fast and cool down, and Nobitex stats
 * and Wallex markets (no observation time in their payloads) are stamped with the response time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class IranFirstNetworkTest {

    private companion object {
        const val DATE_HEADER = "Thu, 03 Dec 2026 11:51:41 GMT"
        const val DATE_MILLIS = 1_796_298_701_000L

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
        listOf("api.wallex.ir", "apiv2.nobitex.ir", "api.nobitex.ir", "api.bitpin.ir", "API.WALLEX.IR.")
            .forEach { assertTrue(it, IranFirstPolicy.isDomesticHost(it)) }
        listOf("api.binance.com", "api.coingecko.com", "cdn.jsdelivr.net", "raw.githubusercontent.com", "api.gold-api.com", "call5.tgju.org", "api.tgju.org", "ir.example.com", "")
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
    fun `a foreign host is not retried when it is unreachable or timed out, a domestic one is`() {
        assertFalse(IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", ConnectException("refused")))
        assertFalse(IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", UnknownHostException("x")))
        assertFalse(
            IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", SocketTimeoutException("connect timed out"))
        )
        // A filtered foreign host does not refuse, it black-holes: a read/TLS-handshake timeout is the same
        // situation, and the 3 s / 4 s foreign window is already spent when it fires. The old answer here was
        // "retry", which cost the 1.7.1 field report a three-fold wait on every foreign stall.
        assertFalse(
            "a foreign read timeout is a black hole, not a slow server",
            IranFirstPolicy.shouldRetryNetworkFailure("api.binance.com", SocketTimeoutException("Read timed out"))
        )
        assertFalse(
            "the whole-call timeout is the same verdict",
            IranFirstPolicy.shouldRetryNetworkFailure(
                "api.binance.com",
                InterruptedIOException("timeout")
            )
        )
        assertTrue(IranFirstPolicy.shouldRetryNetworkFailure("api.wallex.ir", ConnectException("refused")))
        assertTrue(
            "a domestic read timeout may be a slow provider",
            IranFirstPolicy.shouldRetryNetworkFailure("api.wallex.ir", SocketTimeoutException("Read timed out"))
        )
    }

    @Test
    fun `an instant DNS answer is final on every host, a slow one keeps its retry`() {
        // 117 failures in the 1.7.1 report ended in <= 10 ms with no status, and 86 retries were spent on them:
        // the resolver had already answered, and 250 ms later it answers the same way.
        assertFalse(
            "domestic, instant DNS: no retry",
            IranFirstPolicy.shouldRetryNetworkFailure("api.bitpin.ir", UnknownHostException("no host"), 3L)
        )
        assertFalse(
            "foreign, instant DNS: no retry",
            IranFirstPolicy.shouldRetryNetworkFailure("cdn.jsdelivr.net", UnknownHostException("no host"), 0L)
        )
        assertTrue(
            "a DNS failure that took real time is still worth the profile's retry",
            IranFirstPolicy.shouldRetryNetworkFailure(
                "api.bitpin.ir",
                UnknownHostException("no host"),
                IranFirstPolicy.INSTANT_DNS_FAILURE_MILLIS + 1
            )
        )
        assertTrue(
            "an unmeasured DNS failure falls back to the profile's retry instead of guessing",
            IranFirstPolicy.shouldRetryNetworkFailure("api.bitpin.ir", UnknownHostException("no host"))
        )
        assertTrue(
            "the rule is about DNS only: an instant refused connection is a different situation",
            IranFirstPolicy.shouldRetryNetworkFailure("api.bitpin.ir", ConnectException("refused"), 2L)
        )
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
    fun `a foreign read timeout costs one attempt, end to end`() = runBlocking {
        // The policy function is pinned above; this proves the retry loop actually asks it, through the real
        // transport. A read timeout's verdict does not depend on how long the attempt took (only an
        // UnknownHostException is judged by its measured time - the instant-DNS test below covers that), so
        // the interceptor fails at once instead of stalling the test thread for a fixed time first.
        val attempts = AtomicInteger(0)
        val stallingClient = NetworkConfig.sharedClient.newBuilder()
            .addInterceptor(
                Interceptor {
                    attempts.incrementAndGet()
                    throw SocketTimeoutException("Read timed out")
                }
            )
            .build()

        val outcome = NetworkConfig.executeGetWithRetry(
            client = stallingClient,
            url = "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json",
            profile = NetworkConfig.RequestProfile.FAST_QUOTE
        )

        assertTrue(outcome is NetworkOutcome.Failure)
        assertEquals("one attempt for a foreign timeout", 1, attempts.get())
    }

    @Test
    fun `an instant DNS failure on a domestic host costs one attempt, end to end`() = runBlocking {
        // The unit test above pins the rule; this proves the retry loop measures the attempt and hands the
        // number to the policy, instead of asking a function that cannot see it.
        val attempts = AtomicInteger(0)
        val dnsClient = NetworkConfig.sharedClient.newBuilder()
            .addInterceptor(
                Interceptor {
                    attempts.incrementAndGet()
                    throw UnknownHostException("api.bitpin.ir")
                }
            )
            .build()

        val outcome = NetworkConfig.executeGetWithRetry(
            client = dnsClient,
            url = "https://api.bitpin.ir/api/v1/mkt/tickers/",
            profile = NetworkConfig.RequestProfile.FAST_QUOTE
        )

        assertTrue(outcome is NetworkOutcome.Failure)
        assertEquals("one attempt for an instant DNS answer", 1, attempts.get())
    }

    @Test
    fun `the only foreign providers are the two fiat cross-rate mirrors - every price provider is Iranian`() {
        assertEquals(
            setOf(ForeignFxCrossRateService.PROVIDER_PRIMARY, ForeignFxCrossRateService.PROVIDER_FALLBACK),
            IranFirstPolicy.FOREIGN_PROVIDER_IDS
        )
        // TGJU is Iranian too (owner exception 2026-11-27, coins only) even though its host keeps the fast-fail
        // timeouts: it is a provider inside Iran, so it earns the domestic three-strike rule, not the two-strike one.
        listOf(ProviderHealth.WALLEX, ProviderHealth.BITPIN, ProviderHealth.NOBITEX, ProviderHealth.TGJU).forEach { id ->
            assertFalse(IranFirstPolicy.isForeignProvider(id))
            assertEquals(3, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(id))
        }
        IranFirstPolicy.FOREIGN_PROVIDER_IDS.forEach { id ->
            assertTrue(IranFirstPolicy.isForeignProvider(id))
            assertEquals(2, ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(id))
        }
    }

    /** Every URL the interceptor was asked for, so a failure can say *what* was (not) contacted. */
    private val requestedUrls = java.util.concurrent.ConcurrentLinkedQueue<String>()

    /** Answers Iranian hosts from the recorded fixtures at once; every foreign host hangs like a black hole. */
    private fun iranianNetworkClient(
        foreignRequests: AtomicInteger,
        fxRequests: AtomicInteger = AtomicInteger(0),
        /** Calls to the Iranian coin board. Counted apart from [foreignRequests] on purpose. */
        tgjuRequests: AtomicInteger = AtomicInteger(0)
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val url = chain.request().url
            requestedUrls += url.toString()
            val host = url.host
            // Counted here, not in the fall-through branch: the board is *answered* from a fixture below, and
            // an assertion that a host was asked must not depend on whether the fixture existed.
            if (host.endsWith("tgju.org")) tgjuRequests.incrementAndGet()
            val path = url.encodedPath
            val body = when {
                host == "api.wallex.ir" && path.startsWith("/v1/markets") -> fixture("wallex/markets.json")
                host == "api.wallex.ir" && path.startsWith("/v1/udf/history") -> fixture("wallex/udf_history.json")
                host == "api.bitpin.ir" && "candles" in path -> fixture("bitpin/candles_paxg_usdt_1h.json")
                host == "api.bitpin.ir" -> fixture("bitpin/tickers.json")
                host == "apiv2.nobitex.ir" && path.startsWith("/market/stats") -> fixture("nobitex/market_stats.json")
                host == "apiv2.nobitex.ir" && path.startsWith("/v3/orderbook") -> fixture("nobitex/orderbook_v3.json")
                host == "apiv2.nobitex.ir" && "PAXGUSDT" in url.toString() -> fixture("nobitex/udf_history_paxgusdt.json")
                host == "apiv2.nobitex.ir" -> fixture("nobitex/udf_history.json")
                // Owner exception 2026-11-27 (docs/iran-first.md, "Coins"): the five CBI coins come from TGJU,
                // an Iranian source that is deliberately kept out of the domestic fast-fail list. Its recorded
                // board is served here so the refresh is complete, and it is never counted as foreign.
                host == "call5.tgju.org" && "ajax.json" in path -> fixture("tgju/ajax_coins.json")
                else -> null
            }
            if (body == null) {
                // The fiat cross-rate mirrors are the one allowed foreign price host; they black-hole here
                // too, so the refresh must still publish on time without them.
                if (IranFirstPolicy.isFiatCrossRateHost(host)) {
                    fxRequests.incrementAndGet()
                } else {
                    foreignRequests.incrementAndGet()
                }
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
    fun `a full refresh contacts only Iranian hosts and publishes Iranian prices`() = runBlocking {
        val foreign = AtomicInteger(0)
        val tgju = AtomicInteger(0)
        val health = ProviderHealthRegistry()
        val budget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L)
        val source = MarketRemoteDataSource(
            client = iranianNetworkClient(foreign, tgjuRequests = tgju),
            health = health,
            liveBudget = budget
        )

        health.beginCycle()
        val result = withContext(Dispatchers.Default) {
            withTimeout(30_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }

        assertEquals("no foreign host other than the fiat cross-rate mirrors is ever asked", 0, foreign.get())
        assertTrue(
            "the coin board was asked exactly like an Iranian source; asked=${requestedUrls.toList()} " +
                "coins=${result.assets.filter { it.id.startsWith("COIN") }.map { it.id + "/" + it.sourceLabel + "/" + it.freshness }}",
            tgju.get() >= 1
        )
        assertTrue(result.freshness != DataFreshness.UNAVAILABLE)
        val usd = result.assets.firstOrNull { it.id == "USD" }
        assertNotNull("the Tehran dollar is there", usd)
        assertTrue(usd!!.priceToman > 0.0)
        assertTrue("an Iranian crypto price is there", result.assets.any { it.id == "BTC" && it.priceToman > 0.0 })
        assertTrue("TON and WTI are gone", result.assets.none { it.id == "TON" || it.id == "WTI" })
        assertTrue("the dollar row carries the live Iranian USDT free-market sparkline", usd.sparkline.isNotEmpty())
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

    // ------------------------------------------------------------------ oil availability

    @Test
    fun `empty oil batch preserves cached Brent when available and returns unavailable with no fabrication when empty`() {
        val assetsNoCache = MarketPriceMapper.mapOilAssets(
            batch = OilApiService.EMPTY_BATCH,
            usdToman = 294_050.0,
            usdBasisFreshness = DataFreshness.LIVE,
            cachedAssetsById = emptyMap(),
            nowMillis = DATE_MILLIS + 60_000L
        )
        val brentUnavailable = assetsNoCache.first { it.id == "BRENT" }
        assertEquals(DataFreshness.UNAVAILABLE, brentUnavailable.freshness)
        assertEquals(0.0, brentUnavailable.priceToman, 0.0)
        assertTrue("WTI has no Iranian source and is not in the catalog", assetsNoCache.none { it.id == "WTI" })

        val cachedBrent = brentUnavailable.copy(
            priceToman = 27_508_377.5,
            priceUsd = 93.55,
            freshness = DataFreshness.LIVE,
            sourceLabel = "Cached",
            updatedAtMillis = DATE_MILLIS
        )
        val assetsWithCache = MarketPriceMapper.mapOilAssets(
            batch = OilApiService.EMPTY_BATCH,
            usdToman = 294_050.0,
            usdBasisFreshness = DataFreshness.LIVE,
            cachedAssetsById = mapOf("BRENT" to cachedBrent),
            nowMillis = DATE_MILLIS + 60_000L
        )
        val brentCached = assetsWithCache.first { it.id == "BRENT" }
        assertEquals(DataFreshness.CACHED, brentCached.freshness)
        assertEquals(27_508_377.5, brentCached.priceToman, 0.01)
    }
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.BinanceMarketService
import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.CoinGeckoMarketService
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import ir.thepoo7an.chand.network.asyncWithinBudget
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * HTTP-level provider contract tests: every provider service is driven through its real OkHttp call
 * against a local [MockWebServer], so the whole path is exercised — URL building, the shared client's
 * headers and profile timeouts, `NetworkConfig.executeGetWithRetry` (retries, cooldown suppression,
 * failure recording) and the provider's own parser — instead of only the parser, as the fixture-based
 * `*ProviderContractTest` files do.
 *
 * **Test seam (no production change).** Live config deliberately rejects anything that is not a public
 * `https://` URL (`LiveConfigRegistry.isSafeHttpsUrl` refuses `localhost`, loopback and private IPs), and
 * that check must not be weakened for tests. So the services keep building their real production URLs,
 * and the injected [OkHttpClient] — already a constructor parameter of every service — carries a
 * test-only application interceptor that re-points each request's scheme/host/port at the mock server
 * while keeping its path and query. The same interceptor shortens the read timeout per call
 * (`Chain.withReadTimeout`) so the timeout cases take milliseconds instead of the profile's seconds.
 *
 * **Classification** (asserted here):
 * - 200 + usable payload → success, recorded only after the parse yielded something usable.
 * - 403 / 451 (also a Cloudflare-style HTML 403) → BLOCKED, not retried, 30-minute cooldown.
 * - 200 + Cloudflare challenge (`cf-mitigated: challenge`, or an HTML body with Cloudflare's challenge
 *   markers) → BLOCKED with the same 30-minute cooldown, not retried.
 * - 429 → RATE_LIMITED: not retried within the call; cooldown = `Retry-After` (seconds or HTTP-date)
 *   clamped to [1 min, 30 min], 5 minutes when absent; a manual refresh buys one attempt as for BLOCKED.
 * - 404 → UNKNOWN, not retried.
 * - 500 / 503 → HTTP_5XX after the profile's full retry budget, no cooldown.
 * - 200 + malformed / non-JSON / JSON without a usable price / an ordinary HTML page → MALFORMED.
 * - 200 + empty or blank body → EMPTY, not retried, no cooldown.
 * - no response / stalled body past the read timeout → TIMEOUT (a read timeout, not UNREACHABLE).
 * - connection refused → UNREACHABLE; three cycles of it (two for a foreign provider) → 10-minute cooldown.
 * - a call the live-fetch budget cancels → TIMEOUT (no strike, no cooldown); a call cancelled for any
 *   other reason (the caller's own timeout, the screen going away) → nothing recorded at all.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class ProviderHttpContractTest(private val case: ProviderCase) {

    /** One provider endpoint as the app calls it, plus the fixture parse it must agree with. */
    class ProviderCase(
        private val label: String,
        val providerId: String,
        val fixturePath: String,
        /** Production path (and query start) the service must hit, e.g. `/v1/markets`. */
        val expectedPathPrefix: String,
        val profile: NetworkConfig.RequestProfile,
        val fetch: suspend (OkHttpClient, ProviderHealthRegistry) -> Any?,
        val parse: (String) -> Any?
    ) {
        override fun toString(): String = label
    }

    companion object {
        /** Fixed fetch time handed to the services and parsers, as in the fixture contract tests. */
        private const val NOW = 1_764_244_800_000L
        private const val FROM_SEC = 1_764_000_000L
        private const val TO_SEC = 1_764_260_000L

        /** The registry's clock; independent of [NOW] so a success stamp is unambiguous. */
        private const val CLOCK_START = 1_800_000_000_000L

        /**
         * `Date` header every mocked answer carries (a real server always sends one). Wallex markets and
         * Nobitex stats have no observation time in the payload, so their fetch path stamps quotes with it.
         */
        private const val MOCK_DATE_HEADER = "Thu, 03 Dec 2026 11:51:41 GMT"
        private const val MOCK_DATE_MILLIS = 1_796_298_701_000L

        /** Read timeout the test interceptor imposes; far below every profile's own timeout. */
        private const val SHORT_READ_TIMEOUT_MS = 300

        private val SPIKE = MarketValidationConfig.HISTORY_SPIKE_THRESHOLD_PCT

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): Collection<Array<Any>> = listOf(
            ProviderCase(
                label = "Wallex markets",
                providerId = ProviderHealth.WALLEX,
                fixturePath = "fixtures/wallex/markets.json",
                expectedPathPrefix = "/v1/markets",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> WallexMarketService(c, h).fetchQuotes(NOW) },
                parse = { WallexMarketService.parseQuotesPayload(it, NOW, responseAtMillis = MOCK_DATE_MILLIS) }
            ),
            ProviderCase(
                label = "Wallex markets (legacy result.markets shape)",
                providerId = ProviderHealth.WALLEX,
                fixturePath = "fixtures/wallex/markets_legacy.json",
                expectedPathPrefix = "/v1/markets",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> WallexMarketService(c, h).fetchQuotes(NOW) },
                parse = { WallexMarketService.parseQuotesPayload(it, NOW, responseAtMillis = MOCK_DATE_MILLIS) }
            ),
            ProviderCase(
                label = "Wallex UDF history",
                providerId = ProviderHealth.WALLEX,
                fixturePath = "fixtures/wallex/udf_history.json",
                expectedPathPrefix = "/v1/udf/history?symbol=USDTTMN",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    WallexMarketService(c, h).fetchUdfHistory(
                        "USDTTMN", TimeRange.D7, FROM_SEC, TO_SEC, AssetCategory.CRYPTO, SPIKE
                    )
                },
                parse = { WallexMarketService.parseUdfPayload(it, SPIKE) }
            ),
            ProviderCase(
                label = "Nobitex orderbook",
                providerId = ProviderHealth.NOBITEX,
                fixturePath = "fixtures/nobitex/orderbook_v3.json",
                expectedPathPrefix = "/v3/orderbook/USDTIRT",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> NobitexMarketService(c, h).fetchOrderbookQuote(nowMillis = NOW) },
                parse = { NobitexMarketService.parseOrderbookPayload(it, NOW) }
            ),
            ProviderCase(
                label = "Nobitex UDF history",
                providerId = ProviderHealth.NOBITEX,
                fixturePath = "fixtures/nobitex/udf_history.json",
                expectedPathPrefix = "/market/udf/history?symbol=BTCIRT",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    NobitexMarketService(c, h).fetchUdfHistory(
                        "BTCIRT", TimeRange.D7, FROM_SEC, TO_SEC, AssetCategory.CRYPTO, SPIKE
                    )
                },
                parse = { NobitexMarketService.parseUdfPayload(it, SPIKE) }
            ),
            ProviderCase(
                label = "Nobitex market stats",
                providerId = ProviderHealth.NOBITEX,
                fixturePath = "fixtures/nobitex/market_stats.json",
                expectedPathPrefix = "/market/stats?srcCurrency=btc,eth,sol,bnb,xrp,doge,paxg,xaut,usdt&dstCurrency=usdt,rls",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> NobitexMarketService(c, h).fetchMarketStats() },
                parse = { NobitexMarketService.parseMarketStatsPayload(it, responseAtMillis = MOCK_DATE_MILLIS) }
            ),
            ProviderCase(
                label = "Nobitex UDF history (USDT pair)",
                providerId = ProviderHealth.NOBITEX,
                fixturePath = "fixtures/nobitex/udf_history_paxgusdt.json",
                expectedPathPrefix = "/market/udf/history?symbol=PAXGUSDT",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    NobitexMarketService(c, h).fetchUdfHistory(
                        "PAXGUSDT", TimeRange.H24, FROM_SEC, TO_SEC, AssetCategory.GOLD, SPIKE
                    )
                },
                parse = { NobitexMarketService.parseUdfPayload(it, SPIKE, divisor = 1.0) }
            ),
            ProviderCase(
                label = "Bitpin tickers",
                providerId = ProviderHealth.BITPIN,
                fixturePath = "fixtures/bitpin/tickers.json",
                expectedPathPrefix = "/api/v1/mkt/tickers/",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> BitpinMarketService(c, h).fetchQuotes(NOW) },
                parse = { BitpinMarketService.parseQuotesPayload(it, NOW) }
            ),
            ProviderCase(
                label = "Bitpin tickers (legacy markets shape)",
                providerId = ProviderHealth.BITPIN,
                fixturePath = "fixtures/bitpin/markets.json",
                expectedPathPrefix = "/api/v1/mkt/tickers/",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> BitpinMarketService(c, h).fetchQuotes(NOW) },
                parse = { BitpinMarketService.parseQuotesPayload(it, NOW) }
            ),
            ProviderCase(
                label = "Bitpin candles",
                providerId = ProviderHealth.BITPIN,
                fixturePath = "fixtures/bitpin/candles_paxg_usdt_1h.json",
                expectedPathPrefix = "/api/v1/mkt/candles/?symbol=PAXG_USDT",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    BitpinMarketService(c, h).fetchCandles(
                        "PAXG_USDT", TimeRange.H24, FROM_SEC, TO_SEC, AssetCategory.GOLD, SPIKE
                    )
                },
                parse = { BitpinMarketService.parseCandlesPayload(it, "1h", SPIKE) }
            ),
            ProviderCase(
                label = "TGJU ajax quotes",
                providerId = ProviderHealth.TGJU,
                fixturePath = "fixtures/tgju/ajax.json",
                expectedPathPrefix = "/ajax.json?t=$NOW",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> TgjuMarketService(c, h).fetchQuotes(NOW) },
                parse = { TgjuMarketService.parseQuotesPayload(it, NOW) }
            ),
            ProviderCase(
                label = "TGJU summary table",
                providerId = ProviderHealth.TGJU,
                fixturePath = "fixtures/tgju/summary_table.json",
                expectedPathPrefix = "/v1/market/indicator/summary-table-data/price_dollar_rl?length=35",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    TgjuMarketService(c, h).fetchTablePoints(
                        slug = "price_dollar_rl",
                        length = 35,
                        category = AssetCategory.FIAT,
                        range = TimeRange.M1,
                        spikeThresholdPct = SPIKE,
                        nowMillis = NOW
                    )
                },
                parse = { TgjuMarketService.parseTablePayload(it, slug = "price_dollar_rl", spikeThresholdPct = SPIKE) }
            ),
            ProviderCase(
                label = "Binance 24h ticker",
                providerId = ProviderHealth.BINANCE,
                fixturePath = "fixtures/binance/ticker_24hr.json",
                expectedPathPrefix = "/api/v3/ticker/24hr?symbols=",
                profile = NetworkConfig.RequestProfile.FAST_QUOTE,
                fetch = { c, h -> BinanceMarketService(c, h).fetchQuotes(NOW) },
                parse = { BinanceMarketService.parseQuotesPayload(it, NOW) }
            ),
            ProviderCase(
                label = "Binance klines",
                providerId = ProviderHealth.BINANCE,
                fixturePath = "fixtures/binance/klines.json",
                expectedPathPrefix = "/api/v3/klines?symbol=BTCUSDT",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    BinanceMarketService(c, h).fetchKlines("BTCUSDT", TimeRange.D7, AssetCategory.CRYPTO, SPIKE)
                },
                parse = { BinanceMarketService.parseKlinesPayload(it, SPIKE) }
            ),
            ProviderCase(
                label = "CoinGecko market chart",
                providerId = ProviderHealth.COINGECKO,
                fixturePath = "fixtures/coingecko/market_chart.json",
                expectedPathPrefix = "/api/v3/coins/bitcoin/market_chart",
                profile = NetworkConfig.RequestProfile.HISTORY,
                fetch = { c, h ->
                    CoinGeckoMarketService(c, h).fetchHistory("bitcoin", TimeRange.D7, AssetCategory.CRYPTO, SPIKE)
                },
                parse = { CoinGeckoMarketService.parseHistoryPayload(it, SPIKE) }
            )
        ).map { arrayOf<Any>(it) }

        private fun isEmptyResult(result: Any?): Boolean = when (result) {
            null -> true
            is Map<*, *> -> result.isEmpty()
            is Collection<*> -> result.isEmpty()
            else -> false
        }

        private const val CLOUDFLARE_CHALLENGE_HTML =
            "<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title></head>" +
                "<body><noscript>Enable JavaScript and cookies to continue</noscript></body></html>"

        private fun cloudflareResponse(code: Int): MockResponse = MockResponse()
            .setResponseCode(code)
            .setHeader("Server", "cloudflare")
            .setHeader("cf-mitigated", "challenge")
            .setHeader("CF-RAY", "8f0000000000abcd-FRA")
            .setHeader("Content-Type", "text/html; charset=UTF-8")
            .setBody(CLOUDFLARE_CHALLENGE_HTML)
    }

    private val clock = AtomicLong(CLOCK_START)
    private lateinit var health: ProviderHealthRegistry
    private lateinit var server: MockWebServer

    @Volatile
    private var respond: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(500) }

    @Volatile
    private var targetHost: String = "localhost"

    @Volatile
    private var targetPort: Int = 0

    @Volatile
    private var shortReadTimeout: Boolean = false

    @Before
    fun setUp() {
        LiveConfigRegistry.resetToDefault()
        health = ProviderHealthRegistry(clock = { clock.get() })
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                respond(request).setHeader("Date", MOCK_DATE_HEADER)
        }
        server.start()
        targetHost = server.hostName
        targetPort = server.port
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        LiveConfigRegistry.resetToDefault()
    }

    /**
     * The production client (shared headers, no cache) plus the test-only redirect. Each service builds
     * its profile client from it, so the profile's own timeouts still apply unless [shortReadTimeout].
     */
    private fun client(): OkHttpClient = NetworkConfig.sharedClient.newBuilder()
        .addInterceptor(Interceptor { chain ->
            val original = chain.request()
            val redirected = original.url.newBuilder()
                .scheme("http")
                .host(targetHost)
                .port(targetPort)
                .build()
            val adjustedChain = if (shortReadTimeout) {
                chain.withReadTimeout(SHORT_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } else {
                chain
            }
            adjustedChain.proceed(original.newBuilder().url(redirected).build())
        })
        .build()

    private fun fixture(): String = requireNotNull(
        ProviderHttpContractTest::class.java.classLoader?.getResourceAsStream(case.fixturePath)
    ) { "${case.fixturePath} is missing from the test resources" }
        .bufferedReader()
        .use { it.readText() }

    private fun fetch(): Any? = runBlocking { case.fetch(client(), health) }

    private fun record(): ProviderHealthRecord = health.record(case.providerId)

    private fun serve(response: () -> MockResponse) {
        respond = { response() }
    }

    // ---------------------------------------------------------------- 200

    @Test
    fun `a 200 with the recorded fixture gives the contract-test result and records a success`() {
        val body = fixture()
        val expected = case.parse(body)
        assertFalse("the fixture itself must parse to something usable", isEmptyResult(expected))
        serve { MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body) }

        val result = fetch()

        assertEquals(expected, result)
        assertEquals(1, server.requestCount)
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("GET", request.method)
        assertTrue(
            "requested ${request.path}, expected it to start with ${case.expectedPathPrefix}",
            request.path!!.startsWith(case.expectedPathPrefix)
        )
        assertEquals("the shared client's headers are sent", "application/json, text/plain, */*", request.getHeader("Accept"))
        assertEquals(CLOCK_START, record().lastSuccessAtMillis)
        assertNull(record().lastFailureKind)
        assertEquals(0L, record().cooldownUntilMillis)
    }

    @Test
    fun `a success is recorded only after a successful parse`() {
        val body = fixture()
        serve { MockResponse().setResponseCode(200).setBody(body) }
        fetch()
        assertEquals(CLOCK_START, record().lastSuccessAtMillis)

        // Later the provider still answers 200, but with a payload nothing can be parsed from.
        clock.addAndGet(60_000L)
        serve { MockResponse().setResponseCode(200).setBody("""{"unexpected":"shape"}""") }
        val result = fetch()

        assertTrue(isEmptyResult(result))
        assertEquals("a useless 200 must not move the success stamp", CLOCK_START, record().lastSuccessAtMillis)
        assertEquals(ProviderFailureKind.MALFORMED, record().lastFailureKind)
        assertEquals(CLOCK_START + 60_000L, record().lastFailureAtMillis)
    }

    @Test
    fun `a 200 with a malformed or unusable body is MALFORMED and never a success`() {
        val bodies = listOf(
            """{"result": {"markets": {""",
            "not json at all",
            "<html><body>502 Bad Gateway</body></html>",
            // A bare "Just a moment..." page with no Cloudflare signal at all is not treated as a challenge:
            // the detection is conservative, so it stays MALFORMED.
            CLOUDFLARE_CHALLENGE_HTML,
            "{}",
            "[]"
        )
        bodies.forEach { body ->
            val before = server.requestCount
            serve { MockResponse().setResponseCode(200).setBody(body) }

            val result = fetch()

            assertTrue("result from <$body>", isEmptyResult(result))
            assertEquals("<$body> is not retried", before + 1, server.requestCount)
            assertEquals("kind for <$body>", ProviderFailureKind.MALFORMED, record().lastFailureKind)
            assertEquals(0L, record().lastSuccessAtMillis)
            assertEquals(0L, record().cooldownUntilMillis)
        }
    }

    @Test
    fun `a 200 with an empty or blank body is EMPTY, not retried and without a cooldown`() {
        listOf("", "   \n").forEach { body ->
            val before = server.requestCount
            serve { MockResponse().setResponseCode(200).setBody(body) }

            val result = fetch()

            assertTrue(isEmptyResult(result))
            assertEquals("a blank 200 is not retried", before + 1, server.requestCount)
            assertEquals(ProviderFailureKind.EMPTY, record().lastFailureKind)
            assertEquals(0L, record().lastSuccessAtMillis)
            assertEquals(0L, record().cooldownUntilMillis)
        }
    }

    // ---------------------------------------------------------------- 4xx

    @Test
    fun `a 403 is BLOCKED, is not retried, and suppresses the provider for 30 minutes`() {
        serve { MockResponse().setResponseCode(403).setBody("""{"message":"forbidden"}""") }

        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.BLOCKED, record().lastFailureKind)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
        assertEquals(ProviderFailureKind.BLOCKED, record().cooldownReason)

        // While cooling down, the next cycle never touches the network.
        clock.addAndGet(5L * 60_000L)
        assertTrue(isEmptyResult(fetch()))
        assertEquals("a cooling provider is not contacted", 1, server.requestCount)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)

        // A manual refresh buys exactly one attempt; a second refusal re-arms the window from now.
        assertTrue(health.grantManualAttempts())
        assertTrue(isEmptyResult(fetch()))
        assertEquals(2, server.requestCount)
        assertEquals(clock.get() + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
        assertTrue(isEmptyResult(fetch()))
        assertEquals("the bypass is single-use", 2, server.requestCount)
    }

    @Test
    fun `a manual attempt that succeeds clears a BLOCKED cooldown`() {
        serve { MockResponse().setResponseCode(403) }
        fetch()
        assertTrue(health.isCoolingDown(case.providerId))

        clock.addAndGet(2L * 60_000L)
        val body = fixture()
        serve { MockResponse().setResponseCode(200).setBody(body) }
        assertTrue(health.grantManualAttempts())

        assertEquals(case.parse(body), fetch())
        assertEquals(2, server.requestCount)
        assertFalse(health.isCoolingDown(case.providerId))
        assertEquals(clock.get(), record().lastSuccessAtMillis)
        assertNull(record().cooldownReason)
    }

    @Test
    fun `a Cloudflare-style HTML 403 challenge is BLOCKED like any 403`() {
        serve { cloudflareResponse(403) }

        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.BLOCKED, record().lastFailureKind)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
    }

    @Test
    fun `a Cloudflare challenge served with 200 is BLOCKED with the 30-minute cooldown`() {
        serve { cloudflareResponse(200) }

        assertTrue(isEmptyResult(fetch()))
        assertEquals("a challenge is not retried", 1, server.requestCount)
        assertEquals(ProviderFailureKind.BLOCKED, record().lastFailureKind)
        assertEquals(ProviderFailureKind.BLOCKED, record().cooldownReason)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
        assertEquals(0L, record().lastSuccessAtMillis)

        // Cooling down exactly like a 403: the next cycle never touches the network.
        clock.addAndGet(60_000L)
        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a 200 challenge page recognised by its body alone is BLOCKED`() {
        val body = "<!DOCTYPE html><html><head><title>Just a moment...</title></head><body>" +
            "<script src=\"/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1?ray=8f00\"></script>" +
            "</body></html>"
        serve { MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=UTF-8").setBody(body) }

        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.BLOCKED, record().lastFailureKind)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
    }

    @Test
    fun `a 451 is BLOCKED and not retried`() {
        serve { MockResponse().setResponseCode(451).setBody("Unavailable For Legal Reasons") }

        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.BLOCKED, record().lastFailureKind)
        assertEquals(CLOCK_START + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
    }

    @Test
    fun `a 429 is RATE_LIMITED, is not retried, and honours Retry-After as the cooldown`() {
        serve {
            MockResponse().setResponseCode(429)
                .setHeader("Retry-After", "120")
                .setBody("""{"code":-1003,"msg":"Too many requests"}""")
        }

        assertTrue(isEmptyResult(fetch()))

        assertEquals("a 429 is not retried within the call", 1, server.requestCount)
        assertEquals(ProviderFailureKind.RATE_LIMITED, record().lastFailureKind)
        assertEquals(ProviderFailureKind.RATE_LIMITED, record().cooldownReason)
        assertEquals(CLOCK_START + 120_000L, record().cooldownUntilMillis)
        assertEquals(0L, record().lastSuccessAtMillis)
        assertEquals(0, record().consecutiveUnreachable)

        // While the window runs the provider is not contacted.
        clock.addAndGet(30_000L)
        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)

        // A manual refresh buys exactly one attempt, as for BLOCKED; another 429 re-arms the window.
        assertTrue(health.grantManualAttempts())
        assertTrue(isEmptyResult(fetch()))
        assertEquals(2, server.requestCount)
        assertEquals(clock.get() + 120_000L, record().cooldownUntilMillis)
        assertTrue(isEmptyResult(fetch()))
        assertEquals("the bypass is single-use", 2, server.requestCount)
        assertFalse("one grant per minute", health.grantManualAttempts())

        // Once the window is over the provider is tried again.
        clock.addAndGet(121_000L)
        assertTrue(isEmptyResult(fetch()))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a 429 without Retry-After cools down for the default five minutes`() {
        serve { MockResponse().setResponseCode(429) }

        assertTrue(isEmptyResult(fetch()))

        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.RATE_LIMITED, record().lastFailureKind)
        assertEquals(
            CLOCK_START + ProviderCooldownPolicy.RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS,
            record().cooldownUntilMillis
        )
    }

    @Test
    fun `a 429 with a tiny or huge Retry-After is clamped to one minute and thirty minutes`() {
        serve { MockResponse().setResponseCode(429).setHeader("Retry-After", "1") }
        fetch()
        assertEquals(CLOCK_START + ProviderCooldownPolicy.RATE_LIMIT_MIN_COOLDOWN_MILLIS, record().cooldownUntilMillis)

        clock.addAndGet(2L * 60_000L)
        serve { MockResponse().setResponseCode(429).setHeader("Retry-After", "86400") }
        fetch()
        assertEquals(clock.get() + ProviderCooldownPolicy.RATE_LIMIT_MAX_COOLDOWN_MILLIS, record().cooldownUntilMillis)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a 404 is UNKNOWN and not retried`() {
        serve { MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""") }

        assertTrue(isEmptyResult(fetch()))
        assertEquals(1, server.requestCount)
        assertEquals(ProviderFailureKind.UNKNOWN, record().lastFailureKind)
        assertEquals(0L, record().cooldownUntilMillis)
    }

    // ---------------------------------------------------------------- 5xx

    @Test
    fun `500 and 503 are HTTP_5XX after the profile's retries, with no cooldown`() {
        listOf(500, 503).forEach { code ->
            val before = server.requestCount
            serve { MockResponse().setResponseCode(code).setBody("upstream error") }

            assertTrue(isEmptyResult(fetch()))

            assertEquals("$code is retried", before + case.profile.defaultMaxAttempts, server.requestCount)
            assertEquals("kind for $code", ProviderFailureKind.HTTP_5XX, record().lastFailureKind)
            assertEquals(0L, record().cooldownUntilMillis)
            assertEquals(0L, record().lastSuccessAtMillis)
        }
    }

    @Test
    fun `a 5xx that recovers on the retry is a success`() {
        val body = fixture()
        var calls = 0
        respond = {
            calls++
            if (calls == 1) MockResponse().setResponseCode(503) else MockResponse().setResponseCode(200).setBody(body)
        }

        assertEquals(case.parse(body), fetch())
        assertEquals(2, server.requestCount)
        assertEquals(CLOCK_START, record().lastSuccessAtMillis)
        assertNull(record().lastFailureKind)
    }

    // ---------------------------------------------------------------- slow / unreachable

    @Test
    fun `no response within the read timeout is TIMEOUT`() {
        shortReadTimeout = true
        serve { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }

        assertTrue(isEmptyResult(fetch()))

        assertTrue(server.requestCount >= 1)
        assertEquals(ProviderFailureKind.TIMEOUT, record().lastFailureKind)
        assertEquals(0L, record().cooldownUntilMillis)
        assertEquals("a read timeout is not an unreachable strike", 0, record().consecutiveUnreachable)
    }

    @Test
    fun `a body that stalls past the read timeout is TIMEOUT and never a success`() {
        shortReadTimeout = true
        val body = fixture()
        serve {
            MockResponse().setResponseCode(200)
                .setBody(body)
                .setBodyDelay(1, TimeUnit.SECONDS)
        }

        assertTrue(isEmptyResult(fetch()))

        assertEquals(ProviderFailureKind.TIMEOUT, record().lastFailureKind)
        assertEquals(0L, record().lastSuccessAtMillis)
    }

    @Test
    fun `a call the live-fetch budget cancels is TIMEOUT, not an unreachable strike`() {
        serve { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }

        runBlocking {
            val call = asyncWithinBudget { case.fetch(client(), health) }
            delay(300L)
            call.cancelForBudget()
            call.deferred.join()
        }

        assertTrue("the request was really sent", server.requestCount >= 1)
        assertEquals(ProviderFailureKind.TIMEOUT, record().lastFailureKind)
        assertEquals(CLOCK_START, record().lastFailureAtMillis)
        assertEquals("not an unreachable strike", 0, record().consecutiveUnreachable)
        assertEquals(0L, record().cooldownUntilMillis)
        assertEquals(0L, record().lastSuccessAtMillis)
    }

    @Test
    fun `a call cancelled by its caller for any other reason records nothing`() {
        serve { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }

        val result = runBlocking { withTimeoutOrNull(300L) { case.fetch(client(), health) } }
        Thread.sleep(200L)

        assertNull("the budget cut the call short", result)
        assertEquals(ProviderHealthRecord(providerId = case.providerId), record())
    }

    @Test
    fun `a refused connection is UNREACHABLE and the provider's strike threshold opens the short cooldown`() {
        server.shutdown()

        // Three cycles for an Iranian provider, two for a foreign one (IranFirstPolicy).
        repeat(ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(case.providerId)) { cycle ->
            health.beginCycle()
            assertTrue(isEmptyResult(fetch()))
            assertEquals(ProviderFailureKind.UNREACHABLE, record().lastFailureKind)
            assertEquals(cycle + 1, record().consecutiveUnreachable)
        }

        assertEquals(CLOCK_START + ProviderCooldownPolicy.UNREACHABLE_COOLDOWN_MILLIS, record().cooldownUntilMillis)
        assertEquals(ProviderFailureKind.UNREACHABLE, record().cooldownReason)
        assertEquals(0L, record().lastSuccessAtMillis)
    }
}

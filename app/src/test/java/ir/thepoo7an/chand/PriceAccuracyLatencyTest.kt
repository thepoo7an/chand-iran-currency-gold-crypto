package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.AutoRefreshPolicy
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.model.RemoteEndpointsConfig
import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.ProviderParsing
import ir.thepoo7an.chand.network.RemoteConfigService
import ir.thepoo7an.chand.network.RemoteConfigSyncResult
import ir.thepoo7an.chand.network.SourceTimestampParsing
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Price accuracy and update latency (draft PR hark/price-accuracy).
 *
 * The `*_20261204.json` fixtures are trimmed **real** responses saved on Friday 2026-12-04 07:34 UTC
 * (11:04 Tehran, Iranian weekend) from `call5.tgju.org/ajax.json`, `apiv2.nobitex.ir/market/stats`,
 * `api.wallex.ir/v1/markets` and `api.bitpin.ir/api/v1/mkt/tickers/`; rows are copied unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class PriceAccuracyLatencyTest {

    private companion object {
        /** `Date` of the saved Nobitex/Wallex responses: Fri, 04 Dec 2026 07:34:30 GMT. */
        const val CAPTURE_MILLIS = 1_796_369_670_000L

        /** `ons` row: "2026-12-04 11:03:45" Tehran = 07:33:45 UTC. */
        const val ONS_TS = 1_796_369_625_000L

        fun fixture(path: String): String = requireNotNull(
            PriceAccuracyLatencyTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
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

    // ------------------------------------------------------------------ TGJU observation time

    @Test
    fun `a TGJU row not updated today is date-only, not observed at midnight`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax_weekend_20261204.json"))

        val usd = quotes.getValue("price_dollar_rl")
        assertEquals("Rial 2,940,500 -> Toman", 294_050.0, usd.priceToman, 1e-6)
        assertEquals("ts 2026-12-03 00:00:00 with t = ۱۲ آذر is synthetic", 0L, usd.timestampMillis)
        assertEquals("2026-12-03", usd.rawTimestamp)
        assertTrue(SourceTimestampParsing.isDateOnly(usd.rawTimestamp))
        listOf("geram18", "sekee", "price_eur").forEach { slug ->
            assertEquals("$slug is date-only on a Friday", 0L, quotes.getValue(slug).timestampMillis)
        }

        // Rows updated today keep their real time (t = "11:03:45" equals the time in ts).
        val ons = quotes.getValue("ons")
        assertEquals(ONS_TS, ons.timestampMillis)
        assertEquals("2026-12-04 11:03:45", ons.rawTimestamp)
        assertTrue(quotes.getValue("oil_brent").timestampMillis > 0L)
    }

    @Test
    fun `TGJU wall-clock times are read as UTC+0330 all year, including summer`() {
        // 2026-07-01 12:00 Tehran = 08:30 UTC: no daylight saving since 2022, whatever the device tzdata says.
        assertEquals(1_782_894_600_000L, ProviderParsing.parseTgjuTimestampMillis("2026-07-01 12:00:00"))
        assertEquals(ONS_TS, ProviderParsing.parseTgjuTimestampMillis("2026-12-04 11:03:45"))
    }

    // ------------------------------------------------------------------ units

    @Test
    fun `TGJU IQD is per one dinar and matches the FX cross rate`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax_weekend_20261204.json"))
        val usdToman = quotes.getValue("price_dollar_rl").priceToman
        val iqd = MarketPriceMapper.mapFiatAsset(
            spec = MarketPriceMapper.SUPPORTED_FIATS.first { it.id == "IQD" },
            usdToman = usdToman,
            usdChangePct = 0.0,
            tgjuQuote = quotes.getValue("price_iqd"),
            fxPerUsd = 1_516.127004, // open.er-api USD->IQD on 2026-12-04
            usdtSpark = emptyList(),
            nowMillis = CAPTURE_MILLIS
        )
        assertNotNull(iqd)
        assertEquals("1,941 Rial = 194.1 Toman per dinar", 194.1, iqd!!.priceToman, 1e-6)
        assertFalse("TGJU agrees with 294,050 / 1,516.1 = 193.9", iqd.disputed)

        val jpy = MarketPriceMapper.mapFiatAsset(
            spec = MarketPriceMapper.SUPPORTED_FIATS.first { it.id == "JPY" },
            usdToman = usdToman,
            usdChangePct = 0.0,
            tgjuQuote = quotes.getValue("price_jpy"),
            fxPerUsd = 160.740462,
            usdtSpark = emptyList(),
            nowMillis = CAPTURE_MILLIS
        )
        assertEquals("JPY stays per 100 yen: 1,889,250 Rial / 10 / 100", 1_889.25, jpy!!.priceToman, 1e-6)
    }

    // ------------------------------------------------------------------ USD vs USDT

    private fun liveUsdtInputs(): Triple<MarketPriceMapper.ExchangeQuote, MarketPriceMapper.ExchangeQuote, Pair<Double, Long>> {
        val wallex = WallexMarketService.parseQuotesPayload(
            fixture("wallex/markets_20261204.json"),
            responseAtMillis = CAPTURE_MILLIS
        ).getValue("USDT")
        val bitpin = BitpinMarketService.parseQuotesPayload(fixture("bitpin/tickers_20261204.json")).getValue("USDT")
        val nobitex = requireNotNull(
            MarketRemoteDataSource.nobitexUsdtFromStats(
                NobitexMarketService.parseMarketStatsPayload(fixture("nobitex/market_stats_20261204.json"), CAPTURE_MILLIS)
            )
        )
        return Triple(wallex, bitpin, nobitex)
    }

    @Test
    fun `Nobitex USDT comes from the stats usdt-rls row`() {
        val (_, _, nobitex) = liveUsdtInputs()
        assertEquals("latest 3,060,000 Rial", 306_000.0, nobitex.first, 1e-6)
        assertEquals(CAPTURE_MILLIS, nobitex.second)
    }

    @Test
    fun `the weekend USD-USDT spread is not a dispute, a tenfold unit error is`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax_weekend_20261204.json"))
        val (wallex, bitpin, nobitex) = liveUsdtInputs()

        val resolved = MarketPriceMapper.resolveFreeMarketUsd(
            tgjuUsdQuote = quotes.getValue("price_dollar_rl"),
            wallexUsdt = wallex,
            bitpinUsdt = bitpin,
            nobitexUsdtToman = nobitex.first,
            usdtSpark = emptyList(),
            tgjuTableFallbackDelta = null,
            lastKnownUsdToman = null,
            nowMillis = CAPTURE_MILLIS,
            nobitexTimestampMillis = nobitex.second
        )
        assertEquals(294_050.0, resolved.usdToman, 1e-6)
        // 3.9% USDT premium over Thursday's close: each side is ~1.9% from the pair's midpoint (< 3%).
        assertFalse(resolved.usdDisputed)
        // Bitpin's USDT_IRT last traded 11.5 h before the capture: excluded as stale, Wallex + Nobitex averaged.
        assertEquals((305_391.0 + 306_000.0) / 2.0, resolved.usdtToman, 1e-6)
        val bitpinRecord = resolved.usdtCandidates.first { it.sourceName == "Bitpin" }
        assertEquals(CandidateStatus.REJECTED, bitpinRecord.status)
        assertEquals(CandidateExclusionReason.STALE, bitpinRecord.exclusionReason)
        assertTrue(resolved.usdtCandidates.any { it.sourceName == "Nobitex" && it.status == CandidateStatus.INCLUDED })

        val tenfold = quotes.getValue("price_dollar_rl").let { it.copy(priceToman = it.priceToman * 10.0) }
        val unitError = MarketPriceMapper.resolveFreeMarketUsd(
            tgjuUsdQuote = tenfold,
            wallexUsdt = wallex,
            bitpinUsdt = bitpin,
            nobitexUsdtToman = nobitex.first,
            usdtSpark = emptyList(),
            tgjuTableFallbackDelta = null,
            lastKnownUsdToman = null,
            nowMillis = CAPTURE_MILLIS,
            nobitexTimestampMillis = nobitex.second
        )
        assertTrue(unitError.usdDisputed)
    }

    // ------------------------------------------------------------------ live pipeline

    /** Iranian hosts answer from the 2026-12-04 fixtures; the USDTIRT order book answers 403 like it does abroad. */
    private fun recordingClient(requested: MutableList<String>, orderbookHits: AtomicInteger): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url
                val host = url.host
                val path = url.encodedPath
                requested.add("$host$path")
                val (code, body) = when {
                    host == "call5.tgju.org" -> 200 to fixture("tgju/ajax_weekend_20261204.json")
                    host == "api.tgju.org" -> 200 to fixture("tgju/summary_table.json")
                    host == "api.wallex.ir" && path.startsWith("/v1/markets") -> 200 to fixture("wallex/markets_20261204.json")
                    host == "api.wallex.ir" && path.startsWith("/v1/udf/history") -> 200 to fixture("wallex/udf_history.json")
                    host == "api.bitpin.ir" && "candles" in path -> 200 to fixture("bitpin/candles_paxg_usdt_1h.json")
                    host == "api.bitpin.ir" -> 200 to fixture("bitpin/tickers_20261204.json")
                    host == "apiv2.nobitex.ir" && path.startsWith("/market/stats") -> 200 to fixture("nobitex/market_stats_20261204.json")
                    host == "apiv2.nobitex.ir" && path.startsWith("/v3/orderbook") -> {
                        orderbookHits.incrementAndGet()
                        403 to "<html>ArvanCloud</html>"
                    }
                    host == "apiv2.nobitex.ir" -> 200 to fixture("nobitex/udf_history.json")
                    else -> throw IOException("foreign host $host is not part of this test")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Forbidden")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun `the refresh prices Nobitex USDT from stats, never calls the order book, and reuses its extras`() = runBlocking {
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val orderbookHits = AtomicInteger(0)
        val health = ProviderHealthRegistry()
        val source = MarketRemoteDataSource(client = recordingClient(requested, orderbookHits), health = health)

        health.beginCycle()
        val first = withContext(Dispatchers.Default) {
            withTimeout(30_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }
        val usdt = requireNotNull(first.assets.firstOrNull { it.id == "USDT" })
        assertTrue(
            "Nobitex joins the USDT price: ${usdt.candidates}",
            usdt.candidates.any { it.sourceName == "Nobitex" && it.status == CandidateStatus.INCLUDED }
        )
        assertEquals("no /v3/orderbook request", 0, orderbookHits.get())
        assertFalse(health.isCoolingDown(ProviderHealth.NOBITEX))

        val udfAfterFirst = requested.count { it.startsWith("api.wallex.ir/v1/udf/history") }
        val tablesAfterFirst = requested.count { it.startsWith("api.tgju.org") }
        assertTrue(udfAfterFirst >= 3)

        val second = withContext(Dispatchers.Default) {
            withTimeout(30_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap()) }
        }
        assertTrue(second.assets.isNotEmpty())
        assertEquals("quotes are fetched every refresh", 2, requested.count { it == "api.wallex.ir/v1/markets" })
        assertEquals("sparklines come from the memo", udfAfterFirst, requested.count { it.startsWith("api.wallex.ir/v1/udf/history") })
        assertEquals("TGJU tables come from the memo", tablesAfterFirst, requested.count { it.startsWith("api.tgju.org") })
        assertEquals(2, requested.count { it == "call5.tgju.org/ajax.json" })
        val btc = requireNotNull(second.assets.firstOrNull { it.id == "BTC" })
        assertTrue("the remembered sparkline is still drawn", btc.sparkline.isNotEmpty() == first.assets.first { it.id == "BTC" }.sparkline.isNotEmpty())
    }

    // ------------------------------------------------------------------ memo

    @Test
    fun `LiveExtrasMemo remembers values for their TTL and empty answers for the short one`() = runBlocking {
        var now = 1_000_000L
        val memo = LiveExtrasMemo(clock = { now })
        var calls = 0
        suspend fun get(value: List<Int>): List<Int> = memo.getOrFetch(
            key = "k",
            ttlMillis = 5_000L,
            ttlEmptyMillis = 1_000L,
            isEmpty = { it.isEmpty() }
        ) { calls++; value }

        assertEquals(listOf(1), get(listOf(1)))
        now += 4_999L
        assertEquals("still remembered", listOf(1), get(listOf(2)))
        assertEquals(1, calls)
        now += 1L
        assertEquals("expired at the TTL", listOf(2), get(listOf(2)))
        assertEquals(2, calls)

        memo.clear()
        assertEquals(emptyList<Int>(), get(emptyList()))
        now += 999L
        assertEquals("an empty answer is remembered briefly", emptyList<Int>(), get(listOf(3)))
        now += 1L
        assertEquals(listOf(3), get(listOf(3)))
        assertEquals(4, calls)

        // A TTL of 0 is never remembered, and a failed fetch leaves nothing behind.
        val noKeep = memo.getOrFetch<Int?>("n", ttlMillis = 0L, isEmpty = { it == null }) { 7 }
        assertEquals(7, noKeep)
        assertFalse("n" in memo.keys())
        runCatching { memo.getOrFetch<Int>("boom", 5_000L, isEmpty = { false }) { throw IOException("down") } }
        assertFalse("boom" in memo.keys())
    }

    // ------------------------------------------------------------------ auto refresh on resume

    @Test
    fun `the first poll after a resume is due one interval after the prices on screen were fetched`() {
        val now = 10_000_000L
        assertEquals(20_000L, AutoRefreshPolicy.firstDelayMillis(30_000L, now - 10_000L, now))
        assertEquals("prices older than the interval: at once", AutoRefreshPolicy.MIN_FIRST_DELAY_MS,
            AutoRefreshPolicy.firstDelayMillis(30_000L, now - 10L * 60_000L, now))
        assertEquals("nothing on screen yet", AutoRefreshPolicy.MIN_FIRST_DELAY_MS,
            AutoRefreshPolicy.firstDelayMillis(30_000L, null, now))
        assertEquals("a clock that jumped back is not trusted", AutoRefreshPolicy.MIN_FIRST_DELAY_MS,
            AutoRefreshPolicy.firstDelayMillis(30_000L, now + 60_000L, now))
        assertEquals("just refreshed: a full interval", 30_000L, AutoRefreshPolicy.firstDelayMillis(30_000L, now, now))
        assertEquals(0L, AutoRefreshPolicy.firstDelayMillis(0L, now, now))
    }

    // ------------------------------------------------------------------ signed-config mirrors

    @Test
    fun `signed-config mirrors from the running config come after the user URL and before jsDelivr`() {
        val slug = "thepoo7an/chand-iran-currency-gold-crypto"
        assertEquals(
            listOf(
                "https://custom.example.com/live.json",
                "https://mirror.example.ir/chand-live-config.json",
                "https://cdn.jsdelivr.net/gh/$slug@main/chand-live-config.json",
                "https://raw.githubusercontent.com/$slug/main/chand-live-config.json"
            ),
            RemoteConfigService.buildCandidateUrls(
                repoSlug = slug,
                customConfigUrl = "https://custom.example.com/live.json",
                mirrorUrls = listOf("https://mirror.example.ir/chand-live-config.json", "http://plain.example.ir/x.json")
            )
        )
        assertEquals("no mirrors: unchanged", 2, RemoteConfigService.buildCandidateUrls(slug).size)

        LiveConfigRegistry.applyConfig(
            RemoteAppConfig(
                configVersion = 4,
                endpoints = RemoteEndpointsConfig(
                    liveConfigMirrorUrls = (1..7).map { "https://m$it.example.ir/c.json" } + "https://127.0.0.1/c.json"
                )
            ),
            appVersionCode = 1_000
        )
        assertEquals(
            "unsafe mirrors are dropped and at most five are kept",
            (1..5).map { "https://m$it.example.ir/c.json" },
            LiveConfigRegistry.currentConfig().endpoints.liveConfigMirrorUrls
        )
    }

    @Test
    fun `an older document on a mirror never replaces the running config`() = runBlocking {
        LiveConfigRegistry.applyConfig(
            RemoteAppConfig(
                configVersion = 5,
                endpoints = RemoteEndpointsConfig(liveConfigMirrorUrls = listOf("https://mirror.example.ir/c.json"))
            ),
            appVersionCode = 1_000
        )
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                requested.add(url)
                val body = if ("mirror.example.ir" in url) {
                    """{"configVersion":3,"summaryEn":"old copy"}"""
                } else {
                    """{"configVersion":6,"summaryEn":"current"}"""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val result = RemoteConfigService(client = client, trustedConfigKeys = emptyMap()).fetchLiveConfig(
            repoSlug = "thepoo7an/chand-iran-currency-gold-crypto",
            currentActiveVersion = 5,
            appVersionCode = 1_000
        )
        assertTrue("applied: $result", result is RemoteConfigSyncResult.Applied)
        result as RemoteConfigSyncResult.Applied
        assertEquals(6, result.config.configVersion)
        assertTrue(result.sourceUrl.startsWith("https://cdn.jsdelivr.net/"))
        assertEquals("the mirror was tried first", "https://mirror.example.ir/c.json", requested.first())
    }
}

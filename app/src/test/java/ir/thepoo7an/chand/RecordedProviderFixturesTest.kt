package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.FiatCrossRates
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import ir.thepoo7an.chand.sourcemonitor.SourceChecks
import ir.thepoo7an.chand.sourcemonitor.SourceMonitor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Recorded-fixture tests: real responses of every live price source, captured 2026-12-06 ~10:06 UTC
 * (`fixtures/<provider>/<name>_20261206.json`, trimmed to the pairs the app uses but otherwise byte-for-byte
 * the providers' structure), run through the app's real parsers via [SourceChecks].
 *
 * The same checks run against the live endpoints in the scheduled source monitor
 * (`LiveSourceMonitorTest`, `.github/workflows/source-monitor.yml`); this test proves offline, on every
 * CI run, that they pass on known-good data and catch the failures the monitor exists for.
 *
 * Nobitex `/market/udf/history` answered the recording sandbox with a Cloudflare 403, so its check runs
 * on the older `nobitex/udf_history.json` fixture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class RecordedProviderFixturesTest {

    private companion object {
        /** When the fixtures were recorded (2026-12-06 10:06:40 UTC). */
        const val RECORDED_AT = 1_796_554_000_000L

        /** Newest bar of `nobitex/udf_history.json` plus one hour: "now" for that older fixture. */
        const val NOBITEX_UDF_NOW = (1_764_239_400L + 3_600L) * 1000L

        fun fixture(path: String): String = requireNotNull(
            RecordedProviderFixturesTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        val WALLEX = "wallex/markets_20261206.json"
        val WALLEX_UDF = "wallex/udf_usdttmn_60_20261206.json"
        val BITPIN = "bitpin/tickers_20261206.json"
        val BITPIN_CANDLES = "bitpin/candles_usdt_irt_1h_20261206.json"
        val NOBITEX_STATS = "nobitex/market_stats_20261206.json"
        val NOBITEX_ORDERBOOK = "nobitex/orderbook_v3_usdtirt_20261206.json"
        val FX_JSDELIVR = "globalfx/usd_jsdelivr_latest_20261206.json"
        val FX_PAGES = "globalfx/usd_pages_latest_20261206.json"
    }

    private fun assertHealthy(result: SourceChecks.Result, what: String) {
        assertTrue("$what should pass its checks but got: ${result.problems}", result.ok)
    }

    // ------------------------------------------------------------------ real parsers on real payloads

    @Test
    fun wallexMarkets_recorded_parsesEveryListedAssetInToman() {
        val quotes = WallexMarketService.parseQuotesPayload(fixture(WALLEX), RECORDED_AT)
        SourceChecks.CORE_CRYPTO.forEach { sym ->
            val q = requireNotNull(quotes[sym]) { "Wallex $sym missing" }
            assertTrue("Wallex $sym Toman > 0", (q.priceToman ?: 0.0) > 0.0)
        }
        assertEquals(298_800.0, quotes.getValue("USDT").priceToman!!, 0.001)
        assertEquals(45_499.0, quotes.getValue("BTC").priceUsd!!, 0.001)
        assertTrue((quotes.getValue("PAXG").priceUsd ?: 0.0) in 3_000.0..5_000.0)
        // The untraded pair kept in the fixture publishes "-" and must be skipped, not read as 0.
        assertFalse("CGPT has no trades and must be skipped", quotes.containsKey("CGPT"))
        // A bare parse has no per-pair time on Wallex: unknown, never the parse time.
        assertEquals(0L, quotes.getValue("USDT").timestampMillis)
        assertHealthy(SourceChecks.checkWallexMarkets(fixture(WALLEX), RECORDED_AT), WALLEX)
    }

    @Test
    fun bitpinTickers_recorded_parseWithOwnTimestamps() {
        val quotes = BitpinMarketService.parseQuotesPayload(fixture(BITPIN), RECORDED_AT)
        val usdt = quotes.getValue("USDT")
        assertEquals(298_069.0, usdt.priceToman!!, 0.001)
        // Bitpin's `timestamp` is fractional epoch seconds: it must land on 2026-12-06 in milliseconds.
        assertEquals(1_796_553_973_000L, usdt.timestampMillis / 1000L * 1000L)
        assertTrue((quotes.getValue("XAUT").priceUsd ?: 0.0) in 3_000.0..5_000.0)
        assertHealthy(SourceChecks.checkBitpinTickers(fixture(BITPIN), RECORDED_AT), BITPIN)
    }

    @Test
    fun nobitexStats_recorded_convertsRialToToman() {
        val quotes = NobitexMarketService.parseMarketStatsPayload(fixture(NOBITEX_STATS), responseAtMillis = RECORDED_AT)
        assertEquals(298_698.0, quotes.getValue("USDT").priceToman!!, 0.001)
        NobitexMarketService.STATS_SOURCE_CURRENCIES.forEach { c ->
            assertTrue("Nobitex ${c.uppercase()} rls side", (quotes[c.uppercase()]?.priceToman ?: 0.0) > 0.0)
        }
        assertEquals(RECORDED_AT, quotes.getValue("BTC").timestampMillis)
        assertHealthy(SourceChecks.checkNobitexStats(fixture(NOBITEX_STATS), RECORDED_AT), NOBITEX_STATS)
    }

    @Test
    fun nobitexOrderbook_recorded_lastTradeInTomanWithSourceTime() {
        val (toman, ts) = requireNotNull(NobitexMarketService.parseOrderbookPayload(fixture(NOBITEX_ORDERBOOK), RECORDED_AT))
        assertEquals(298_697.0, toman, 0.001)
        assertEquals(1_796_553_994_669L, ts)
        assertHealthy(SourceChecks.checkNobitexOrderbook(fixture(NOBITEX_ORDERBOOK), RECORDED_AT), NOBITEX_ORDERBOOK)
    }

    @Test
    fun chartHistory_recorded_parsesForEveryProvider() {
        assertHealthy(SourceChecks.checkWallexUdf(fixture(WALLEX_UDF), RECORDED_AT), WALLEX_UDF)
        assertHealthy(SourceChecks.checkBitpinCandles(fixture(BITPIN_CANDLES), RECORDED_AT), BITPIN_CANDLES)
        assertHealthy(SourceChecks.checkNobitexUdf(fixture("nobitex/udf_history.json"), NOBITEX_UDF_NOW), "nobitex udf")
    }

    @Test
    fun globalFx_recorded_bothMirrorsCarryEveryDerivedFiat() {
        val table = requireNotNull(
            FiatCrossRates.parseUsdTable(fixture(FX_PAGES), SourceChecks.FX_CODES, "test", RECORDED_AT)
        )
        assertEquals("2026-12-06", table.date)
        assertEquals(SourceChecks.FX_CODES, table.unitsPerUsd.keys)
        assertEquals(3.6725, table.unitsPerUsd.getValue("AED"), 1e-9)
        assertHealthy(SourceChecks.checkGlobalFx(fixture(FX_PAGES), RECORDED_AT), FX_PAGES)
        // jsDelivr served the previous day's file at the same moment: still within the freshness window.
        assertHealthy(SourceChecks.checkGlobalFx(fixture(FX_JSDELIVR), RECORDED_AT), FX_JSDELIVR)
    }

    // ------------------------------------------------------------------ the checks catch real breakage

    @Test
    fun checks_flagFormatChange_rialToman_mixUp_staleOrInvertedRates() {
        val renamed = fixture(WALLEX).replace("\"symbols\"", "\"pairs\"")
        assertFalse(SourceChecks.checkWallexMarkets(renamed, RECORDED_AT).ok)

        val rial = fixture(WALLEX).replace("298800.0000000000000000", "2988000.0000000000000000")
        val rialResult = SourceChecks.checkWallexMarkets(rial, RECORDED_AT)
        assertTrue(rialResult.problems.toString(), rialResult.problems.any { "USDT/Toman" in it })

        assertFalse(SourceChecks.checkBitpinTickers("[]", RECORDED_AT).ok)
        assertFalse(SourceChecks.checkNobitexStats("""{"status":"failed","code":"InvalidCurrency"}""", RECORDED_AT).ok)

        val stale = fixture(FX_PAGES).replace("\"2026-12-06\"", "\"2026-11-01\"")
        assertFalse(SourceChecks.checkGlobalFx(stale, RECORDED_AT).ok)
        val inverted = fixture(FX_PAGES).replace("\"aed\":3.6725", "\"aed\":0.2723")
        assertFalse(SourceChecks.checkGlobalFx(inverted, RECORDED_AT).ok)

        val outliers = SourceChecks.usdtDivergence(mapOf("a" to 298_800.0, "b" to 298_069.0, "c" to 330_000.0))
        assertEquals(setOf("c"), outliers.keys)
        assertTrue(SourceChecks.usdtDivergence(mapOf("a" to 298_800.0, "b" to 298_069.0)).isEmpty())
    }

    // ------------------------------------------------------------------ the monitor pipeline, offline

    /** Answers each live endpoint with its recorded fixture; Nobitex UDF answers like it did the sandbox. */
    private fun recordedFetch(overrides: Map<String, SourceMonitor.HttpAnswer> = emptyMap()): (String) -> SourceMonitor.HttpAnswer = { url ->
        val id = SourceChecks.liveEndpoints(RECORDED_AT).first { it.url == url }.id
        overrides[id] ?: when (id) {
            "wallex-markets" -> SourceMonitor.HttpAnswer(200, fixture(WALLEX))
            "wallex-udf" -> SourceMonitor.HttpAnswer(200, fixture(WALLEX_UDF))
            "bitpin-tickers" -> SourceMonitor.HttpAnswer(200, fixture(BITPIN))
            "bitpin-candles" -> SourceMonitor.HttpAnswer(200, fixture(BITPIN_CANDLES))
            "nobitex-stats" -> SourceMonitor.HttpAnswer(200, fixture(NOBITEX_STATS))
            "nobitex-orderbook" -> SourceMonitor.HttpAnswer(200, fixture(NOBITEX_ORDERBOOK))
            "nobitex-udf" -> SourceMonitor.HttpAnswer(
                403,
                "<!DOCTYPE html><html><head><title>Attention Required! | Cloudflare</title></head><body>blocked</body></html>",
                contentType = "text/html",
                server = "cloudflare"
            )
            "globalfx-jsdelivr" -> SourceMonitor.HttpAnswer(200, fixture(FX_JSDELIVR))
            "globalfx-pages" -> SourceMonitor.HttpAnswer(200, fixture(FX_PAGES))
            else -> error("unexpected endpoint $id")
        }
    }

    @Test
    fun monitor_onRecordedAnswers_isGreen_andGeoBlockIsOnlyAWarning() {
        val endpoints = SourceChecks.liveEndpoints(RECORDED_AT)
        val report = SourceMonitor.run(endpoints, RECORDED_AT, recordedFetch())
        assertTrue("no real failures expected: ${report.realFailures}", report.realFailures.isEmpty())
        assertEquals(endpoints.size - 1, report.verifiedCount)
        assertEquals(1, report.unreachable.size)
        assertTrue(report.unreachable.single().startsWith("nobitex-udf"))

        val json = JSONObject(SourceMonitor.toJson(report))
        assertEquals(endpoints.size, json.getJSONArray("endpoints").length())
        assertEquals(0, json.getJSONArray("realFailures").length())
        assertEquals(endpoints.size - 1, json.getInt("verifiedCount"))
    }

    @Test
    fun monitor_classifiesRunnerWallsAsUnreachable_andApiChangesAsFailures() {
        val endpoint = SourceChecks.liveEndpoints(RECORDED_AT).first { it.id == "wallex-markets" }
        fun status(answer: SourceMonitor.HttpAnswer?, error: Throwable? = null) =
            SourceMonitor.classify(endpoint, answer, error, RECORDED_AT).status

        assertEquals(SourceMonitor.Status.UNREACHABLE, status(null, IOException("timeout")))
        assertEquals(SourceMonitor.Status.UNREACHABLE, status(SourceMonitor.HttpAnswer(403, "denied")))
        assertEquals(SourceMonitor.Status.UNREACHABLE, status(SourceMonitor.HttpAnswer(451, "")))
        assertEquals(SourceMonitor.Status.UNREACHABLE, status(SourceMonitor.HttpAnswer(503, "")))
        assertEquals(SourceMonitor.Status.UNREACHABLE, status(SourceMonitor.HttpAnswer(200, "<html>blocked</html>", "text/html")))
        assertEquals(SourceMonitor.Status.UNREACHABLE, status(SourceMonitor.HttpAnswer(200, "{}", cfMitigated = "challenge")))
        assertEquals(SourceMonitor.Status.FAILURE, status(SourceMonitor.HttpAnswer(404, "{}")))
        assertEquals(SourceMonitor.Status.FAILURE, status(SourceMonitor.HttpAnswer(200, """{"result":{},"success":true}""")))
        assertEquals(SourceMonitor.Status.OK, status(SourceMonitor.HttpAnswer(200, fixture(WALLEX))))
    }

    @Test
    fun monitor_reportsCrossSourceDivergence() {
        val skewedBitpin = fixture(BITPIN).replace("\"price\":\"298069\"", "\"price\":\"330000\"")
        val report = SourceMonitor.run(
            SourceChecks.liveEndpoints(RECORDED_AT),
            RECORDED_AT,
            recordedFetch(mapOf("bitpin-tickers" to SourceMonitor.HttpAnswer(200, skewedBitpin)))
        )
        assertEquals(report.realFailures.toString(), 1, report.realFailures.size)
        assertTrue(report.realFailures.single().contains("bitpin-tickers"))
        assertTrue(report.realFailures.single().contains("divergence"))
    }
}

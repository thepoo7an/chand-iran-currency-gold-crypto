package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceDisplayUnit
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.OilApiService
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.TgjuMarketService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Brent crude oil, from the live board the app already calls for the CBI coins.
 *
 * The fixture `fixtures/tgju/ajax_board_brent.json` is a recorded `call5.tgju.org/ajax.json` payload: the
 * `oil_brent` / `oil_opec` / `oil` rows are verbatim from the 2026-12-15 board (11:40:27 Tehran), and the `sekee`
 * row is the recorded coin row from `ajax_coins.json`, so one payload proves both consumers.
 *
 * The guarantees under test are the ones a user can see:
 *
 * - Brent arrives in **USD per barrel**. It is the one row on that board which is *not* Rial, so the single
 *   most likely bug here is the coin parser's `/10` and `/10` again Toman conversion being applied to it;
 * - the published direction (`dt = "low"`) makes the change negative, and a row published without a delta keeps
 *   "no 24h change" instead of a fabricated `0.00%`;
 * - a price outside the plausible barrel range is rejected instead of drawn (the wrong-unit case), and the
 *   number is kept in the source record rather than quietly dropped;
 * - a board that failed and a board that answered without the oil row are different statements: only the first
 *   blames the provider, and both keep a cached Brent instead of inventing one;
 * - a quote older than the 30-minute oil window is never presented as LIVE.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class OilTgjuSourceTest {

    private companion object {
        const val USD_TOMAN = 294_050.0
        const val BRENT_TS = "2026-12-15 11:40:27"

        fun fixture(name: String): String = requireNotNull(
            OilTgjuSourceTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/tgju/$name")
        ) { "fixtures/tgju/$name is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        fun tehranInstant(wallClock: String): Long {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("Asia/Tehran")
            return requireNotNull(sdf.parse(wallClock)).time
        }

        /** One minute after the instant the recorded board published Brent. */
        val NOW: Long = tehranInstant(BRENT_TS) + 60_000L

        val BOARD: TgjuMarketService.BoardQuotes = TgjuMarketService.parseBoard(fixture("ajax_board_brent.json"))

        fun cachedBrent(priceUsd: Double, fetchedAtMillis: Long = NOW - 3_600_000L) = MarketAsset(
            id = "BRENT",
            symbol = "BRENT",
            nameFa = "نفت خام برنت",
            nameEn = "Brent Crude",
            category = AssetCategory.OIL,
            badgeText = "BRENT",
            accentHex = 0xFF1F2937,
            priceToman = priceUsd * USD_TOMAN,
            priceUsd = priceUsd,
            sourceLabel = ProviderHealth.TGJU,
            freshness = DataFreshness.LIVE,
            sourceTimestampMillis = fetchedAtMillis,
            fetchedAtMillis = fetchedAtMillis,
            primaryUnit = PriceDisplayUnit.USD_PER_BARREL
        )

        fun boardOf(json: String): TgjuMarketService.BoardQuotes = TgjuMarketService.parseBoard(json)

        /** The oil row the app would publish for [board], mapped exactly the way a refresh maps it. */
        fun map(
            board: TgjuMarketService.BoardQuotes,
            cached: Map<String, MarketAsset> = emptyMap(),
            nowMillis: Long = NOW
        ) = MarketPriceMapper.mapOilAssets(
            batch = OilApiService.batchOf(
                providerName = ProviderHealth.TGJU,
                quotes = board.oils,
                responded = board.responded
            ),
            usdToman = USD_TOMAN,
            usdBasisFreshness = DataFreshness.LIVE,
            cachedAssetsById = cached,
            nowMillis = nowMillis
        ).first { it.id == "BRENT" }
    }

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
    }

    // ------------------------------------------------------------------ one board, two consumers

    @Test
    fun `the live board carries Brent in dollars per barrel, not the coin unit`() {
        val quote = requireNotNull(BOARD.oils["BRENT"])

        assertEquals("a barrel is not a Rial figure and must not be divided by ten", 84.91, quote.priceUsd ?: -1.0, 0.001)
        assertEquals(85.22, quote.high24hUsd ?: -1.0, 0.001)
        assertEquals(84.06, quote.low24hUsd ?: -1.0, 0.001)
        assertEquals("USD", quote.currency)
        assertEquals(OilApiService.UNIT_USD_PER_BARREL, quote.unit)
        assertEquals(ProviderHealth.TGJU, quote.sourceName)
        assertEquals(
            "the published instant is parsed in Tehran wall-clock time",
            tehranInstant(BRENT_TS),
            quote.sourceTimestampMillis
        )
    }

    @Test
    fun `the same payload still yields the coins in Toman, so one request serves both rows`() {
        assertTrue("the board answered", BOARD.responded)
        assertEquals(setOf("BRENT"), BOARD.oils.keys)

        val emami = requireNotNull(BOARD.coins["COIN_EMAMI"])
        assertEquals("the coin half keeps its Rial → Toman conversion", 10_245_000.0, emami.priceToman, 0.001)
    }

    @Test
    fun `the dated opec and wti reference rows are not used as a live quote`() {
        assertEquals(
            "only the slug this app can attribute as a live Brent quote is read out of the board",
            setOf("BRENT"),
            TgjuMarketService.OIL_SLUG_BY_ASSET_ID.keys
        )
        assertFalse(BOARD.oils.containsKey("oil_opec"))
        assertFalse(BOARD.oils.containsKey("oil"))
    }

    // ------------------------------------------------------------------ change

    @Test
    fun `a fall is negative because the feed keeps the direction in dt`() {
        val quote = requireNotNull(BOARD.oils["BRENT"])

        assertEquals(-0.0269, quote.change24hUsd ?: 0.0, 1e-6)
        assertEquals(-0.03, quote.change24hPct ?: 0.0, 1e-6)
    }

    @Test
    fun `a row published without a delta reports no change instead of zero percent`() {
        val board = boardOf(
            """{"current": {"oil_brent": {"p": "84.91", "h": "84.91", "l": "84.91", "d": "0", "dp": 0,""" +
                """ "dt": "", "t": "۱۱:۴۰", "ts": "$BRENT_TS"}}}"""
        )

        val quote = requireNotNull(board.oils["BRENT"])
        assertNull(quote.change24hPct)
        assertNull(quote.change24hUsd)

        val brent = map(board)
        assertEquals(DataFreshness.LIVE, brent.freshness)
        assertFalse("no published change means the card says so, it does not print 0.00%", brent.isChange24hAvailable)
    }

    // ------------------------------------------------------------------ live mapping

    @Test
    fun `a live Brent quote becomes a LIVE row in USD per barrel, attributed to TGJU`() {
        val brent = map(BOARD)

        assertEquals(DataFreshness.LIVE, brent.freshness)
        assertEquals(84.91, brent.priceUsd ?: -1.0, 0.001)
        assertEquals(PriceDisplayUnit.USD_PER_BARREL, brent.primaryUnit)
        assertEquals(ProviderHealth.TGJU, brent.sourceLabel)
        assertTrue(brent.hasUsablePrimaryPrice)
        assertTrue("one publisher is one source, and the row says so", brent.singleSource)
        assertEquals(-0.0269, brent.change24hUsd ?: 0.0, 1e-6)
        assertEquals("the Toman column is an estimate from the live dollar, not a second quote",
            84.91 * USD_TOMAN, brent.priceToman, 1.0)
        assertEquals(85.22, brent.high24hUsd ?: -1.0, 0.001)
        assertEquals(84.06, brent.low24hUsd ?: -1.0, 0.001)
        assertTrue("the USD row carries no chart yet, so no invented series", brent.sparkline.isEmpty())
    }

    @Test
    fun `a quote older than the oil live window is delayed, never live`() {
        val brent = map(BOARD, nowMillis = tehranInstant(BRENT_TS) + 45L * 60_000L)

        assertEquals(DataFreshness.DELAYED, brent.freshness)
        assertEquals(84.91, brent.priceUsd ?: -1.0, 0.001)
    }

    // ------------------------------------------------------------------ wrong unit / empty board

    @Test
    fun `a Rial-scale price is rejected as implausible instead of drawn as a barrel price`() {
        val board = boardOf(
            """{"current": {"oil_brent": {"p": "84910000", "h": "84910000", "l": "84910000",""" +
                """ "d": "0", "dp": 0, "dt": "", "ts": "$BRENT_TS"}}}"""
        )

        val brent = map(board)
        assertEquals(DataFreshness.UNAVAILABLE, brent.freshness)
        assertNull("an out-of-range barrel price is not a price", brent.priceUsd)
        assertNull(brent.priceToman.takeIf { it > 0.0 })
        val record = requireNotNull(brent.candidates.firstOrNull { it.sourceName == ProviderHealth.TGJU })
        assertEquals(CandidateStatus.REJECTED, record.status)
        assertEquals(CandidateExclusionReason.INVALID, record.exclusionReason)
        assertEquals("the number is kept for the breakdown sheet", 84_910_000.0, record.rawPrice ?: -1.0, 0.001)
    }

    @Test
    fun `a zero price is not a quote`() {
        val board = boardOf(
            """{"current": {"oil_brent": {"p": "0", "h": "0", "l": "0", "d": "0", "dp": 0, "dt": "", "ts": "$BRENT_TS"}}}"""
        )

        assertTrue(board.oils.isEmpty())
        assertTrue("the feed answered, it just had nothing usable", board.responded)
    }

    @Test
    fun `a challenge page is a failed request, not an empty price`() {
        val board = boardOf("<!DOCTYPE html><html><title>Just a moment...</title></html>")

        assertFalse(board.responded)
        assertTrue(board.coins.isEmpty())
        assertTrue(board.oils.isEmpty())
        assertTrue(OilApiService.batchOf(ProviderHealth.TGJU, board.oils, board.responded)
            .failedProviders.contains(ProviderHealth.TGJU))
    }

    // ------------------------------------------------------------------ failed provider vs missing row

    @Test
    fun `a failed board blames the provider and keeps the cached Brent`() {
        val failed = TgjuMarketService.BoardQuotes()
        val batch = OilApiService.batchOf(ProviderHealth.TGJU, failed.oils, failed.responded)
        assertEquals(setOf(ProviderHealth.TGJU), batch.failedProviders)

        val brent = map(failed, cached = mapOf("BRENT" to cachedBrent(priceUsd = 90.4)))
        assertEquals(DataFreshness.CACHED, brent.freshness)
        assertEquals(90.4, brent.priceUsd ?: -1.0, 0.001)
        assertEquals(ProviderHealth.TGJU, brent.candidates.first().sourceName)
        assertEquals(CandidateExclusionReason.PROVIDER_FAILURE, brent.candidates.first().exclusionReason)
    }

    @Test
    fun `a board without the oil row is missing data, not a provider failure`() {
        val board = boardOf(
            """{"current": {"sekee": {"p": "102,450,000", "h": "103,000,000", "l": "101,900,000",""" +
                """ "d": "500,000", "dp": "0.49", "dt": "high", "ts": "2026-11-27 13:05:20"}}}"""
        )

        assertTrue(board.responded)
        assertTrue(board.oils.isEmpty())
        val batch = OilApiService.batchOf(ProviderHealth.TGJU, board.oils, board.responded)
        assertTrue("the feed answered, so the provider is not in the cooldown list", batch.failedProviders.isEmpty())
        assertEquals(listOf(ProviderHealth.TGJU), batch.configuredProviders)

        val brent = map(board, cached = mapOf("BRENT" to cachedBrent(priceUsd = 90.4)))
        assertEquals(DataFreshness.CACHED, brent.freshness)
        assertEquals(90.4, brent.priceUsd ?: -1.0, 0.001)
        assertEquals(CandidateExclusionReason.MISSING_DATA, brent.candidates.first().exclusionReason)
    }

    @Test
    fun `with no quote and no cache the row is unavailable and carries nothing`() {
        val brent = map(TgjuMarketService.BoardQuotes())

        assertEquals(DataFreshness.UNAVAILABLE, brent.freshness)
        assertNull(brent.priceUsd)
        assertEquals(0.0, brent.priceToman, 0.0)
        assertTrue(brent.sparkline.isEmpty())
        assertFalse(brent.isChange24hAvailable)
        assertNotNull(brent.candidates)
    }
}

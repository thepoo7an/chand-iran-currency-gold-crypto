package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.GoldUnitBenchmark
import ir.thepoo7an.chand.network.TgjuCoinOverrides
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The coin source: TGJU's live board and its daily archive, converted to the app's units.
 *
 * The fixtures are recorded payloads, not hand-written ones:
 * - `fixtures/tgju/ajax_coins.json` follows `https://call5.tgju.org/ajax.json` verbatim (`current.<slug>` with
 *   `p/h/l/o/d/dp/dt/ts`), including the unrelated `price_dollar_rl` row and an all-zero `price_jpy`.
 * - `fixtures/tgju/summary_table_sekee.json` follows
 *   `https://api.tgju.org/v1/market/indicator/summary-table-data/sekee`: `data` rows of
 *   `[open, low, high, close, delta-html, pct-html, gregorian, jalali]`, newest first, plus two rows that must be
 *   dropped (empty and truncated).
 *
 * Every number is in **Rials** on the wire and in **Toman** after parsing, which is the single most likely unit
 * bug this file exists to catch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class TgjuCoinSourceTest {

    private companion object {
        const val TEHRAN_17 = 17L * 3600L

        fun fixture(name: String): String = requireNotNull(
            TgjuCoinSourceTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/tgju/$name")
        ) { "fixtures/tgju/$name is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        fun coin(
            id: String,
            priceToman: Double,
            sourceLabel: String = "Derived",
            isCalculated: Boolean = true
        ) = MarketAsset(
            id = id,
            symbol = id,
            nameFa = id,
            nameEn = id,
            category = AssetCategory.GOLD,
            badgeText = "🪙",
            accentHex = 0xFFF59E0B,
            priceToman = priceToman,
            sourceLabel = sourceLabel,
            freshness = DataFreshness.LIVE,
            isCalculatedPrice = isCalculated
        )

        fun tehranInstant(wallClock: String): Long {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("Asia/Tehran")
            return requireNotNull(sdf.parse(wallClock)).time
        }

        fun tehranMillis(gregorian: String): Long {
            val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("Asia/Tehran")
            return requireNotNull(sdf.parse(gregorian)).time
        }

        /** "Now" in these tests is one minute after the instant the recorded board was published. */
        val NOW: Long = tehranInstant("2026-11-27 13:05:20") + 60_000L
    }

    // ------------------------------------------------------------------ live board

    @Test
    fun `the live board yields the five coins in Toman and nothing else`() {
        val quotes = TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))

        assertEquals(
            "only the coins the app shows, even though the feed carries every indicator",
            setOf("COIN_EMAMI", "COIN_BAHAR", "COIN_HALF", "COIN_QUARTER", "COIN_GERAMI"),
            quotes.keys
        )
        assertFalse("an all-zero slug is not a price", quotes.values.any { it.priceToman <= 0.0 })
    }

    @Test
    fun `a Rial quote becomes Toman and keeps its high, low and change`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_EMAMI"])

        assertEquals(10_245_000.0, quote.priceToman, 0.001)
        assertEquals(10_300_000.0, quote.highToman ?: 0.0, 0.001)
        assertEquals(10_190_000.0, quote.lowToman ?: 0.0, 0.001)
        assertEquals(50_000.0, quote.changeToman, 0.001)
        assertEquals(0.49, quote.changePct, 0.001)
        assertEquals("2026-11-27 13:05:20", quote.sourceTimestampRaw)
        assertEquals(
            "the published instant is parsed in Tehran wall-clock time",
            tehranInstant("2026-11-27 13:05:20"),
            quote.sourceTimestampMillis
        )
    }

    @Test
    fun `a fall is negative because the feed keeps the direction in dt`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_BAHAR"])

        assertEquals(9_980_000.0, quote.priceToman, 0.001)
        assertEquals(-50_000.0, quote.changeToman, 0.001)
        assertEquals("dt=low means the published magnitudes are negative", -0.50, quote.changePct, 0.001)
    }

    @Test
    fun `a missing delta and percent are derived from the open instead of shown as zero`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_HALF"])

        assertEquals(5_520_000.0, quote.priceToman, 0.001)
        assertEquals(50_000.0, quote.changeToman, 0.001)
        assertEquals(0.914, quote.changePct, 0.01)
        assertEquals("no published instant is kept as 0, not as the epoch", 0L, quote.sourceTimestampMillis)
        assertEquals("", quote.sourceTimestampRaw)
    }

    @Test
    fun `an unparseable or empty payload is empty, never a zero price`() {
        assertTrue(TgjuMarketService.parseCoinQuotes("<html>Cloudflare</html>").isEmpty())
        assertTrue(TgjuMarketService.parseCoinQuotes("""{"current": {}}""").isEmpty())
    }

    // ------------------------------------------------------------------ daily archive

    @Test
    fun `the archive becomes an ascending daily series in Toman`() {
        val points = TgjuMarketService.parseTablePayload(fixture("summary_table_sekee.json"), "sekee")

        assertEquals("the two junk rows are dropped, not zeroed", 4, points.size)
        assertEquals(
            "oldest first",
            points.map { it.timestampSec }.sorted(),
            points.map { it.timestampSec }
        )
        assertEquals(10_245_000.0, points.last().priceToman, 0.001)
        assertEquals(9_990_000.0, points.first().priceToman, 0.001)
        assertEquals(
            "a daily close is placed at 17:00 Tehran",
            tehranMillis("2026/11/27") / 1000L + TEHRAN_17,
            points.last().timestampSec
        )
    }

    @Test
    fun `the daily archive never claims to serve a 24 hour chart`() = runBlocking {
        val service = TgjuMarketService(OkHttpClient())

        assertTrue(
            "intraday is not offered by this endpoint, so the device samples keep H24",
            service.fetchCoinSeries("COIN_EMAMI", TimeRange.H24).isEmpty()
        )
        assertTrue(
            "an asset that is neither a coin nor known gets nothing",
            service.fetchCoinSeries("BTC", TimeRange.D7, AssetCategory.CRYPTO).isEmpty()
        )
    }

    @Test
    fun `each range asks for enough daily rows to draw it`() {
        assertEquals(2, TgjuMarketService.lengthFor(TimeRange.H24))
        assertEquals(14, TgjuMarketService.lengthFor(TimeRange.D7))
        assertEquals(35, TgjuMarketService.lengthFor(TimeRange.M1))
        assertEquals(370, TgjuMarketService.lengthFor(TimeRange.Y1))
    }

    // ------------------------------------------------------------------ overrides

    @Test
    fun `a plausible quote replaces the derivation and is attributed to TGJU`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_EMAMI"])
        val derived = listOf(coin("COIN_EMAMI", priceToman = 9_800_000.0), coin("GOLD_18K", priceToman = 9_700_000.0))

        val replaced = TgjuCoinOverrides.apply(derived, mapOf("COIN_EMAMI" to quote), NOW)

        val emami = replaced.first { it.id == "COIN_EMAMI" }
        assertEquals(10_245_000.0, emami.priceToman, 0.001)
        assertEquals(TgjuCoinOverrides.SOURCE_LABEL, emami.sourceLabel)
        assertFalse("a published price is not a calculation", emami.isCalculatedPrice)
        assertEquals(DataFreshness.LIVE, emami.freshness)
        assertEquals(NOW, emami.fetchedAtMillis)
        assertEquals(50_000.0, emami.change24hToman, 0.001)
        assertEquals(1, emami.candidates.size)
        emami.candidates.single().let {
            assertEquals("TGJU", it.sourceName)
            assertEquals(CandidateStatus.INCLUDED, it.status)
            assertTrue("the coin row now has a real primary source", it.isPrimary)
            assertEquals("2026-11-27 13:05:20", it.sourceTimestampRaw)
        }
        assertEquals("a non-coin row is never touched", 9_700_000.0, replaced.first { it.id == "GOLD_18K" }.priceToman, 0.0)
    }

    @Test
    fun `a ten times quote is a unit slip and is not published`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_EMAMI"])
        val derived = listOf(coin("COIN_EMAMI", priceToman = 1_024_500.0))

        val replaced = TgjuCoinOverrides.apply(derived, mapOf("COIN_EMAMI" to quote), NOW)

        assertEquals("the derivation stays; a 10x value is a bug, not a premium", 1_024_500.0, replaced.single().priceToman, 0.0)
        assertEquals("Derived", replaced.single().sourceLabel)
        assertTrue(replaced.single().isCalculatedPrice)
    }

    @Test
    fun `no quote at all leaves every row exactly as it was`() {
        val derived = listOf(coin("COIN_EMAMI", priceToman = 9_800_000.0))

        val replaced = TgjuCoinOverrides.apply(derived, emptyMap(), NOW)

        assertTrue("the very same list instance, so nothing downstream re-renders", replaced === derived)
    }

    @Test
    fun `an old published instant is shown as delayed, not live`() {
        val quote = requireNotNull(TgjuMarketService.parseCoinQuotes(fixture("ajax_coins.json"))["COIN_EMAMI"])
        val staleNow = NOW + TgjuCoinOverrides.MAX_LIVE_AGE_MILLIS + 60_000L

        val replaced = TgjuCoinOverrides.apply(listOf(coin("COIN_EMAMI", 9_800_000.0)), mapOf("COIN_EMAMI" to quote), staleNow)

        assertEquals(DataFreshness.DELAYED, replaced.single().freshness)
    }

    // ------------------------------------------------------------------ benchmark interaction

    @Test
    fun `a published coin premium is not a unit mix-up but the same number derived is`() {
        val xauUsd = 4_000.0
        val usdToman = 300_000.0
        val expected = requireNotNull(GoldUnitBenchmark.expectedToman("COIN_EMAMI", xauUsd, usdToman))
        val premiumPrice = expected * 1.8 // 80% over the gold content: a coin premium, not a unit bug
        val basis = listOf(
            coin("XAU_OZ", xauUsd * usdToman).copy(priceUsd = xauUsd, freshness = DataFreshness.LIVE),
            coin("USD", usdToman).copy(category = AssetCategory.FIAT, freshness = DataFreshness.LIVE)
        )

        val published = GoldUnitBenchmark.flagUnitMixups(
            basis + coin("COIN_EMAMI", premiumPrice, sourceLabel = TgjuCoinOverrides.SOURCE_LABEL, isCalculated = false)
        ).first { it.id == "COIN_EMAMI" }
        val derivedRow = GoldUnitBenchmark.flagUnitMixups(
            basis + coin("COIN_EMAMI", premiumPrice, sourceLabel = "Derived", isCalculated = true)
        ).first { it.id == "COIN_EMAMI" }

        assertFalse("a market quote carries a real premium", published.unitMismatch)
        assertTrue("the same number out of a weight formula is still a unit bug", derivedRow.unitMismatch)
    }

    // ------------------------------------------------------------------ policy guard

    @Test
    fun `only the one TGJU service file knows the host`() {
        val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "json") }
            .filter { it.name != "TgjuMarketService.kt" }
            .filter { it.readText().contains("tgju.org") }
            .map { it.name }
            .toList()

        assertTrue(
            "the owner exception is narrow on purpose; these files gained a tgju.org host: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun `the provider is labelled in both languages`() {
        assertEquals("TGJU", ProviderLabels.short(TgjuCoinOverrides.SOURCE_LABEL, isFa = false))
        assertEquals("TGJU (بازار تهران)", ProviderLabels.short(TgjuCoinOverrides.SOURCE_LABEL, isFa = true))
        assertNull("a non-coin never borrows the label", GoldUnitBenchmark.eighteenKaratGramEquivalent("BTC"))
    }
}

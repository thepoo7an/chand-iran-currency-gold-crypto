package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceDisplayUnit
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.OilApiService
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

/**
 * What the crude-oil row may say when no oil source answered this refresh.
 *
 * The batch here is `OilApiService.EMPTY_BATCH` — "no provider ran", which is not the production path any more
 * (Brent now arrives from `TGJU`'s live board, see `OilTgjuSourceTest`). It is still the sharpest way to state
 * the degradation rules: with nothing fetched, every oil card is either a stored quote (`CACHED`) or nothing
 * at all (`UNAVAILABLE`). The guarantees under test are the ones a user can actually see:
 *
 * - no fabricated price: an unavailable row carries no USD value, no Toman value, no sparkline and no
 *   24h change, and it never claims a fetch;
 * - a stored quote keeps the timestamps of the fetch that produced it - the age label in the UI reads
 *   `fetchedAtMillis`, so rewriting that field made a months-old Brent price report "updated just now"
 *   and let the card print the LIVE chip;
 * - a cached row that is itself unavailable, or whose stored USD value is outside the plausible barrel
 *   range, is not resurrected as a price;
 * - the live path still says LIVE for a valid quote, which is exactly the path `TGJU` now takes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class OilAvailabilityTest {

    private companion object {
        const val NOW = 1_796_553_900_000L
        const val USD_TOMAN = 294_050.0
    }

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
    }

    private fun cachedBrent(
        priceUsd: Double?,
        fetchedAtMillis: Long,
        freshness: DataFreshness = DataFreshness.LIVE,
        sourceLabel: String = "Wallex"
    ) = MarketAsset(
        id = "BRENT",
        symbol = "BRENT",
        nameFa = "نفت خام برنت",
        nameEn = "Brent Crude",
        category = AssetCategory.OIL,
        badgeText = "BRENT",
        accentHex = 0xFF1F2937,
        priceToman = (priceUsd ?: 0.0) * USD_TOMAN,
        priceUsd = priceUsd,
        change24hPercent = 1.2,
        change24hToman = 900_000.0,
        sparkline = listOf(92.0, 93.0, 93.55),
        sourceLabel = sourceLabel,
        updatedAtMillis = fetchedAtMillis,
        fetchedAtMillis = fetchedAtMillis,
        freshness = freshness,
        primaryUnit = PriceDisplayUnit.USD_PER_BARREL,
        isChange24hAvailable = true,
        change24hUsd = 0.55
    )

    private fun map(cached: Map<String, MarketAsset>, nowMillis: Long = NOW) = MarketPriceMapper.mapOilAssets(
        batch = OilApiService.EMPTY_BATCH,
        usdToman = USD_TOMAN,
        usdBasisFreshness = DataFreshness.LIVE,
        cachedAssetsById = cached,
        nowMillis = nowMillis
    ).first { it.id == "BRENT" }

    @Test
    fun `with no source and no cache the row is unavailable and invents nothing`() {
        val brent = map(emptyMap())

        assertEquals(DataFreshness.UNAVAILABLE, brent.freshness)
        assertNull("no USD price may be invented", brent.priceUsd)
        assertEquals(0.0, brent.priceToman, 0.0)
        assertEquals(0.0, brent.change24hPercent, 0.0)
        assertFalse("no 24h change may be implied", brent.isChange24hAvailable)
        assertNull(brent.change24hUsd)
        assertTrue("no sparkline may be drawn from nothing", brent.sparkline.isEmpty())
        assertFalse("an unavailable row has no usable price", brent.hasUsablePrimaryPrice)
        assertEquals("", brent.sourceLabel)
        assertEquals("nothing was fetched, so nothing may claim to have been", 0L, brent.updatedAtMillis)
        assertEquals(PriceDisplayUnit.USD_PER_BARREL, brent.primaryUnit)
    }

    @Test
    fun `a cached quote is marked CACHED and keeps the fetch time that produced it`() {
        val fetchedAt = NOW - 6L * 60L * 60L * 1000L // six hours ago
        val brent = map(mapOf("BRENT" to cachedBrent(priceUsd = 93.55, fetchedAtMillis = fetchedAt)))

        assertEquals(DataFreshness.CACHED, brent.freshness)
        assertEquals(93.55, brent.priceUsd ?: -1.0, 0.001)
        assertEquals(
            "the age label reads fetchedAtMillis; a cache hit must not rewrite it",
            fetchedAt,
            brent.fetchedAtMillis
        )
        assertEquals(fetchedAt, brent.updatedAtMillis)
        assertEquals("the moment of this read is recorded separately", NOW, brent.servedFromCacheAtMillis)
        assertEquals("the Toman estimate follows the stored USD price", 93.55 * USD_TOMAN, brent.priceToman, 0.01)
        assertEquals(PriceDisplayUnit.USD_PER_BARREL, brent.primaryUnit)
    }

    @Test
    fun `a cached row that is itself unavailable is not resurrected`() {
        val brent = map(
            mapOf(
                "BRENT" to cachedBrent(
                    priceUsd = 93.55,
                    fetchedAtMillis = NOW - 60_000,
                    freshness = DataFreshness.UNAVAILABLE
                )
            )
        )

        assertEquals(DataFreshness.UNAVAILABLE, brent.freshness)
        assertNull(brent.priceUsd)
    }

    @Test
    fun `a cached value outside the plausible barrel range is refused`() {
        val absurd = map(mapOf("BRENT" to cachedBrent(priceUsd = 9_000.0, fetchedAtMillis = NOW - 60_000)))
        assertEquals(DataFreshness.UNAVAILABLE, absurd.freshness)
        assertNull(absurd.priceUsd)

        val missing = map(mapOf("BRENT" to cachedBrent(priceUsd = null, fetchedAtMillis = NOW - 60_000)))
        assertEquals(DataFreshness.UNAVAILABLE, missing.freshness)
    }

    @Test
    fun `a live provider quote still maps to LIVE so a future feed is not pre-empted`() {
        val quote = OilApiService.OilQuoteSnapshot(
            assetId = "BRENT",
            sourceName = "IranOil",
            priceUsd = 93.55,
            currency = "USD",
            unit = OilApiService.UNIT_USD_PER_BARREL,
            change24hPct = 0.8,
            sourceTimestampMillis = NOW - 60_000,
            isPrimary = true
        )
        val batch = OilApiService.OilMarketBatch(
            quotesByProvider = mapOf("IranOil" to mapOf("BRENT" to quote)),
            failedProviders = emptySet(),
            configuredProviders = listOf("IranOil")
        )

        val brent = MarketPriceMapper.mapOilAssets(
            batch = batch,
            usdToman = USD_TOMAN,
            usdBasisFreshness = DataFreshness.LIVE,
            cachedAssetsById = emptyMap(),
            nowMillis = NOW
        ).first { it.id == "BRENT" }

        assertEquals(DataFreshness.LIVE, brent.freshness)
        assertEquals(93.55, brent.priceUsd ?: -1.0, 0.001)
        assertTrue(brent.hasUsablePrimaryPrice)
        assertNotNull(brent.sourceLabel)
    }
}

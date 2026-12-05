package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.TomanRateBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceMappingTest {

    @Test
    fun `computeUsdtMedianToman rejects outlier and filters invalid values`() {
        val median = MarketPriceMapper.computeUsdtMedianToman(
            wallexUsdtToman = 70_200.0,
            bitpinUsdtToman = 70_350.0,
            nobitexUsdtToman = 99_000.0
        )
        assertEquals(70_350.0, median ?: 0.0, 0.01)

        val avgTwo = MarketPriceMapper.computeUsdtMedianToman(
            wallexUsdtToman = 70_000.0,
            bitpinUsdtToman = 70_500.0,
            nobitexUsdtToman = null
        )
        assertEquals(70_250.0, avgTwo ?: 0.0, 0.01)

        val invalid = MarketPriceMapper.computeUsdtMedianToman(0.0, 500.0, null)
        assertNull(invalid)
    }

    @Test
    fun `resolveFreeMarketUsd prioritizes USDT median over cached anchor and offline reference`() {
        val wallexUsdt = MarketPriceMapper.ExchangeQuote(priceToman = 71_900.0, priceUsd = 1.0, changePct = 0.85)
        val bitpinUsdt = MarketPriceMapper.ExchangeQuote(priceToman = 72_100.0, priceUsd = 1.0, changePct = 0.90)

        val tier1 = MarketPriceMapper.resolveFreeMarketUsd(
            wallexUsdt = wallexUsdt,
            bitpinUsdt = bitpinUsdt,
            nobitexUsdtToman = 72_000.0,
            usdtSpark = emptyList(),
            lastKnownUsdToman = 69_000.0
        )
        assertEquals(72_000.0, tier1.usdToman, 0.01)
        assertEquals(72_000.0, tier1.usdtToman, 0.01)
        assertEquals(TomanRateBasis.USDT_FREE_MARKET_MEDIAN, tier1.rateBasis)

        val tier2 = MarketPriceMapper.resolveFreeMarketUsd(
            wallexUsdt = null,
            bitpinUsdt = null,
            nobitexUsdtToman = null,
            usdtSpark = emptyList(),
            lastKnownUsdToman = 69_000.0
        )
        assertEquals(69_000.0, tier2.usdToman, 0.01)
        assertEquals(TomanRateBasis.CACHED_USD_ANCHOR, tier2.rateBasis)

        val tier3 = MarketPriceMapper.resolveFreeMarketUsd(
            wallexUsdt = null,
            bitpinUsdt = null,
            nobitexUsdtToman = null,
            usdtSpark = emptyList(),
            lastKnownUsdToman = null
        )
        assertEquals(MarketPriceMapper.DEFAULT_OFFLINE_USD_TOMAN, tier3.usdToman, 0.01)
        assertEquals(TomanRateBasis.OFFLINE_REFERENCE, tier3.rateBasis)
    }


    @Test
    fun `mapCryptoAsset has no price without an Iranian exchange quote`() {
        val btcSpec = MarketPriceMapper.SUPPORTED_CRYPTOS.first { it.id == "BTC" }
        val asset = MarketPriceMapper.mapCryptoAsset(
            spec = btcSpec,
            usdtToman = 72_000.0,
            usdtChangePct = 0.5,
            wallex = null,
            bitpin = null,
            nobitexUsdtToman = null,
            sparkInput = emptyList(),
            nowMillis = 999L
        )
        assertNull(asset)
        assertTrue("TON is not in the catalog: no Iranian exchange trades it", MarketPriceMapper.SUPPORTED_CRYPTOS.none { it.id == "TON" })
    }

    @Test
    fun `TomanRateBasis localizes summary text cleanly for Persian UI`() {
        val en = "Free Market (USDT 24/7) • Wallex • Bitpin"
        val fa = TomanRateBasis.localizeSummary(en, isFa = true)
        assertTrue(fa.contains("تتر آزاد (۲۴ ساعته)"))
        assertTrue(fa.contains("Wallex"))
        assertEquals(en, TomanRateBasis.localizeSummary(en, isFa = false))
    }
}

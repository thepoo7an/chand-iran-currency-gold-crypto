package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.CryptoPriceMapper
import ir.thepoo7an.chand.network.GoldPriceMapper
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Binance is optional (decision 2026-12-03, Option A + B):
 * - a crypto asset's dollar price is the cross-source result of the Iranian exchanges' USDT pairs
 *   (Binance only adds one more input), with the 24h change and high/low taken from the USDT side;
 * - a dollar price derived from a Toman quote is a last resort, labelled as calculated, and never a Toman input;
 * - gold falls back to a domestic PAXG/XAUT token for its change, high/low and sparkline, and never borrows the
 *   USD/Toman change or the USDT curve;
 * - TON (no Iranian market) stays in the list as unavailable instead of disappearing.
 *
 * The exchange payloads are the real responses saved on 2026-12-03 (see the provider contract tests).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class BinanceOptionalPricingTest {

    private companion object {
        /** A moment right after the fixtures were recorded (Bitpin stamps ~1_796_296_154 s). */
        const val NOW = 1_796_296_200_000L
        const val USDT_TOMAN = 306_000.0

        /** When the crypto fixtures were recorded (Bitpin `timestamp` 1796296154 = 11:09:14 UTC). */
        const val FIXTURE_CAPTURE_DATE = "Thu, 03 Dec 2026 11:09:14 GMT"

        fun fixture(path: String): String = requireNotNull(
            BinanceOptionalPricingTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        val nobitex: Map<String, ExchangeQuote> by lazy {
            NobitexMarketService.parseMarketStatsPayload(fixture("nobitex/market_stats.json"))
        }
        val bitpin: Map<String, ExchangeQuote> by lazy {
            BitpinMarketService.parseQuotesPayload(fixture("bitpin/tickers.json"), NOW)
        }
        val wallex: Map<String, ExchangeQuote> by lazy {
            WallexMarketService.parseQuotesPayload(fixture("wallex/markets.json"), NOW)
        }

        fun spec(id: String) = MarketPriceMapper.SUPPORTED_CRYPTOS.first { it.id == id }
    }

    @Before
    fun setUp() {
        LiveConfigRegistry.resetToDefault()
    }

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
    }

    private fun mapBtc(
        binance: ExchangeQuote? = null,
        binanceFailed: Boolean = true,
        wallexQuote: ExchangeQuote? = wallex["BTC"],
        bitpinQuote: ExchangeQuote? = bitpin["BTC"],
        nobitexQuote: ExchangeQuote? = nobitex["BTC"],
        usdtTomanBySource: Map<String, Double> = emptyMap()
    ): MarketAsset? = MarketPriceMapper.mapCryptoAsset(
        spec = spec("BTC"),
        usdtToman = USDT_TOMAN,
        usdtChangePct = 0.0,
        wallex = wallexQuote,
        bitpin = bitpinQuote,
        binance = binance,
        nobitexUsdtToman = null,
        sparkInput = emptyList(),
        nowMillis = NOW,
        binanceFailed = binanceFailed,
        nobitex = nobitexQuote,
        usdtTomanBySource = usdtTomanBySource
    )

    @Test
    fun `without Binance the dollar price is the median of the three Iranian USDT pairs`() {
        val btc = requireNotNull(mapBtc())

        // Nobitex 53,299.25 · Bitpin 53,044.62 · Wallex 53,683.89 -> median is Nobitex's.
        assertEquals(53_299.25, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals("Calculated Median (Nobitex+Bitpin+Wallex)", btc.usdPriceSourceLabel)
        assertEquals("the USDT-side change of the selected source", -10.87, btc.change24hPercent, 1e-9)
        assertTrue(btc.isChange24hAvailable)
        assertEquals(60_121.43, btc.high24hUsd ?: 0.0, 1e-6)
        assertEquals(52_666.0, btc.low24hUsd ?: 0.0, 1e-6)
        assertEquals(53_299.25 * -10.87 / 100.0, btc.change24hUsd ?: 0.0, 1e-6)
        assertEquals("median", ProviderLabels.usdSourceShort(btc.usdPriceSourceLabel, isFa = false))
        assertEquals("میانه", ProviderLabels.usdSourceShort(btc.usdPriceSourceLabel, isFa = true))
    }

    @Test
    fun `the Toman price counts Nobitex Rial as a third market and never a derived dollar price`() {
        val btc = requireNotNull(mapBtc())

        // Wallex 16,450,255,773 · Bitpin 16,226,057,767 · Nobitex 163,800,000,000 Rial -> median Nobitex.
        assertEquals(16_380_000_000.0, btc.priceToman, 1e-3)
        assertEquals("Calculated Median (Wallex+Bitpin+Nobitex)", btc.sourceLabel)
        assertEquals(
            "only real Toman markets and the Binance slot are candidates",
            setOf("Wallex", "Bitpin", "Nobitex", "Binance"),
            btc.candidates.map { it.sourceName }.toSet()
        )
        val binanceRow = btc.candidates.single { it.sourceName == "Binance" }
        assertEquals(CandidateExclusionReason.PROVIDER_FAILURE, binanceRow.exclusionReason)
    }

    @Test
    fun `Binance is one more USDT input when it answers`() {
        val binanceBtc = ExchangeQuote(
            priceToman = null,
            priceUsd = 53_250.0,
            changePct = -10.5,
            highUsd = 60_000.0,
            lowUsd = 52_500.0,
            timestampMillis = NOW - 30_000L,
            usdChangePct = -10.5
        )

        val btc = requireNotNull(mapBtc(binance = binanceBtc, binanceFailed = false))

        // Four inputs: 53,044.62 · 53,250 · 53,299.25 · 53,683.89 -> median (53,250 + 53,299.25) / 2.
        assertEquals((53_250.0 + 53_299.25) / 2.0, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals("Calculated Median (Nobitex+Bitpin+Wallex+Binance)", btc.usdPriceSourceLabel)
        assertTrue("Binance also joins the Toman consensus", btc.candidates.any { it.sourceName == "Binance" && it.exclusionReason == null })
    }

    @Test
    fun `two disagreeing USDT pairs fall back to the primary under the existing threshold`() {
        val btc = requireNotNull(
            mapBtc(
                wallexQuote = null,
                bitpinQuote = ExchangeQuote(16_226_057_767.0, 60_000.0, -9.64, usdChangePct = 2.0, timestampMillis = NOW),
                nobitexQuote = nobitex["BTC"]
            )
        )

        // 60,000 vs 53,299.25 is far beyond cryptoDisagreementThresholdPct (4 %): the primary (Nobitex) wins.
        assertEquals(53_299.25, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals("Nobitex", btc.usdPriceSourceLabel)
        assertEquals(-10.87, btc.change24hPercent, 1e-9)
    }

    @Test
    fun `the dollar change comes from the USDT pair, not from the Toman pair`() {
        val onlyWallex = ExchangeQuote(
            priceToman = 16_450_255_773.0,
            priceUsd = 53_683.89,
            changePct = -8.01,
            usdChangePct = -9.97
        )

        val btc = requireNotNull(mapBtc(wallexQuote = onlyWallex, bitpinQuote = null, nobitexQuote = null))

        assertEquals("Wallex", btc.usdPriceSourceLabel)
        assertEquals(-9.97, btc.change24hPercent, 1e-9)
    }

    @Test
    fun `with no USDT pair at all the dollar price is calculated per exchange and the change is unavailable`() {
        val tomanOnly = ExchangeQuote(priceToman = 16_450_255_773.0, priceUsd = null, changePct = -8.01)

        val btc = requireNotNull(
            mapBtc(
                wallexQuote = tomanOnly,
                bitpinQuote = null,
                nobitexQuote = null,
                usdtTomanBySource = mapOf("Wallex" to 306_534.0, "Bitpin" to 305_432.0)
            )
        )

        assertEquals(16_450_255_773.0 / 306_534.0, btc.priceUsd ?: 0.0, 1e-6)
        assertTrue(btc.usdPriceSourceLabel.startsWith(CryptoPriceMapper.CALCULATED_USD_LABEL_PREFIX))
        assertEquals(CryptoPriceMapper.CALCULATED_USD_LABEL_PREFIX, ProviderLabels.CALCULATED_USD_PREFIX)
        assertEquals("محاسبه‌ای", ProviderLabels.usdSourceShort(btc.usdPriceSourceLabel, isFa = true))
        assertFalse("a Toman-side change is not a dollar change", btc.isChange24hAvailable)
        assertEquals(0.0, btc.change24hPercent, 0.0)
        assertNull(btc.high24hUsd)
        assertEquals("the Toman price is still Wallex's own", 16_450_255_773.0, btc.priceToman, 1e-3)
    }

    @Test
    fun `TON without Binance keeps its row, cached when possible, otherwise unavailable`() {
        val ton = MarketPriceMapper.mapCryptoAsset(
            spec = spec("TON"),
            usdtToman = USDT_TOMAN,
            usdtChangePct = 0.0,
            wallex = wallex["TON"],
            bitpin = bitpin["TON"],
            binance = null,
            nobitexUsdtToman = null,
            sparkInput = emptyList(),
            nowMillis = NOW,
            binanceFailed = true,
            nobitex = nobitex["TON"]
        )
        assertNull("no Iranian exchange publishes a live TON price", ton)

        val placeholder = CryptoPriceMapper.unavailableCryptoAsset(spec("TON"), cached = null, nowMillis = NOW, failedSources = listOf("Binance"))
        assertEquals("TON", placeholder.id)
        assertEquals(DataFreshness.UNAVAILABLE, placeholder.freshness)
        assertEquals(0.0, placeholder.priceToman, 0.0)
        assertFalse(placeholder.hasUsablePrimaryPrice)
        assertEquals(CandidateExclusionReason.PROVIDER_FAILURE, placeholder.candidates.single().exclusionReason)

        val cachedTon = placeholder.copy(priceToman = 900_000.0, priceUsd = 3.0, freshness = DataFreshness.LIVE)
        val fromCache = CryptoPriceMapper.unavailableCryptoAsset(spec("TON"), cached = cachedTon, nowMillis = NOW)
        assertEquals(DataFreshness.CACHED, fromCache.freshness)
        assertEquals(900_000.0, fromCache.priceToman, 0.0)
    }

    @Test
    fun `gold never borrows the USD change or the USDT curve`() {
        val golds = MarketPriceMapper.mapGoldAssets(
            tgju = emptyMap(),
            usdToman = 306_000.0,
            usdChangePct = 1.76,
            usdBasisFreshness = DataFreshness.LIVE,
            usdSourceTimestampMillis = NOW,
            goldSpotCandidates = listOf(
                MarketPriceMapper.PriceCandidate("GoldAPI", 3_700.0, isPrimary = true, timestampMillis = NOW)
            ),
            paxgQuote = null,
            tgjuGoldRecent = emptyList(),
            goldSpark = emptyList(),
            usdtSpark = listOf(300_000.0, 301_000.0, 302_000.0, 303_000.0, 306_000.0),
            cachedAssetsById = emptyMap(),
            nowMillis = NOW,
            binanceFailed = true
        )

        val xau = golds.first { it.id == "XAU_OZ" }
        assertFalse(xau.isChange24hAvailable)
        assertEquals(0.0, xau.change24hPercent, 0.0)
        assertTrue("the USDT curve is not drawn as gold", xau.sparkline.isEmpty())
        val gram18 = golds.first { it.id == "GOLD_18K" }
        assertFalse(gram18.isChange24hAvailable)
        assertTrue(gram18.sparkline.isEmpty())
    }

    @Test
    fun `a domestic PAXG quote feeds the ounce change, high and low under a token label`() {
        val paxg = requireNotNull(nobitex["PAXG"])
        val tokenQuote = ExchangeQuote(
            priceToman = null,
            priceUsd = paxg.priceUsd,
            changePct = paxg.usdChangePct ?: Double.NaN,
            highUsd = paxg.highUsd,
            lowUsd = paxg.lowUsd,
            usdChangePct = paxg.usdChangePct
        )
        val goldSpark = listOf(3_623.0, 3_640.0, 3_655.0, 3_700.0, 3_721.0)

        val golds = MarketPriceMapper.mapGoldAssets(
            tgju = emptyMap(),
            usdToman = 306_000.0,
            usdChangePct = 1.76,
            usdBasisFreshness = DataFreshness.LIVE,
            usdSourceTimestampMillis = NOW,
            goldSpotCandidates = emptyList(),
            paxgQuote = tokenQuote,
            tgjuGoldRecent = emptyList(),
            goldSpark = goldSpark,
            usdtSpark = emptyList(),
            cachedAssetsById = emptyMap(),
            nowMillis = NOW,
            binanceFailed = true,
            paxgSourceName = GoldPriceMapper.domesticTokenSourceName("PAXG", "Nobitex")
        )

        val xau = golds.first { it.id == "XAU_OZ" }
        assertEquals(3_721.0, xau.priceUsd ?: 0.0, 1e-6)
        assertEquals("PAXG (Nobitex) + USD", xau.sourceLabel)
        assertEquals("the token's own USDT change, not the dollar's 1.76 %", 2.7, xau.change24hPercent, 1e-9)
        assertTrue(xau.isChange24hAvailable)
        assertEquals(3_721.0 * 306_000.0, xau.high24hToman ?: 0.0, 1e-3)
        assertEquals(3_603.0 * 306_000.0, xau.low24hToman ?: 0.0, 1e-3)
        assertEquals(5, xau.sparkline.size)
        assertTrue(xau.candidates.any { it.sourceName == "PAXG (Nobitex)" })
    }

    @Test
    fun `a full refresh with Binance blocked still prices crypto and gold, and keeps TON`() = runBlocking {
        val nobitexStats = fixture("nobitex/market_stats.json")
        val nobitexPaxgUdf = fixture("nobitex/udf_history_paxgusdt.json")
        val bitpinTickers = fixture("bitpin/tickers.json")
        val bitpinCandles = fixture("bitpin/candles_paxg_usdt_1h.json")
        val wallexMarkets = fixture("wallex/markets.json")
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                val query = req.url.query.orEmpty()
                val (code, body) = when {
                    host.contains("binance") -> 451 to """{"code":0,"msg":"restricted location"}"""
                    host == "apiv2.nobitex.ir" && path.startsWith("/market/stats") -> 200 to nobitexStats
                    host == "apiv2.nobitex.ir" && path.startsWith("/market/udf/history") && query.contains("symbol=PAXGUSDT") ->
                        200 to nobitexPaxgUdf
                    host == "api.bitpin.ir" && path.startsWith("/api/v1/mkt/tickers") -> 200 to bitpinTickers
                    host == "api.bitpin.ir" && path.startsWith("/api/v1/mkt/candles") -> 200 to bitpinCandles
                    host == "api.wallex.ir" && path == "/v1/markets" -> 200 to wallexMarkets
                    host.contains("wallex") || host.contains("nobitex") -> 200 to """{"s":"no_data"}"""
                    else -> 404 to """{"error":"not found"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    // The fixtures were captured at 11:09:14 UTC (Bitpin's own timestamps); Nobitex stats and
                    // Wallex markets take their time from this header, so every source is as old as it
                    // really was and the result does not depend on when the test runs.
                    .header("Date", FIXTURE_CAPTURE_DATE)
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val result = MarketRemoteDataSource(client = client)
            .fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
        val byId = result.assets.associateBy { it.id }

        val btc = requireNotNull(byId["BTC"]) { "BTC must be priced without Binance: ${result.assets.map { it.id }}" }
        assertEquals(53_299.25, btc.priceUsd ?: 0.0, 1e-6)
        assertEquals(16_380_000_000.0, btc.priceToman, 1e-3)
        assertTrue(result.sourceSummary.contains("Nobitex"))
        assertFalse(result.sourceSummary.contains("Binance"))

        listOf("ETH", "SOL", "BNB", "XRP", "DOGE").forEach { id ->
            val asset = requireNotNull(byId[id]) { "$id missing" }
            assertTrue("$id has a Toman price", asset.priceToman > 0.0)
            assertNotNull("$id has a dollar price", asset.priceUsd)
        }

        val ton = requireNotNull(byId["TON"]) { "TON must stay in the list" }
        assertEquals(DataFreshness.UNAVAILABLE, ton.freshness)
        assertEquals(0.0, ton.priceToman, 0.0)

        val xau = requireNotNull(byId["XAU_OZ"])
        assertEquals("PAXG (Bitpin) + USD", xau.sourceLabel)
        assertEquals(3_727.20, xau.priceUsd ?: 0.0, 1e-6)
        assertEquals(2.7599, xau.change24hPercent, 1e-9)
        assertTrue("the 24h gold shape comes from Nobitex PAXG/USDT", xau.sparkline.size >= 4)
    }
}

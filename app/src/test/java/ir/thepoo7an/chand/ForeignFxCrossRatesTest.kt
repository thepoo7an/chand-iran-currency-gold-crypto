package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.FiatCrossRates
import ir.thepoo7an.chand.network.FiatPriceMapper
import ir.thepoo7an.chand.network.ForeignFxCrossRateService
import ir.thepoo7an.chand.network.FxRateTable
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.LiveFetchBudget
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.ui.strings.DerivedFxStrings
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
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
import java.io.IOException
import java.net.UnknownHostException
import java.util.Collections
import kotlin.math.abs

/**
 * Fiats without an Iranian source derived as `USD × USD-per-unit` from the daily foreign cross rates
 * (owner exception 2026-12-06): parsing, the derivation math, the mirror fallback order, the cache, and the
 * charts. USD itself never uses the cross rates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class ForeignFxCrossRatesTest {

    private companion object {
        const val EPS = 1e-6
        val WANTED = setOf("EUR", "AED", "GBP", "KWD", "TRY", "CAD", "CHF", "CNY", "AUD", "JPY", "SAR", "IQD", "AFN")

        fun fixture(path: String): String = requireNotNull(
            ForeignFxCrossRatesTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }

        /** Shape of the real 2026-12-05 payload (values from that day's file). */
        fun usdPayload(date: String, eur: Double = 0.92359085, extra: String = ""): String = """
            {"date":"$date","usd":{"eur":$eur,"aed":3.6725,"gbp":0.76963221,"kwd":0.31130405,"try":50.97870709,
            "cad":1.42329075,"chf":0.85210489,"cny":6.66472341,"aud":1.51897818,"jpy":160.72987761,"sar":3.75,
            "iqd":1513.48298758,"afn":67.72655467,"btc":0.0000108,"irr":42000$extra}}
        """.trimIndent()

        fun ok(chain: Interceptor.Chain, body: String, code: Int = 200): Response = Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .header("Content-Type", "application/json")
            .body(body.toResponseBody(null))
            .build()

        /** `latest` / `yyyy-MM-dd` from either mirror's URL. */
        fun dateToken(url: okhttp3.HttpUrl): String? {
            if (url.host == ForeignFxCrossRateService.PRIMARY_HOST) {
                return Regex("""currency-api@([^/]+)/""").find(url.encodedPath)?.groupValues?.get(1)
            }
            if (url.host.endsWith(".currency-api.pages.dev")) return url.host.removeSuffix(".currency-api.pages.dev")
            return null
        }

        fun today(): Long = Math.floorDiv(System.currentTimeMillis(), FiatCrossRates.DAY_MILLIS)
    }

    @Before
    fun setUp() = LiveConfigRegistry.resetToDefault()

    @After
    fun tearDown() = LiveConfigRegistry.resetToDefault()

    // ------------------------------------------------------------------ parsing and math

    @Test
    fun `parses the dataset payload and keeps only the wanted codes`() {
        val table = FiatCrossRates.parseUsdTable(usdPayload("2026-12-05"), WANTED, "P", fetchedAtMillis = 42L)
        assertNotNull(table)
        table!!
        assertEquals("2026-12-05", table.date)
        assertEquals(WANTED, table.unitsPerUsd.keys)
        assertEquals(0.92359085, table.unitsPerUsd.getValue("EUR"), EPS)
        assertEquals(67.72655467, table.unitsPerUsd.getValue("AFN"), EPS)
        assertEquals(1513.48298758, table.unitsPerUsd.getValue("IQD"), EPS)
        assertFalse("IRR is never taken from abroad", "IRR" in table.unitsPerUsd)
        assertEquals(42L, table.fetchedAtMillis)
        assertEquals(FiatCrossRates.epochDayOf("2026-12-05")!! * FiatCrossRates.DAY_MILLIS, table.dateMillis)
    }

    @Test
    fun `rejects payloads without a real date, without rates, or with broken values`() {
        assertNull(FiatCrossRates.parseUsdTable("<html>blocked</html>", WANTED, "P", 0L))
        assertNull(FiatCrossRates.parseUsdTable("""{"date":"2026-02-31","usd":{"eur":0.9}}""", WANTED, "P", 0L))
        assertNull(FiatCrossRates.parseUsdTable("""{"date":"2026-12-05"}""", WANTED, "P", 0L))
        assertNull(FiatCrossRates.parseUsdTable("""{"date":"2026-12-05","usd":{"xyz":1.0}}""", WANTED, "P", 0L))
        val partial = FiatCrossRates.parseUsdTable(
            """{"date":"2026-12-05","usd":{"eur":-1,"gbp":0,"aed":"x","sar":3.75}}""", WANTED, "P", 0L
        )
        assertEquals(mapOf("SAR" to 3.75), partial!!.unitsPerUsd)
    }

    @Test
    fun `derived price is USD divided by units per dollar, per one unit or per hundred`() {
        assertEquals(323_000.0, FiatCrossRates.derivedToman(298_000.0, 298_000.0 / 323_000.0)!!, 1e-6)
        // EUR at 0.92359085 per USD with the dollar at 300,000 Toman.
        assertEquals(300_000.0 / 0.92359085, FiatCrossRates.derivedToman(300_000.0, 0.92359085)!!, 1e-6)
        // JPY: per one yen (as the app shows it) and the per-100 rule if a unit ever needs it.
        val perYen = FiatCrossRates.derivedToman(300_000.0, 160.72987761)!!
        assertEquals(1_866.48, perYen, 0.01)
        assertEquals(perYen * 100.0, FiatCrossRates.derivedToman(300_000.0, 160.72987761, quoteUnits = 100)!!, 1e-6)
        // IQD per one dinar: ~198 Toman, not 1000x off.
        assertEquals(198.22, FiatCrossRates.derivedToman(300_000.0, 1513.48298758)!!, 0.01)
        assertEquals(1, FiatCrossRates.quoteUnitsFor("JPY"))
        assertEquals(1, FiatCrossRates.quoteUnitsFor("IQD"))
        assertNull(FiatCrossRates.derivedToman(0.0, 0.9))
        assertNull(FiatCrossRates.derivedToman(300_000.0, 0.0))
        assertNull(FiatCrossRates.derivedToman(Double.NaN, 0.9))
    }

    @Test
    fun `24h change combines the dollar change with the currency's move against the dollar`() {
        // Dollar +1%, euro +2% against the dollar (0.9 -> 0.9/1.02 per USD) => +3.02%.
        assertEquals(3.02, FiatCrossRates.combinedChangePct(1.0, 0.9 / 1.02, 0.9), 1e-9)
        // No previous day: only the dollar's change.
        assertEquals(1.0, FiatCrossRates.combinedChangePct(1.0, 0.9, null), 1e-12)
        assertTrue(FiatCrossRates.isPlausibleMove(0.92, 0.90))
        assertFalse("a 50% one-day jump is a broken value", FiatCrossRates.isPlausibleMove(1.35, 0.90))
    }

    @Test
    fun `calendar helpers round-trip`() {
        assertEquals(0L, FiatCrossRates.epochDayOf("1970-01-01"))
        assertEquals("2026-12-05", FiatCrossRates.dateOfEpochDay(FiatCrossRates.epochDayOf("2026-12-05")!!))
        assertEquals("2024-02-29", FiatCrossRates.dateOfEpochDay(FiatCrossRates.epochDayOf("2024-03-01")!! - 1L))
        assertNull(FiatCrossRates.epochDayOf("2025-02-29"))
        assertEquals("2026-12-05", FiatCrossRates.dateOfEpochSecond(1_796_428_800L + 86_399L))
        assertTrue(ForeignFxCrossRateService.isValidDateToken("latest"))
        assertTrue(ForeignFxCrossRateService.isValidDateToken("2026-12-05"))
        assertFalse(ForeignFxCrossRateService.isValidDateToken("../../evil"))
    }

    @Test
    fun `labels say the price is derived, in both languages`() {
        assertEquals(ProviderLabels.DERIVED_FX_LABEL, FiatCrossRates.DERIVED_SOURCE_LABEL)
        assertEquals("محاسبه‌شده از دلار و نرخ جهانی", ProviderLabels.short(FiatCrossRates.DERIVED_SOURCE_LABEL, isFa = true))
        assertEquals(DerivedFxStrings.FA.label, ProviderLabels.short(FiatCrossRates.DERIVED_SOURCE_LABEL, isFa = true))
        assertEquals(DerivedFxStrings.EN.label, ProviderLabels.short(FiatCrossRates.DERIVED_SOURCE_LABEL, isFa = false))
        assertEquals("نرخ جهانی (jsDelivr)", ProviderLabels.short(ForeignFxCrossRateService.PROVIDER_PRIMARY, isFa = true))
        assertEquals("نرخ جهانی (Cloudflare)", ProviderLabels.short(ForeignFxCrossRateService.PROVIDER_FALLBACK, isFa = true))
        assertTrue(ProviderLabels.isDerivedFx(FiatCrossRates.DERIVED_SOURCE_LABEL))
        assertFalse(ProviderLabels.isDerivedFx("Calculated Median (Wallex+Bitpin)"))
        assertTrue(DerivedFxStrings.FA.explanation.contains("ممکن است متفاوت باشد"))
    }

    // ------------------------------------------------------------------ mapping

    private fun usd(
        basis: TomanRateBasis = TomanRateBasis.USDT_FREE_MARKET_MEDIAN,
        freshness: DataFreshness = DataFreshness.LIVE,
        price: Double = 300_000.0,
        changePct: Double = 1.0
    ) = MarketPriceMapper.ResolvedUsdRate(
        usdToman = price,
        usdtToman = price,
        usdChangePct = changePct,
        usdChangeToman = price * changePct / 100.0,
        usdtChangePct = changePct,
        rateBasis = basis,
        usdSourceLabel = "Calculated Median (Wallex+Bitpin+Nobitex) (USDT Free)",
        usdFreshness = freshness,
        usdSourceTimestampMillis = 1_000L
    )

    private val eurSpec get() = MarketPriceMapper.SUPPORTED_FIATS.first { it.id == "EUR" }

    private fun table(date: String, eur: Double, prevEur: Double? = null, fetchedAt: Long = 5L) = FxRateTable(
        date = date,
        unitsPerUsd = mapOf("EUR" to eur, "AFN" to 67.7),
        providerId = ForeignFxCrossRateService.PROVIDER_PRIMARY,
        fetchedAtMillis = fetchedAt,
        previous = prevEur?.let {
            FxRateTable(
                FiatCrossRates.dateOfEpochDay(FiatCrossRates.epochDayOf(date)!! - 1L),
                mapOf("EUR" to it),
                ForeignFxCrossRateService.PROVIDER_PRIMARY,
                fetchedAt
            )
        }
    )

    @Test
    fun `a derived row is labelled, calculated, carries its cross rate and follows the dollar's freshness`() {
        val now = (FiatCrossRates.epochDayOf("2026-12-06")!!) * FiatCrossRates.DAY_MILLIS + 3_600_000L
        val eur = FiatPriceMapper.mapDerivedFiat(eurSpec, usd(), table("2026-12-05", 0.92, prevEur = 0.93), emptyList(), now)!!
        assertEquals(300_000.0 / 0.92, eur.priceToman, 1e-6)
        assertEquals(1.0 / 0.92, eur.priceUsd!!, 1e-9)
        assertEquals(FiatCrossRates.DERIVED_SOURCE_LABEL, eur.sourceLabel)
        assertTrue(eur.isCalculatedPrice)
        assertEquals(DataFreshness.LIVE, eur.freshness)
        assertEquals("the dollar's timestamp, not the rate's day", 1_000L, eur.sourceTimestampMillis)
        assertEquals(FiatCrossRates.combinedChangePct(1.0, 0.92, 0.93), eur.change24hPercent, 1e-9)
        val rec = eur.candidates.single()
        assertEquals(ForeignFxCrossRateService.PROVIDER_PRIMARY, rec.sourceName)
        assertEquals(0.92, rec.rawPrice!!, 1e-12)
        assertEquals("2026-12-05", rec.sourceTimestampRaw)
        assertTrue(rec.detail.startsWith(FiatCrossRates.DETAIL_PREFIX))

        // A cached dollar makes the derived row cached; an old cross-rate day makes it delayed.
        assertEquals(
            DataFreshness.CACHED,
            FiatPriceMapper.mapDerivedFiat(eurSpec, usd(TomanRateBasis.CACHED_USD_ANCHOR, DataFreshness.CACHED), table("2026-12-05", 0.92), emptyList(), now)!!.freshness
        )
        assertEquals(
            DataFreshness.DELAYED,
            FiatPriceMapper.mapDerivedFiat(eurSpec, usd(), table("2026-11-28", 0.92), emptyList(), now)!!.freshness
        )
        // No dollar at all, no rate, or an implausible jump: no derived row (the caller keeps the cached one).
        assertNull(FiatPriceMapper.mapDerivedFiat(eurSpec, usd(TomanRateBasis.OFFLINE_REFERENCE, DataFreshness.UNAVAILABLE), table("2026-12-05", 0.92), emptyList(), now))
        assertNull(FiatPriceMapper.mapDerivedFiat(eurSpec.copy(fxCode = "XYZ"), usd(), table("2026-12-05", 0.92), emptyList(), now))
        assertNull(FiatPriceMapper.mapDerivedFiat(eurSpec, usd(), table("2026-12-05", 1.5, prevEur = 0.92), emptyList(), now))
    }

    @Test
    fun `the stored snapshot gives the cross rates back, previous day included`() {
        val now = FiatCrossRates.epochDayOf("2026-12-06")!! * FiatCrossRates.DAY_MILLIS
        val eur = FiatPriceMapper.mapDerivedFiat(eurSpec, usd(), table("2026-12-05", 0.92, prevEur = 0.93, fetchedAt = 777L), emptyList(), now)!!
        val restored = FiatCrossRates.tableFromCachedAssets(mapOf("EUR" to eur), mapOf("EUR" to "EUR"), now)!!
        assertEquals("2026-12-05", restored.date)
        assertEquals(0.92, restored.unitsPerUsd.getValue("EUR"), 1e-12)
        assertEquals(777L, restored.fetchedAtMillis)
        val restoredPrev = requireNotNull(restored.previous)
        assertEquals("2026-12-04", restoredPrev.date)
        assertEquals(0.93, restoredPrev.unitsPerUsd.getValue("EUR"), 1e-12)
        assertTrue(FiatCrossRates.isFreshEnough(restored.copy(fetchedAtMillis = now - 60_000L), now))
        assertFalse(FiatCrossRates.isFreshEnough(restored.copy(fetchedAtMillis = now - FiatCrossRates.REFRESH_INTERVAL_MILLIS), now))
        // Too old to use at all.
        assertNull(FiatCrossRates.tableFromCachedAssets(mapOf("EUR" to eur), mapOf("EUR" to "EUR"), now + 30L * FiatCrossRates.DAY_MILLIS))
        // A row that is not derived carries nothing.
        assertNull(FiatCrossRates.tableFromCachedAssets(mapOf("EUR" to eur.copy(candidates = emptyList())), mapOf("EUR" to "EUR"), now))
    }

    // ------------------------------------------------------------------ mirrors and fallback order

    /** The newest published day as the mirrors serve it now: yesterday (UTC). */
    private val latestDate: String get() = FiatCrossRates.dateOfEpochDay(today() - 1L)

    private inner class FxServer(
        var primary: (String) -> Pair<Int, String>? = { d -> 200 to usdPayload(if (d == "latest") latestDate else d) },
        var fallback: (String) -> Pair<Int, String>? = { d -> 200 to usdPayload(if (d == "latest") latestDate else d, eur = 0.9240) }
    ) {
        val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

        fun intercept(chain: Interceptor.Chain): Response? {
            val url = chain.request().url
            val token = dateToken(url) ?: return null
            val isPrimary = url.host == ForeignFxCrossRateService.PRIMARY_HOST
            requests += (if (isPrimary) "primary:" else "fallback:") + token
            val answer = (if (isPrimary) primary else fallback)(token)
                ?: throw UnknownHostException("${url.host} is filtered")
            return ok(chain, answer.second, answer.first)
        }
    }

    private fun fxClient(server: FxServer, iranian: Boolean = false): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            server.intercept(chain)?.let { return@Interceptor it }
            val url = chain.request().url
            val host = url.host
            val path = url.encodedPath
            val body = if (!iranian) null else when {
                host == "api.wallex.ir" && path.startsWith("/v1/markets") -> fixture("wallex/markets.json")
                host == "api.wallex.ir" && path.startsWith("/v1/udf/history") -> fixture("wallex/udf_history.json")
                host == "api.bitpin.ir" && "candles" in path -> fixture("bitpin/candles_paxg_usdt_1h.json")
                host == "api.bitpin.ir" -> fixture("bitpin/tickers.json")
                host == "apiv2.nobitex.ir" && path.startsWith("/market/stats") -> fixture("nobitex/market_stats.json")
                host == "apiv2.nobitex.ir" -> fixture("nobitex/udf_history.json")
                else -> null
            }
            body?.let { ok(chain, it) } ?: throw IOException("host $host is not part of this test")
        })
        .build()

    @Test
    fun `primary mirror answers - the fallback is never asked`() = runBlocking {
        val server = FxServer()
        val health = ProviderHealthRegistry()
        val table = ForeignFxCrossRateService(fxClient(server), health).fetchUsdTable(wanted = WANTED)!!
        assertEquals(ForeignFxCrossRateService.PROVIDER_PRIMARY, table.providerId)
        assertEquals(listOf("primary:latest"), server.requests.toList())
        assertTrue(health.lastSuccessAtMillis(ForeignFxCrossRateService.PROVIDER_PRIMARY) > 0L)
    }

    @Test
    fun `a filtered or failing primary falls back to the Cloudflare mirror`() = runBlocking {
        val filtered = FxServer(primary = { null })
        val health = ProviderHealthRegistry()
        val t1 = ForeignFxCrossRateService(fxClient(filtered), health).fetchUsdTable(wanted = WANTED)!!
        assertEquals(ForeignFxCrossRateService.PROVIDER_FALLBACK, t1.providerId)
        assertEquals(0.9240, t1.unitsPerUsd.getValue("EUR"), 1e-12)
        assertEquals("unreachable foreign host: one attempt, then the fallback", listOf("primary:latest", "fallback:latest"), filtered.requests.toList())
        assertNotNull(health.record(ForeignFxCrossRateService.PROVIDER_PRIMARY).lastFailureKind)
        assertTrue(health.lastSuccessAtMillis(ForeignFxCrossRateService.PROVIDER_FALLBACK) > 0L)

        val blockPage = FxServer(primary = { 200 to "<html>Access denied</html>" })
        assertEquals(
            ForeignFxCrossRateService.PROVIDER_FALLBACK,
            ForeignFxCrossRateService(fxClient(blockPage)).fetchUsdTable(wanted = WANTED)!!.providerId
        )

        val bothDown = FxServer(primary = { null }, fallback = { 403 to "" })
        assertNull(ForeignFxCrossRateService(fxClient(bothDown)).fetchUsdTable(wanted = WANTED))
    }

    @Test
    fun `a dated request must come back as that date`() = runBlocking {
        val wrongDate = FxServer(
            primary = { 200 to usdPayload(latestDate) },
            fallback = { d -> 200 to usdPayload(d) }
        )
        val t = ForeignFxCrossRateService(fxClient(wrongDate)).fetchUsdTable("2026-11-01", WANTED, tracked = false)!!
        assertEquals("2026-11-01", t.date)
        assertEquals(ForeignFxCrossRateService.PROVIDER_FALLBACK, t.providerId)
        assertNull(ForeignFxCrossRateService(fxClient(FxServer())).fetchUsdTable("not-a-date", WANTED))
    }

    // ------------------------------------------------------------------ live pipeline

    private suspend fun refresh(source: MarketRemoteDataSource, cached: Map<String, MarketAsset> = emptyMap()) =
        withContext(Dispatchers.Default) {
            withTimeout(30_000L) { source.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = cached) }
        }

    @Test
    fun `a refresh derives every non-USD fiat from the Iranian dollar and caches the cross rates`() = runBlocking {
        val server = FxServer()
        val source = MarketRemoteDataSource(
            client = fxClient(server, iranian = true),
            health = ProviderHealthRegistry(),
            liveBudget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L)
        )
        val first = refresh(source)
        val usdAsset = first.assets.first { it.id == "USD" }
        assertEquals("USD is untouched: Iranian USDT consensus (${usdAsset.sourceLabel})", TomanRateBasis.USDT_FREE_MARKET_MEDIAN, first.rateBasis)
        assertTrue("USD never carries a cross rate", usdAsset.candidates.none { it.detail.startsWith(FiatCrossRates.DETAIL_PREFIX) })
        val eur = first.assets.first { it.id == "EUR" }
        assertEquals(usdAsset.priceToman / 0.92359085, eur.priceToman, 1e-6)
        assertEquals(FiatCrossRates.DERIVED_SOURCE_LABEL, eur.sourceLabel)
        val afn = first.assets.first { it.id == "AFN" }
        assertEquals(usdAsset.priceToman / 67.72655467, afn.priceToman, 1e-6)
        assertEquals(
            "all 13 fiats derived",
            MarketPriceMapper.SUPPORTED_FIATS.map { it.id }.toSet(),
            first.assets.filter { it.sourceLabel == FiatCrossRates.DERIVED_SOURCE_LABEL }.map { it.id }.toSet()
        )
        assertTrue("gold and crypto never use the cross rates", first.assets.filter { it.category != AssetCategory.FIAT }
            .none { it.sourceLabel == FiatCrossRates.DERIVED_SOURCE_LABEL })
        assertEquals(
            "latest + previous day",
            listOf("primary:latest", "primary:" + FiatCrossRates.dateOfEpochDay(today() - 2L)),
            server.requests.toList()
        )

        // Within the refresh interval the same instance does not ask again.
        refresh(source)
        assertEquals(2, server.requests.size)

        // A new process (new instance, e.g. the widget worker) reuses the rates stored in the snapshot.
        val fresh = MarketRemoteDataSource(
            client = fxClient(server, iranian = true),
            liveBudget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L)
        )
        val third = refresh(fresh, first.assets.associateBy { it.id })
        assertEquals("no new cross-rate request", 2, server.requests.size)
        assertEquals(eur.change24hPercent, third.assets.first { it.id == "EUR" }.change24hPercent, 1e-9)
    }

    @Test
    fun `when both mirrors fail the stored cross rates are used, else the cached row stays cached`() = runBlocking {
        val now = System.currentTimeMillis()
        val day = FiatCrossRates.dateOfEpochDay(today() - 1L)
        val oldFetch = now - 2L * FiatCrossRates.REFRESH_INTERVAL_MILLIS
        val stored = FiatPriceMapper.mapDerivedFiat(eurSpec, usd(), table(day, 0.95, fetchedAt = oldFetch), emptyList(), now)!!
        val down = FxServer(primary = { null }, fallback = { null })
        val source = MarketRemoteDataSource(
            client = fxClient(down, iranian = true),
            liveBudget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L)
        )
        val result = refresh(source, mapOf("EUR" to stored))
        assertEquals("the stale table was due for a refresh: both mirrors tried", listOf("primary:latest", "fallback:latest"), down.requests.toList())
        val usdAsset = result.assets.first { it.id == "USD" }
        val eur = result.assets.first { it.id == "EUR" }
        assertEquals(usdAsset.priceToman / 0.95, eur.priceToman, 1e-6)
        assertEquals(FiatCrossRates.DERIVED_SOURCE_LABEL, eur.sourceLabel)
        assertFalse("GBP had no stored rate", result.assets.any { it.id == "GBP" })

        // No stored rate at all: the previously cached EUR row is kept, marked cached.
        val cachedRow = stored.copy(candidates = emptyList(), sourceLabel = "Old", freshness = DataFreshness.LIVE)
        val noRates = refresh(
            MarketRemoteDataSource(client = fxClient(FxServer(primary = { null }, fallback = { null }), iranian = true),
                liveBudget = LiveFetchBudget(quotesMillis = 8_000L, extrasMillis = 9_000L)),
            mapOf("EUR" to cachedRow)
        )
        val keptEur = noRates.assets.first { it.id == "EUR" }
        assertEquals(DataFreshness.CACHED, keptEur.freshness)
        assertEquals("Old", keptEur.sourceLabel)
    }

    // ------------------------------------------------------------------ charts

    @Test
    fun `a derived fiat chart is the dollar's USDT candles divided by each day's cross rate`() = runBlocking {
        val nowSec = System.currentTimeMillis() / 1000L
        val latestDay = today() - 1L
        fun rateFor(day: Long) = 0.90 + 0.001 * (day % 10)
        val opens = (0 until 36).map { nowSec - 6L * 86_400L + it * 4L * 3_600L }.filter { it < nowSec - 4L * 3_600L }
        val closes = opens.indices.map { 300_000.0 + it * 50.0 }
        val udf = """{"s":"ok","t":[${opens.joinToString(",")}],"c":[${closes.joinToString(",") { "\"$it\"" }}]}"""
        val server = FxServer(primary = { token ->
            val day = if (token == "latest") latestDay else FiatCrossRates.epochDayOf(token)!!
            200 to usdPayload(FiatCrossRates.dateOfEpochDay(day), eur = rateFor(day))
        })
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            server.intercept(chain)?.let { return@Interceptor it }
            val url = chain.request().url
            when {
                url.host == "api.wallex.ir" && "USDTTMN" in url.toString() -> ok(chain, udf)
                else -> ok(chain, """{"s":"no_data"}""")
            }
        }).build()
        val eur = MarketAsset(
            id = "EUR", symbol = "EUR", nameFa = "یورو", nameEn = "Euro", category = AssetCategory.FIAT,
            badgeText = "🇪🇺", accentHex = 0xFF3B82F6, priceToman = 325_000.0, sourceLabel = FiatCrossRates.DERIVED_SOURCE_LABEL
        )
        val history = MarketRemoteDataSource(client = client).fetchAssetHistory(eur, TimeRange.D7)
        assertTrue(history.isRealData)
        assertEquals(FiatCrossRates.DERIVED_SOURCE_LABEL, history.sourceLabel)
        assertTrue("points: ${history.points.size}", history.points.size >= 10)
        history.points.forEach { p ->
            val day = minOf(Math.floorDiv(p.timestampSec, 86_400L), latestDay)
            val usdClose = p.priceToman * rateFor(day)
            assertTrue("point ${p.timestampSec} maps back to a real USDT close ($usdClose)", closes.any { abs(it - usdClose) < 0.01 })
        }
        assertEquals(history.points.maxOf { it.priceToman }, history.rangeHigh!!, 1e-9)
        assertTrue("one request per day, never per point", server.requests.size <= 10)

        // Cross rates unreachable: no chart is invented (the repository falls back to device samples).
        val down = FxServer(primary = { null }, fallback = { null })
        val downClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            down.intercept(chain)?.let { return@Interceptor it }
            ok(chain, udf)
        }).build()
        val empty = MarketRemoteDataSource(client = downClient).fetchAssetHistory(eur.copy(id = "GBP", symbol = "GBP"), TimeRange.D7)
        assertFalse(empty.isRealData)
        assertTrue(empty.points.isEmpty())
    }
}

package ir.thepoo7an.chand

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.HistoryNormalizer
import ir.thepoo7an.chand.network.HistoryNormalizer.ChartDisplayMode
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.ui.components.AssetDetailSheet
import ir.thepoo7an.chand.ui.components.findNearestTimestampIndex
import ir.thepoo7an.chand.ui.components.formatChartAxisPrice
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.theme.ChandTheme
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class HistoricalChartAccuracyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleAsset(
        id: String = "USD",
        symbol: String = "USD",
        category: AssetCategory = AssetCategory.FIAT,
        priceToman: Double = 90_000.0
    ) = MarketAsset(
        id = id,
        symbol = symbol,
        nameFa = symbol,
        nameEn = symbol,
        category = category,
        badgeText = "🇺🇸",
        accentHex = 0xFF10B981,
        priceToman = priceToman,
        change24hPercent = 2.0,
        change24hToman = 1800.0,
        freshness = DataFreshness.LIVE,
        updatedAtMillis = 1_750_000_000_000L
    )

    @Test
    fun `prepareChartSeries sorts deduplicates segments gaps and avoids synthetic fill when below 2 points`() {
        val baseTs = 1_750_000_000L
        val raw = listOf(
            AssetHistoryPoint(baseTs + 7200L, 91_200.0),
            AssetHistoryPoint(baseTs, 90_000.0),
            AssetHistoryPoint(baseTs, 90_100.0), // duplicate ts -> latest wins
            AssetHistoryPoint(baseTs + 3600L, 90_500.0),
            AssetHistoryPoint(baseTs + 3600L * 8L, 92_000.0), // gap > 2h threshold for 24H
            AssetHistoryPoint(baseTs + 3600L * 9L, 92_400.0),
            AssetHistoryPoint(baseTs + 3600L * 10L, -50.0) // invalid <= 0 rejected
        )

        val prepared = HistoryNormalizer.prepareChartSeries(
            points = raw,
            range = TimeRange.H24,
            nowSec = baseTs + 3600L * 10L,
            applyRangeCutoff = true,
            removeSpikes = false
        )

        assertTrue(prepared.hasSufficientHistory)
        assertEquals(5, prepared.observationCount)
        assertEquals(listOf(90_100.0, 90_500.0, 91_200.0, 92_000.0, 92_400.0), prepared.points.map { it.priceToman })
        assertTrue(prepared.hasGaps)
        assertEquals(2, prepared.segments.size)
        assertEquals(3, prepared.segments[0].size)
        assertEquals(2, prepared.segments[1].size)
        assertEquals(1, prepared.gaps.size)
        assertEquals(baseTs + 7200L, prepared.gaps.first().afterTimestampSec)
        assertEquals(baseTs + 3600L * 8L, prepared.gaps.first().beforeTimestampSec)

        // Single valid point must NOT fabricate sufficient history
        val singlePointSeries = HistoryNormalizer.prepareChartSeries(
            points = listOf(AssetHistoryPoint(baseTs, 90_000.0)),
            range = TimeRange.H24,
            nowSec = baseTs + 100L,
            applyRangeCutoff = true
        )
        assertFalse(singlePointSeries.hasSufficientHistory)
        assertEquals(1, singlePointSeries.observationCount)
    }

    @Test
    fun `findNearestTimestampIndex uses proportional timestamps rather than uniform spacing`() {
        val points = listOf(
            AssetHistoryPoint(1_000L, 100.0),
            AssetHistoryPoint(1_100L, 102.0),
            AssetHistoryPoint(2_000L, 110.0)
        )
        // Touch at 35% width -> timestamp = 1350 -> nearest to t=1100 (index 1, dist=250 vs index 2 dist=650)
        assertEquals(
            1,
            findNearestTimestampIndex(
                touchX = 35f,
                widthPx = 100f,
                horizontalPadPx = 0f,
                points = points,
                minTs = 1_000L,
                maxTs = 2_000L
            )
        )
        // Touch at 80% width -> timestamp = 1800 -> nearest to t=2000 (index 2)
        assertEquals(
            2,
            findNearestTimestampIndex(
                touchX = 80f,
                widthPx = 100f,
                horizontalPadPx = 0f,
                points = points,
                minTs = 1_000L,
                maxTs = 2_000L
            )
        )

        // Y-axis formatter respects units & Persian digits
        assertEquals("90,000", formatChartAxisPrice(90_000.0, isUsdPerBarrel = false, usePersianDigits = false))
        assertEquals("$74.5", formatChartAxisPrice(74.5, isUsdPerBarrel = true, usePersianDigits = false))
    }

    @Test
    fun `AssetDetailSheet switches between Line and Bar mode and shows gap badge and honest insufficient history state`() {
        val baseTs = 1_750_000_000L
        val gappedHistory = listOf(
            AssetHistoryPoint(baseTs, 88_000.0),
            AssetHistoryPoint(baseTs + 3600L, 88_500.0),
            AssetHistoryPoint(baseTs + 3600L * 2L, 88_900.0),
            AssetHistoryPoint(baseTs + 3600L * 10L, 90_000.0),
            AssetHistoryPoint(baseTs + 3600L * 11L, 90_400.0)
        )
        val prefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false)

        composeRule.setContent {
            ChandTheme(themeMode = ThemeMode.AMOLED, language = AppLanguage.EN) {
                AssetDetailSheet(
                    asset = sampleAsset(),
                    isPinned = false,
                    historyPoints = gappedHistory,
                    historySourceLabel = "Wallex",
                    isHistoryLoading = false,
                    selectedRange = TimeRange.H24,
                    prefs = prefs,
                    strings = EnStrings,
                    onSelectRange = {},
                    onRetryHistory = {},
                    onTogglePin = {},
                    onConvertClick = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("chart_metadata_label").assertExists()
        composeRule.onNodeWithTag("chart_gap_badge").assertExists()
        composeRule.onNodeWithTag("history_chart_${ChartDisplayMode.LINE.name}").assertExists()
        composeRule.onNodeWithTag("chart_mode_bar").performClick()
        composeRule.onNodeWithTag("history_chart_${ChartDisplayMode.BAR.name}").assertExists()
        composeRule.onNodeWithText("Period Change (24H)").assertExists()
    }

    @Test
    fun `AssetDetailSheet renders unavailable empty state when fewer than 2 valid history points exist`() {
        val prefs = AppPreferences(language = AppLanguage.EN, usePersianDigits = false)
        composeRule.setContent {
            ChandTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.EN) {
                AssetDetailSheet(
                    asset = sampleAsset(),
                    isPinned = false,
                    historyPoints = listOf(AssetHistoryPoint(1_750_000_000L, 90_000.0)),
                    historySourceLabel = "",
                    isHistoryLoading = false,
                    selectedRange = TimeRange.H24,
                    prefs = prefs,
                    strings = EnStrings,
                    onSelectRange = {},
                    onRetryHistory = {},
                    onTogglePin = {},
                    onConvertClick = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("history_unavailable_state").assertExists()
        composeRule.onNodeWithText(EnStrings.historyUnavailable).assertExists()
    }

    /**
     * TGJU `today-table-data` rows for the last few seconds (newest first), all on today's Tehran date, as
     * `[priceRial, "HH:MM:SS", change, percent]`.
     */
    private fun todayTicksPayload(pricesRialOldestFirst: List<Long>): Pair<String, List<Long>> {
        val tehran = java.util.TimeZone.getTimeZone("GMT+03:30")
        val nowSec = System.currentTimeMillis() / 1000L
        val cal = java.util.Calendar.getInstance(tehran).apply { timeInMillis = nowSec * 1000L }
        val midnightSec = nowSec - (cal.get(java.util.Calendar.HOUR_OF_DAY) * 3600L +
            cal.get(java.util.Calendar.MINUTE) * 60L + cal.get(java.util.Calendar.SECOND))
        val base = maxOf(nowSec - 10L * pricesRialOldestFirst.size, midnightSec)
        val stamps = pricesRialOldestFirst.indices.map { minOf(base + it * 2L, nowSec) }.distinct()
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).apply { timeZone = tehran }
        val rows = stamps.indices.reversed().joinToString(",") { idx ->
            "[\"${pricesRialOldestFirst[idx]}\", \"${fmt.format(java.util.Date(stamps[idx] * 1000L))}\", \"-\", \"-\"]"
        }
        return """{"data": [$rows]}""" to stamps
    }

    private fun clientServing(route: (okhttp3.HttpUrl) -> String): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val req = chain.request()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(route(req.url).toResponseBody("application/json".toMediaType()))
                .build()
        })
        .build()

    @Test
    fun `gold 24H is TGJU's own intraday ticks, never rescaled toward the live price`() = runTest {
        val (payload, stamps) = todayTicksPayload(listOf(265_000_000L, 265_100_000L, 265_050_000L, 265_200_000L))
        val client = clientServing { url ->
            if ("today-table-data/geram18" in url.toString()) payload else """{"s":"no_data"}"""
        }
        // An inflated live price: a real series must not be rescaled toward it.
        val gold18Asset = sampleAsset(id = "GOLD_18K", symbol = "18K", category = AssetCategory.GOLD, priceToman = 9_999_999.0)
        val result = MarketRemoteDataSource(client = client).fetchAssetHistory(gold18Asset, TimeRange.H24)

        assertTrue(result.isRealData)
        assertEquals("TGJU", result.sourceLabel)
        assertEquals(stamps, result.points.map { it.timestampSec })
        assertEquals(
            listOf(26_500_000.0, 26_510_000.0, 26_505_000.0, 26_520_000.0).take(stamps.size),
            result.points.map { it.priceToman }
        )
        assertFalse(result.points.any { it.priceToman == 9_999_999.0 })
    }

    @Test
    fun `USD 24H comes from TGJU's dollar ticks and never from USDT candles`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        val ts = listOf(nowSec - 14_400L, nowSec - 12_600L, nowSec - 10_800L, nowSec - 7_200L)
        val wallexUsdtPayload = """
            {"s":"ok","t":[${ts.joinToString(",")}],"c":["98000","98200","98100","98300"]}
        """.trimIndent()
        val (payload, stamps) = todayTicksPayload(listOf(1_040_000L, 1_040_500L))
        var tgjuHasTicks = true
        val client = clientServing { url ->
            when {
                "today-table-data/price_dollar_rl" in url.toString() -> if (tgjuHasTicks) payload else """{"data": []}"""
                url.host.contains("wallex.ir") || url.host.contains("nobitex.ir") -> wallexUsdtPayload
                else -> """{"s":"no_data"}"""
            }
        }
        val usd = sampleAsset(id = "USD", symbol = "USD", priceToman = 104_050.0)

        val result = MarketRemoteDataSource(client = client).fetchAssetHistory(usd, TimeRange.H24)
        assertTrue(result.isRealData)
        assertEquals("TGJU", result.sourceLabel)
        assertEquals(stamps, result.points.map { it.timestampSec })
        assertTrue("no USDT candle is drawn as the dollar", result.points.none { it.priceToman in 97_000.0..99_000.0 })

        tgjuHasTicks = false
        val empty = MarketRemoteDataSource(client = client).fetchAssetHistory(usd, TimeRange.H24)
        assertFalse("without TGJU there is no dollar series, not a USDT proxy", empty.isRealData)
        assertTrue(empty.points.isEmpty())
    }

    @Test
    fun `USDT labels have short forms in both languages`() {
        assertEquals("USDT (Wallex)", ir.thepoo7an.chand.ui.strings.ProviderLabels.short("Wallex USDT", isFa = false))
        assertEquals("تتر (والکس)", ir.thepoo7an.chand.ui.strings.ProviderLabels.short("Wallex USDT", isFa = true))
        assertEquals("USDT (Nobitex)", ir.thepoo7an.chand.ui.strings.ProviderLabels.short("Nobitex USDT", isFa = false))
        assertEquals("تتر (نوبیتکس)", ir.thepoo7an.chand.ui.strings.ProviderLabels.short("Nobitex USDT", isFa = true))
        // Combined labels keep every part, so the USDT base never drops out of the label.
        assertEquals("PAXG + تتر (والکس)", ir.thepoo7an.chand.ui.strings.ProviderLabels.short("PAXG + Wallex USDT", isFa = true))
    }

    @Test
    fun `gold 24H without TGJU ticks is empty, never a PAXG or USDT proxy`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        val ts = listOf(nowSec - 14_400L, nowSec - 12_600L, nowSec - 10_800L, nowSec - 7_200L)
        val candles = """
            {"s":"ok","t":[${ts.joinToString(",")}],"c":["98000","98000","98000","98000"]}
        """.trimIndent()
        val client = clientServing { url ->
            when {
                "today-table-data" in url.toString() -> """{"data": []}"""
                url.host.contains("wallex.ir") || url.host.contains("nobitex.ir") || url.host.contains("bitpin.ir") -> candles
                else -> """{"s":"no_data"}"""
            }
        }
        val result = MarketRemoteDataSource(client = client).fetchAssetHistory(
            sampleAsset(id = "GOLD_18K", symbol = "18K", category = AssetCategory.GOLD, priceToman = 12_345_678.0),
            TimeRange.H24
        )
        assertFalse(result.isRealData)
        assertTrue(result.points.isEmpty())
    }
}

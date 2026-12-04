package ir.thepoo7an.chand

import android.content.Context
import androidx.startup.AppInitializer
import androidx.test.core.app.ApplicationProvider
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkManagerInitializer
import ir.thepoo7an.chand.alerts.PriceAlertScheduler
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.ui.strings.WidgetStrings
import ir.thepoo7an.chand.widget.WidgetPeriodicSyncWorker
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * Afghan afghani (AFN) and the 15-minute background refresh (v1.2.0).
 *
 * `tgju/ajax_afn_20261204.json` and `tgju/summary_table_price_afn_20261204.json` are trimmed **real**
 * responses saved on Friday 2026-12-04 ~09:34 UTC from `call1.tgju.org/ajax.json` and
 * `api.tgju.org/v1/market/indicator/summary-table-data/price_afn`; rows are copied unchanged.
 * On the same day open.er-api.com gave 66.542876 AFN per USD.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class AfghaniAndBackgroundIntervalTest {

    private companion object {
        /** Fri, 04 Dec 2026 07:34:30 GMT, the capture day of the other `*_20261204` fixtures. */
        const val CAPTURE_MILLIS = 1_796_369_670_000L
        const val OPEN_ER_AFN_PER_USD = 66.542876
        const val FIFTEEN_MINUTES_MILLIS = 15L * 60L * 1000L

        fun fixture(path: String): String = requireNotNull(
            AfghaniAndBackgroundIntervalTest::class.java.classLoader?.getResourceAsStream("fixtures/$path")
        ) { "fixtures/$path is missing from the test resources" }
            .bufferedReader()
            .use { it.readText() }
    }

    // ------------------------------------------------------------------ AFN catalog

    @Test
    fun `AFN is a supported fiat backed by the TGJU price_afn row`() {
        val spec = MarketPriceMapper.SUPPORTED_FIATS.firstOrNull { it.id == "AFN" }
        assertNotNull("AFN must be in the currency catalog", spec)
        spec!!
        assertEquals("AFN", spec.symbol)
        assertEquals("افغانی افغانستان", spec.nameFa)
        assertEquals("Afghan Afghani", spec.nameEn)
        assertEquals("🇦🇫", spec.badge)
        assertEquals("price_afn", spec.tgjuKey)
        assertEquals("AFN", spec.fxCode)
        assertEquals("price_afn", TgjuMarketService.DEFAULT_SLUGS["AFN"])
        assertEquals(
            "ids stay unique",
            MarketPriceMapper.SUPPORTED_FIATS.size,
            MarketPriceMapper.SUPPORTED_FIATS.map { it.id }.toSet().size
        )
    }

    @Test
    fun `widgets have short AFN names in both languages`() {
        assertEquals("Afghani", WidgetStrings.EN_SHORT_NAMES["AFN"])
        assertEquals("افغانی", WidgetStrings.FA_SHORT_NAMES["AFN"])
    }

    // ------------------------------------------------------------------ AFN unit

    @Test
    fun `TGJU price_afn is Rial per one afghani and matches the FX cross rate`() {
        val quotes = TgjuMarketService.parseQuotesPayload(fixture("tgju/ajax_afn_20261204.json"))
        val usdToman = quotes.getValue("price_dollar_rl").priceToman
        assertEquals(294_050.0, usdToman, 1e-6)

        val afn = MarketPriceMapper.mapFiatAsset(
            spec = MarketPriceMapper.SUPPORTED_FIATS.first { it.id == "AFN" },
            usdToman = usdToman,
            usdChangePct = 0.0,
            tgjuQuote = quotes.getValue("price_afn"),
            fxPerUsd = OPEN_ER_AFN_PER_USD,
            usdtSpark = emptyList(),
            nowMillis = CAPTURE_MILLIS
        )
        assertNotNull(afn)
        afn!!
        assertEquals("45,120 Rial = 4,512 Toman per afghani", 4_512.0, afn.priceToman, 1e-6)
        assertEquals("TGJU", afn.sourceLabel)
        // 294,050 / 66.54 = 4,419 Toman: TGJU is 2.1% above it, inside the 3% fiat band.
        val cross = usdToman / OPEN_ER_AFN_PER_USD
        assertTrue("cross rate sanity: $cross", cross in 4_400.0..4_440.0)
        assertTrue(kotlin.math.abs(afn.priceToman / cross - 1.0) < 0.03)
        assertFalse("TGJU agrees with the cross rate", afn.disputed)
        // No extra scale may be applied: a /1000 or /100 would land far outside the cross rate.
        assertTrue(afn.priceToman > cross * 0.5 && afn.priceToman < cross * 2.0)
    }

    @Test
    fun `price_afn daily table uses the standard Rial to Toman scale`() {
        assertEquals(0.1, TgjuMarketService.tableScaleForSlug("price_afn"), 0.0)
        assertEquals(0.1, MarketRemoteDataSource.tgjuTableScaleForSlug("price_afn"), 0.0)

        val points = MarketRemoteDataSource.parseTgjuTablePayload(
            fixture("tgju/summary_table_price_afn_20261204.json"),
            slug = "price_afn"
        )
        assertEquals(5, points.size)
        val closes = points.map { it.priceToman }.toSet()
        listOf(4_512.0, 4_519.0, 4_536.0, 4_639.0, 4_707.0).forEach { expected ->
            assertTrue("close $expected Toman in $closes", closes.any { kotlin.math.abs(it - expected) < 0.01 })
        }
        // Newest row (2026-12-03) is the latest point.
        assertEquals(4_512.0, points.maxBy { it.timestampSec }.priceToman, 0.01)
    }

    // ------------------------------------------------------------------ 15-minute background work

    private fun ensureWorkManager(context: Context): WorkManager {
        if (runCatching { WorkManager.getInstance(context) }.isFailure) {
            AppInitializer.getInstance(context)
                .initializeComponent(WorkManagerInitializer::class.java)
        }
        return WorkManager.getInstance(context)
    }

    @Test
    fun `background widget refresh and price alerts run every 15 minutes`() {
        assertEquals(15L, WidgetSyncCoordinator.PERIODIC_SYNC_INTERVAL_MINUTES)
        assertEquals(15L, PriceAlertScheduler.CHECK_INTERVAL_MINUTES)
    }

    @Test
    fun `scheduling the widget sync moves an existing 30-minute job to 15 minutes in place`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = ensureWorkManager(context)
        wm.cancelUniqueWork(WidgetSyncCoordinator.PERIODIC_WORK_NAME).result.get()

        // What a 1.1.0 install left behind.
        val legacy = PeriodicWorkRequestBuilder<WidgetPeriodicSyncWorker>(30L, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(
            WidgetSyncCoordinator.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            legacy
        ).result.get()

        WidgetSyncCoordinator.schedulePeriodicWidgetSync(context)

        val enqueued = wm.getWorkInfosForUniqueWork(WidgetSyncCoordinator.PERIODIC_WORK_NAME).get()
            .filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(1, enqueued.size)
        val info = enqueued.single()
        assertEquals("UPDATE keeps the same work, it does not enqueue a second one", legacy.id, info.id)
        assertEquals(FIFTEEN_MINUTES_MILLIS, info.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
    }
}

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
import ir.thepoo7an.chand.ui.strings.WidgetStrings
import ir.thepoo7an.chand.widget.WidgetPeriodicSyncWorker
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * Afghan afghani (AFN) catalog entry and the 15-minute background refresh (v1.2.0).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class AfghaniAndBackgroundIntervalTest {

    private companion object {
        const val FIFTEEN_MINUTES_MILLIS = 15L * 60L * 1000L
    }

    // ------------------------------------------------------------------ AFN catalog

    @Test
    fun `AFN is a supported fiat in the catalog`() {
        val spec = MarketPriceMapper.SUPPORTED_FIATS.firstOrNull { it.id == "AFN" }
        assertNotNull("AFN must be in the currency catalog", spec)
        spec!!
        assertEquals("AFN", spec.symbol)
        assertEquals("افغانی افغانستان", spec.nameFa)
        assertEquals("Afghan Afghani", spec.nameEn)
        assertEquals("🇦🇫", spec.badge)
        assertEquals("AFN", spec.fxCode)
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

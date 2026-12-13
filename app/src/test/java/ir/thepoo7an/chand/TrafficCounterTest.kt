package ir.thepoo7an.chand

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.data.SpreadSampleStore
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import java.io.File
import java.time.Duration
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.atomic.AtomicInteger

/**
 * The S1 app-level counters, tested where each one is actually decided.
 *
 * A counter is the part of the measurement that moves no bytes: a series served from the disk cache, a
 * sparkline served from memory, a widget sync that never touched the radio. They are the reason a later
 * stage can explain a quiet day without inventing a request that never happened, so each one is pinned to
 * the branch that produces it - and to the origin that branch belongs to - rather than merely "incremented".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class TrafficCounterTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val events = Collections.synchronizedList(mutableListOf<TrafficEvent>())

    private class FakeMarketDataSource : MarketDataSource {
        var historyCalls = 0
        var nextHistoryResult: AssetHistoryResult = AssetHistoryResult(
            points = emptyList(),
            sourceLabel = "",
            isRealData = false
        )
        val liveCalls = AtomicInteger(0)

        override suspend fun fetchLiveMarket(
            lastKnownUsdToman: Double?,
            cachedAssetsById: Map<String, MarketAsset>
        ): RemoteFetchResult {
            liveCalls.incrementAndGet()
            return RemoteFetchResult(
                assets = listOf(asset(priceToman = 71_500.0)),
                fetchedAtMillis = System.currentTimeMillis(),
                sourceSummary = "Fake • Wallex",
                freshness = DataFreshness.LIVE,
                rateBasis = TomanRateBasis.USDT_FREE_MARKET_MEDIAN
            )
        }

        override suspend fun fetchAssetHistory(asset: MarketAsset, range: TimeRange): AssetHistoryResult {
            historyCalls++
            return nextHistoryResult
        }

        companion object {
            fun asset(priceToman: Double = 71_500.0): MarketAsset = MarketAsset(
                id = "USD",
                symbol = "USD",
                nameFa = "دلار آمریکا",
                nameEn = "US Dollar",
                category = AssetCategory.FIAT,
                badgeText = "🇺🇸",
                accentHex = 0xFF10B981,
                priceToman = priceToman,
                priceUsd = 1.0,
                sourceLabel = "Wallex",
                freshness = DataFreshness.LIVE
            )
        }
    }

    @Before
    fun installRecorder() {
        events.clear()
        NetworkTrafficRecorder.install(TrafficEventSink { events.add(it) })
    }

    @After
    fun removeRecorder() {
        NetworkTrafficRecorder.uninstall()
        events.clear()
    }

    // ------------------------------------------------------------------ chart history

    @Test
    fun `a chart inside its TTL counts one hit and downloads nothing`() = runBlocking {
        val fakeRemote = FakeMarketDataSource()
        val repository = buildRepository(fakeRemote)
        fakeRemote.nextHistoryResult = AssetHistoryResult(
            points = listOf(
                AssetHistoryPoint(1_700_000_000L, 70_000.0),
                AssetHistoryPoint(1_700_003_600L, 71_000.0),
                AssetHistoryPoint(1_700_007_200L, 71_500.0)
            ),
            sourceLabel = "Wallex",
            isRealData = true
        )

        TrafficContext.withOrigin(TrafficOrigin.CHART_HISTORY) {
            repository.fetchHistory(FakeMarketDataSource.asset(), TimeRange.D7, forceRefresh = false)
        }
        TrafficContext.withOrigin(TrafficOrigin.CHART_HISTORY) {
            repository.fetchHistory(FakeMarketDataSource.asset(), TimeRange.D7, forceRefresh = false)
        }

        assertEquals("the second series came from the disk cache", 1, fakeRemote.historyCalls)
        assertEquals(
            listOf(TrafficCounter.HISTORY_CACHE_MISS, TrafficCounter.HISTORY_CACHE_HIT),
            counters().filter {
                it == TrafficCounter.HISTORY_CACHE_MISS || it == TrafficCounter.HISTORY_CACHE_HIT
            }
        )
        // Only the load that really fetched started a shared request; the cached one joined nothing.
        assertEquals(1, counters().count { it == TrafficCounter.DEDUPE_LEADER })
        assertFalse(counters().contains(TrafficCounter.DEDUPE_WAITER))
        assertTrue(
            "the counter says who paid for the chart",
            counters().isNotEmpty() && counterEvents().all { it.origin == TrafficOrigin.CHART_HISTORY }
        )

        // Only the load that had to fetch is an operation: a series the disk cache answered never starts
        // one, exactly like a widget sync that a fresh snapshot skipped. Operations are work that can cost
        // traffic; hits and skips are counters. The fake source makes no HTTP call, so this record shows
        // zero calls - which is what "operations and calls are separate numbers" means in practice.
        val loads = operations()
        assertEquals(1, loads.size)
        val load = loads.single()
        assertEquals(TrafficOperationKind.HISTORY_LOAD, load.kind)
        assertEquals(TrafficOperationOutcome.COMPLETED, load.outcome)
        assertEquals(TrafficOrigin.CHART_HISTORY, load.origin)
        assertEquals(0, load.callCount)
    }

    // ------------------------------------------------------------------ market cycles, per origin

    @Test
    fun `a market cycle is counted once and keeps the origin that asked for it`() = runBlocking {
        val fakeRemote = FakeMarketDataSource()
        val repository = buildRepository(fakeRemote)

        TrafficContext.withOrigin(TrafficOrigin.ALERT_CHECK) {
            repository.refreshMarket()
        }

        assertEquals(1, counters().count { it == TrafficCounter.SNAPSHOT_REFRESH_EXECUTED })
        assertTrue(
            "the cycle belongs to the alert worker, not to the screen",
            counterEvents().filter { it.counter == TrafficCounter.SNAPSHOT_REFRESH_EXECUTED }
                .all { it.origin == TrafficOrigin.ALERT_CHECK }
        )

        val cycle = operations().single()
        assertEquals(TrafficOperationKind.MARKET_REFRESH, cycle.kind)
        assertEquals(TrafficOrigin.ALERT_CHECK, cycle.origin)
        assertEquals(TrafficOperationOutcome.COMPLETED, cycle.outcome)
    }

    // ------------------------------------------------------------------ the extras memo

    @Test
    fun `the extras memo counts the miss that fetched and the hit that did not`() = runBlocking {
        val memo = LiveExtrasMemo()
        var fetches = 0

        TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) {
            repeat(2) {
                memo.getOrFetch(
                    key = "H24|USD",
                    ttlMillis = 60_000L,
                    isEmpty = { series: List<Double> -> series.isEmpty() }
                ) {
                    fetches++
                    listOf(1.0, 2.0)
                }
            }
        }

        assertEquals("the second read was served from memory", 1, fetches)
        assertEquals(listOf(TrafficCounter.LIVE_EXTRAS_MEMO_MISS, TrafficCounter.LIVE_EXTRAS_MEMO_HIT), counters())
        assertTrue(counterEvents().all { it.origin == TrafficOrigin.FOREGROUND_REFRESH })
    }

    // ------------------------------------------------------------------ widget sync

    @Test
    fun `a widget sync that finds the device offline counts a skip and never fetches`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        shadowOf(connectivity).setDefaultNetworkActive(false)

        val result = WidgetSyncCoordinator.syncWidgetsNow(context, force = false)

        assertFalse(result)
        assertEquals(listOf(TrafficCounter.WIDGET_SYNC_SKIPPED), counters())
        assertEquals(TrafficOrigin.WIDGET_SYNC, counterEvents().single().origin)
        assertFalse(
            "an offline sync must not claim it reached the network",
            counters().contains(TrafficCounter.WIDGET_SYNC_EXECUTED)
        )
    }

    @Test
    fun `a widget sync inside the soft TTL counts a freshness skip instead of a fetch`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        goOnline(context)
        // Past the 60 s sync gap, so the only guard left is the freshness brake itself.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))

        PreferencesRepository(context).saveCachedSnapshot(
            CachedMarketSnapshot(
                assets = listOf(FakeMarketDataSource.asset()),
                updatedAtMillis = System.currentTimeMillis(),
                sourceSummary = "Fake • Wallex",
                freshness = DataFreshness.LIVE
            )
        )

        val result = WidgetSyncCoordinator.syncWidgetsNow(context, force = false)

        assertTrue("a repaint from a fresh snapshot is a success; counters were ${counters()}", result)
        // The sync took the single-flight slot before it decided to skip, so the leader is counted too.
        assertEquals(
            listOf(
                TrafficCounter.DEDUPE_LEADER,
                TrafficCounter.WIDGET_SYNC_SKIPPED,
                TrafficCounter.SNAPSHOT_FRESH_SKIPPED
            ),
            counters()
        )
        assertFalse(counters().contains(TrafficCounter.WIDGET_SYNC_EXECUTED))
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Robolectric's default connectivity is a connected network **without** the internet capability, which
     * the app (correctly) treats as offline. A test that needs the online branch has to grant it explicitly.
     */
    private fun goOnline(context: Context) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadow = shadowOf(connectivity)
        shadow.setDefaultNetworkActive(true)
        val activeNetwork = requireNotNull(connectivity.activeNetwork) { "Robolectric has no active network" }
        val capabilities = ShadowNetworkCapabilities.newInstance()
        // `NetworkCapabilities.addCapability` is a hidden platform API, so the test goes through the shadow.
        Shadow.extract<ShadowNetworkCapabilities>(capabilities)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadow.setNetworkCapabilities(activeNetwork, capabilities)
        assertTrue("the test could not make the device online", WidgetSyncCoordinator.isOnline(context))
    }

    private fun counterEvents(): List<TrafficEvent.Counter> =
        synchronized(events) { events.filterIsInstance<TrafficEvent.Counter>().toList() }

    private fun counters(): List<TrafficCounter> = counterEvents().map { it.counter }

    private fun operations() =
        synchronized(events) { events.filterIsInstance<TrafficEvent.Operation>() }.map { it.record }

    private fun buildRepository(fakeRemote: FakeMarketDataSource): MarketRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStoreFile = tmpDir.newFile("counter_prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create { dataStoreFile }
        return MarketRepository(
            context,
            PreferencesRepository(context, dataStore),
            remote = fakeRemote,
            spreadStore = SpreadSampleStore { File(tmpDir.root, "spread_${System.nanoTime()}.json") }
        )
    }
}

package ir.thepoo7an.chand.ui.viewmodel

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.HermeticTestApplication
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.MarketUiState
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.TomanRateBasis
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The refresh orchestration moved out of MarketViewModel, driven directly. The controller runs on a real
 * background scope and each step waits for the state it expects (with a timeout), so nothing here depends
 * on how long the repository's own IO takes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class MarketRefreshControllerTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val freshAssets = CopyOnWriteArrayList<List<MarketAsset>>()
    private val firstFreshAssets = CompletableDeferred<List<MarketAsset>>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        LiveConfigRegistry.resetToDefault()
    }

    @After
    fun tearDown() {
        scope.cancel()
        LiveConfigRegistry.resetToDefault()
        Dispatchers.resetMain()
    }

    private class FakeRemote : MarketDataSource {
        val liveCalls = AtomicInteger(0)
        val entered = CompletableDeferred<Unit>()
        var gate: CompletableDeferred<Unit>? = null
        var nextThrowable: Throwable? = null
        var nextResult: RemoteFetchResult = RemoteFetchResult(
            assets = emptyList(),
            fetchedAtMillis = 0L,
            sourceSummary = "",
            freshness = DataFreshness.UNAVAILABLE,
            rateBasis = TomanRateBasis.OFFLINE_REFERENCE
        )

        override suspend fun fetchLiveMarket(
            lastKnownUsdToman: Double?,
            cachedAssetsById: Map<String, MarketAsset>
        ): RemoteFetchResult {
            liveCalls.incrementAndGet()
            entered.complete(Unit)
            gate?.await()
            nextThrowable?.let { throw it }
            return nextResult
        }

        override suspend fun fetchAssetHistory(asset: MarketAsset, range: TimeRange): AssetHistoryResult =
            AssetHistoryResult(emptyList(), "", false)
    }

    private fun controller(remote: MarketDataSource): MarketRefreshController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = tmpDir.newFile("refresh_prefs_${System.nanoTime()}.preferences_pb")
        val prefsRepo = PreferencesRepository(context, PreferenceDataStoreFactory.create { dsFile })
        val repository = MarketRepository(context, prefsRepo, remote = remote)
        return MarketRefreshController(
            scope = scope,
            repository = repository,
            storedPreferences = prefsRepo.preferencesFlow,
            preferences = MutableStateFlow(AppPreferences()),
            liveConfig = MutableStateFlow(LiveConfigRegistry.currentConfig()),
            clockMillis = { 1_750_000_100_000L },
            onLiveConfigSynced = { _, _, _ -> },
            onFreshAssets = {
                freshAssets.add(it)
                firstFreshAssets.complete(it)
            }
        )
    }

    private fun MarketRefreshController.awaitState(predicate: (MarketUiState) -> Boolean): MarketUiState =
        runBlocking { withTimeout(10_000L) { uiState.first(predicate) } }

    @Test
    fun `a refresh that brings prices publishes them and tells the screen which assets are fresh`() {
        val remote = FakeRemote().apply { nextResult = liveResult(price = 88_000.0) }
        val refresh = controller(remote)
        assertEquals(MarketUiState.Loading, refresh.uiState.value)

        refresh.refreshNow(silent = false)
        val ready = refresh.awaitState { it is MarketUiState.Ready && !it.isRefreshing } as MarketUiState.Ready

        val usd = ready.assets.first { it.id == "USD" }
        assertEquals(88_000.0, usd.priceToman, 0.01)
        assertEquals("a revalidated payload is not served from the snapshot", 0L, usd.servedFromCacheAtMillis)
        assertEquals(DataFreshness.LIVE, ready.freshness)
        assertNull(ready.errorBanner)
        // The callback runs right after the state is published, on the controller's scope.
        val fresh = runBlocking { withTimeout(10_000L) { firstFreshAssets.await() } }
        assertTrue("the screen hears about the refreshed dollar", fresh.any { it.id == "USD" })
        assertEquals(1, freshAssets.size)
    }

    @Test
    fun `a failed first refresh is an error and touches no open sheet`() {
        val remote = FakeRemote().apply { nextThrowable = IllegalStateException("socket reset") }
        val refresh = controller(remote)

        refresh.refreshNow(silent = false)
        val state = refresh.awaitState { it is MarketUiState.Error }

        assertEquals(MarketUiState.Error("network_unavailable"), state)
        assertTrue(freshAssets.isEmpty())
    }

    @Test
    fun `refresh requests while one is in flight join it instead of fetching again`() {
        val remote = FakeRemote().apply {
            gate = CompletableDeferred()
            nextResult = liveResult(price = 90_000.0)
        }
        val refresh = controller(remote)

        refresh.refreshNow(silent = false)
        runBlocking { withTimeout(10_000L) { remote.entered.await() } }
        refresh.refreshNow(silent = false)
        refresh.refreshNow(silent = true)
        remote.gate?.complete(Unit)

        val ready = refresh.awaitState { it is MarketUiState.Ready && !it.isRefreshing } as MarketUiState.Ready
        assertEquals(1, remote.liveCalls.get())
        assertFalse(ready.isRefreshing)
        assertEquals(90_000.0, ready.assets.first { it.id == "USD" }.priceToman, 0.01)
    }

    private fun liveResult(price: Double) = RemoteFetchResult(
        assets = listOf(
            MarketAsset(
                id = "USD",
                symbol = "USD",
                nameFa = "دلار آمریکا",
                nameEn = "US Dollar",
                category = AssetCategory.FIAT,
                badgeText = "$",
                accentHex = 0xFF10B981,
                priceToman = price,
                freshness = DataFreshness.LIVE,
                sourceLabel = "Wallex",
                updatedAtMillis = 1_750_000_000_000L
            )
        ),
        fetchedAtMillis = 1_750_000_100_000L,
        sourceSummary = "Free Market • Wallex",
        freshness = DataFreshness.LIVE,
        rateBasis = TomanRateBasis.USDT_FREE_MARKET_MEDIAN
    )
}

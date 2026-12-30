package ir.thepoo7an.chand

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.startup.AppInitializer
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkManagerInitializer
import ir.thepoo7an.chand.alerts.PriceAlertScheduler
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.data.PriceSampleStore
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.AndroidNetworkCostSource
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.network.DataSaverModeHolder
import ir.thepoo7an.chand.network.DataSaverPolicy
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.NetworkCost
import ir.thepoo7an.chand.network.NetworkCostSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.ui.strings.DataSaverStrings
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import ir.thepoo7an.chand.widget.WidgetSyncCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Data saver mode (proposal 16): the policy decision for every setting x network, the background schedule,
 * the stored setting, and the long-range charts that wait for a tap.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class DataSaverTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    private val unmetered = NetworkCost(isMetered = false, backgroundRestricted = false)
    private val metered = NetworkCost(isMetered = true, backgroundRestricted = false)
    private val restricted = NetworkCost(isMetered = false, backgroundRestricted = true)
    private val meteredRestricted = NetworkCost(isMetered = true, backgroundRestricted = true)

    private val minute = 60_000L
    private val now = 1_796_410_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        LiveConfigRegistry.resetToDefault()
        DataSaverModeHolder.lastKnown = DataSaverMode.DEFAULT
    }

    @After
    fun tearDown() {
        // The holder and the WorkManager schedule are process-wide; leave both as the other tests expect them.
        DataSaverModeHolder.lastKnown = DataSaverMode.DEFAULT
        val context = ApplicationProvider.getApplicationContext<Context>()
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WidgetSyncCoordinator.PERIODIC_WORK_NAME).result.get() }
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(PriceAlertScheduler.WORK_NAME).result.get() }
        LiveConfigRegistry.resetToDefault()
        Dispatchers.resetMain()
    }

    // ------------------------------------------------------------------ policy: setting x network

    @Test
    fun `off never saves, always always saves, automatic saves on metered or restricted networks`() {
        val expected = mapOf(
            DataSaverMode.OFF to listOf(false, false, false, false),
            DataSaverMode.AUTOMATIC to listOf(false, true, true, true),
            DataSaverMode.ALWAYS to listOf(true, true, true, true)
        )
        val costs = listOf(unmetered, metered, restricted, meteredRestricted)
        expected.forEach { (mode, results) ->
            costs.zip(results).forEach { (cost, active) ->
                assertEquals("$mode on $cost", active, DataSaverPolicy.isActive(mode, cost))
            }
        }
    }

    @Test
    fun `automatic is the default and unknown stored values fall back to it`() {
        assertEquals(DataSaverMode.AUTOMATIC, DataSaverMode.DEFAULT)
        assertEquals(DataSaverMode.AUTOMATIC, DataSaverMode.fromStored(null))
        assertEquals(DataSaverMode.AUTOMATIC, DataSaverMode.fromStored("SOMETHING_ELSE"))
        assertEquals(DataSaverMode.OFF, DataSaverMode.fromStored("OFF"))
        assertEquals(DataSaverMode.ALWAYS, DataSaverMode.fromStored("ALWAYS"))
    }

    // ------------------------------------------------------------------ policy: background interval

    @Test
    fun `scheduled interval is an hour only when the saver is always on`() {
        assertEquals(15L, DataSaverPolicy.backgroundIntervalMinutes(DataSaverMode.OFF))
        assertEquals(15L, DataSaverPolicy.backgroundIntervalMinutes(DataSaverMode.AUTOMATIC))
        assertEquals(60L, DataSaverPolicy.backgroundIntervalMinutes(DataSaverMode.ALWAYS))
        assertEquals(15L, WidgetSyncCoordinator.PERIODIC_SYNC_INTERVAL_MINUTES)
        assertEquals(15L, PriceAlertScheduler.CHECK_INTERVAL_MINUTES)
    }

    @Test
    fun `an active saver lets a background run through only once the prices are about an hour old`() {
        for (cost in listOf(metered, restricted, meteredRestricted)) {
            assertTrue(skip(DataSaverMode.AUTOMATIC, cost, ageMinutes = 10))
            assertTrue(skip(DataSaverMode.AUTOMATIC, cost, ageMinutes = 54))
            assertFalse("a run just before the hour is not pushed to 75 minutes", skip(DataSaverMode.AUTOMATIC, cost, ageMinutes = 56))
            assertFalse(skip(DataSaverMode.AUTOMATIC, cost, ageMinutes = 61))
        }
        assertTrue(skip(DataSaverMode.ALWAYS, unmetered, ageMinutes = 30))
        assertFalse(skip(DataSaverMode.ALWAYS, unmetered, ageMinutes = 60))
    }

    @Test
    fun `an inactive saver never skips a background run`() {
        for (cost in listOf(unmetered, metered, restricted, meteredRestricted)) {
            assertFalse(skip(DataSaverMode.OFF, cost, ageMinutes = 1))
        }
        assertFalse(skip(DataSaverMode.AUTOMATIC, unmetered, ageMinutes = 1))
    }

    @Test
    fun `nothing refreshed yet or a clock that went backwards lets the run through`() {
        assertFalse(DataSaverPolicy.shouldSkipBackgroundRefresh(DataSaverMode.ALWAYS, metered, null, now))
        assertFalse(DataSaverPolicy.shouldSkipBackgroundRefresh(DataSaverMode.ALWAYS, metered, 0L, now))
        assertFalse(DataSaverPolicy.shouldSkipBackgroundRefresh(DataSaverMode.ALWAYS, metered, now + 10 * minute, now))
    }

    private fun skip(mode: DataSaverMode, cost: NetworkCost, ageMinutes: Long): Boolean =
        DataSaverPolicy.shouldSkipBackgroundRefresh(mode, cost, now - ageMinutes * minute, now)

    // ------------------------------------------------------------------ policy: charts

    @Test
    fun `only 1M and 1Y charts wait for a tap, and only while the saver is active`() {
        for (range in TimeRange.entries) {
            val long = range == TimeRange.M1 || range == TimeRange.Y1
            assertTrue(DataSaverPolicy.shouldAutoFetchHistory(range, DataSaverMode.OFF, meteredRestricted))
            assertTrue(DataSaverPolicy.shouldAutoFetchHistory(range, DataSaverMode.AUTOMATIC, unmetered))
            assertEquals(!long, DataSaverPolicy.shouldAutoFetchHistory(range, DataSaverMode.AUTOMATIC, metered))
            assertEquals(!long, DataSaverPolicy.shouldAutoFetchHistory(range, DataSaverMode.AUTOMATIC, restricted))
            assertEquals(!long, DataSaverPolicy.shouldAutoFetchHistory(range, DataSaverMode.ALWAYS, unmetered))
        }
    }

    // ------------------------------------------------------------------ platform reading

    @Test
    fun `network cost follows NOT_METERED and Android's background restriction`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork!!

        val wifi = ShadowNetworkCapabilities.newInstance()
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(network, wifi)
        shadowOf(cm).setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        assertEquals(NetworkCost(isMetered = false, backgroundRestricted = false), AndroidNetworkCostSource.read(context))

        val cellular = ShadowNetworkCapabilities.newInstance()
        shadowOf(cellular).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(network, cellular)
        assertEquals(NetworkCost(isMetered = true, backgroundRestricted = false), AndroidNetworkCostSource.read(context))

        shadowOf(cm).setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
        assertTrue(AndroidNetworkCostSource.read(context).backgroundRestricted)

        // Exempted from Android's Data Saver: not restricted.
        shadowOf(cm).setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED)
        assertFalse(AndroidNetworkCostSource.read(context).backgroundRestricted)
    }

    // ------------------------------------------------------------------ scheduling

    private fun ensureWorkManager(context: Context): WorkManager {
        if (runCatching { WorkManager.getInstance(context) }.isFailure) {
            AppInitializer.getInstance(context).initializeComponent(WorkManagerInitializer::class.java)
        }
        return WorkManager.getInstance(context)
    }

    private fun enqueuedPeriodMillis(wm: WorkManager, name: String): Pair<java.util.UUID, Long?> {
        val info = wm.getWorkInfosForUniqueWork(name).get().single { it.state == WorkInfo.State.ENQUEUED }
        return info.id to info.periodicityInfo?.repeatIntervalMillis
    }

    @Test
    fun `always reschedules the widget refresh hourly in place, and back to 15 minutes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = ensureWorkManager(context)
        wm.cancelUniqueWork(WidgetSyncCoordinator.PERIODIC_WORK_NAME).result.get()

        WidgetSyncCoordinator.schedulePeriodicWidgetSync(context, DataSaverMode.AUTOMATIC)
        val (firstId, firstPeriod) = enqueuedPeriodMillis(wm, WidgetSyncCoordinator.PERIODIC_WORK_NAME)
        assertEquals(15L * minute, firstPeriod)

        WidgetSyncCoordinator.schedulePeriodicWidgetSync(context, DataSaverMode.ALWAYS)
        val (hourlyId, hourlyPeriod) = enqueuedPeriodMillis(wm, WidgetSyncCoordinator.PERIODIC_WORK_NAME)
        assertEquals(60L * minute, hourlyPeriod)
        assertEquals("UPDATE keeps the same work", firstId, hourlyId)

        WidgetSyncCoordinator.schedulePeriodicWidgetSync(context, DataSaverMode.OFF)
        assertEquals(15L * minute, enqueuedPeriodMillis(wm, WidgetSyncCoordinator.PERIODIC_WORK_NAME).second)
    }

    @Test
    fun `price alerts follow the same schedule rule`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = ensureWorkManager(context)
        wm.cancelUniqueWork(PriceAlertScheduler.WORK_NAME).result.get()

        PriceAlertScheduler.schedule(context, DataSaverMode.ALWAYS)
        assertEquals(60L * minute, enqueuedPeriodMillis(wm, PriceAlertScheduler.WORK_NAME).second)
        PriceAlertScheduler.schedule(context, DataSaverMode.AUTOMATIC)
        assertEquals(15L * minute, enqueuedPeriodMillis(wm, PriceAlertScheduler.WORK_NAME).second)
    }

    @Test
    fun `schedulers without an explicit setting use the last one read from the store`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = ensureWorkManager(context)
        wm.cancelUniqueWork(WidgetSyncCoordinator.PERIODIC_WORK_NAME).result.get()

        DataSaverModeHolder.lastKnown = DataSaverMode.ALWAYS
        WidgetSyncCoordinator.schedulePeriodicWidgetSync(context)
        assertEquals(60L * minute, enqueuedPeriodMillis(wm, WidgetSyncCoordinator.PERIODIC_WORK_NAME).second)
    }

    // ------------------------------------------------------------------ stored setting

    private fun prefsRepo(): PreferencesRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = tmpDir.newFile("saver_prefs_${System.nanoTime()}.preferences_pb")
        return PreferencesRepository(context, PreferenceDataStoreFactory.create { file })
    }

    @Test
    fun `the setting defaults to automatic and round-trips through the preferences store`() = runBlocking {
        val repo = prefsRepo()
        assertEquals(DataSaverMode.AUTOMATIC, repo.getPreferences().dataSaverMode)
        for (mode in DataSaverMode.entries) {
            repo.setDataSaverMode(mode)
            assertEquals(mode, repo.getPreferences().dataSaverMode)
            // The holder is filled by an explicit hydrate (app/widget start-up), not as a side effect of
            // every preferences emission.
            repo.hydrateDataSaverMode()
            assertEquals("hydrating publishes the stored mode to the holder", mode, DataSaverModeHolder.lastKnown)
        }
    }

    @Test
    fun `strings exist in both languages for every option`() {
        for (strings in listOf(DataSaverStrings.EN, DataSaverStrings.FA)) {
            DataSaverMode.entries.forEach { assertTrue(strings.optionLabel(it).isNotBlank()) }
            assertTrue(strings.indicator.isNotBlank())
            assertTrue(strings.loadChart.isNotBlank())
            assertTrue(strings.hint.isNotBlank())
        }
        assertNotEquals(DataSaverStrings.EN.sectionTitle, DataSaverStrings.FA.sectionTitle)
        assertNotEquals(DataSaverStrings.EN.loadChart, DataSaverStrings.FA.loadChart)
    }

    // ------------------------------------------------------------------ charts in the view model

    private class CountingRemote : MarketDataSource {
        val historyCalls = AtomicInteger(0)
        val result = AssetHistoryResult(
            points = listOf(
                AssetHistoryPoint(1_796_000_000L, 84_000.0),
                AssetHistoryPoint(1_796_086_400L, 84_500.0),
                AssetHistoryPoint(1_796_172_800L, 85_000.0)
            ),
            sourceLabel = "Wallex",
            isRealData = true
        )

        override suspend fun fetchLiveMarket(
            lastKnownUsdToman: Double?,
            cachedAssetsById: Map<String, MarketAsset>
        ): RemoteFetchResult = RemoteFetchResult(
            assets = emptyList(),
            fetchedAtMillis = 0L,
            sourceSummary = "",
            freshness = DataFreshness.UNAVAILABLE,
            rateBasis = TomanRateBasis.OFFLINE_REFERENCE
        )

        override suspend fun fetchAssetHistory(asset: MarketAsset, range: TimeRange): AssetHistoryResult {
            historyCalls.incrementAndGet()
            return result
        }
    }

    private class FixedCost(var cost: NetworkCost) : NetworkCostSource {
        private val flow = MutableStateFlow(cost)
        override fun current(): NetworkCost = cost
        override val updates: Flow<NetworkCost> = flow
    }

    private fun asset(id: String) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = AssetCategory.FIAT,
        badgeText = "€",
        accentHex = 0xFF3B82F6,
        priceToman = 85_000.0,
        freshness = DataFreshness.LIVE,
        sourceLabel = "Wallex",
        sourceTimestampMillis = 0L,
        updatedAtMillis = 1_796_400_000_000L
    )

    /**
     * Runs the test dispatcher until [predicate] holds. The repository and DataStore finish on their own
     * background threads, so this is bounded polling (see [TestWaits.awaitUntil]); it fails the test when the
     * state never arrives instead of returning silently at a deadline.
     */
    private fun awaitCondition(
        timeoutMs: Long = TestWaits.DEFAULT_TIMEOUT_MILLIS,
        predicate: () -> Boolean
    ) {
        TestWaits.awaitUntil(
            description = "the ViewModel state this step expects",
            timeoutMillis = timeoutMs,
            pump = { testDispatcher.scheduler.runCurrent() },
            condition = predicate
        )
    }

    private fun viewModel(mode: DataSaverMode, cost: NetworkCost): Pair<MarketViewModel, CountingRemote> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val remote = CountingRemote()
        val prefs = prefsRepo()
        runBlocking { prefs.setDataSaverMode(mode) }
        val repo = MarketRepository(
            app,
            prefs,
            remote = remote,
            clockMillis = { now },
            priceSampleStore = PriceSampleStore { File(tmpDir.root, "samples_${System.nanoTime()}.json") }
        )
        val vm = MarketViewModel(
            app, prefs, repo, autoStart = false, clockMillis = { now }, networkCostSource = FixedCost(cost)
        )
        awaitCondition { vm.preferences.value.dataSaverMode == mode }
        assertEquals(mode, vm.preferences.value.dataSaverMode)
        return vm to remote
    }

    @Test
    fun `on mobile data a 1M chart is not downloaded until the user taps load`() = runTest(testDispatcher) {
        val (vm, remote) = viewModel(DataSaverMode.AUTOMATIC, metered)
        val eur = asset("EURDS_${System.nanoTime()}")

        vm.openAssetDetail(eur)
        awaitCondition { !vm.isHistoryLoading.value && remote.historyCalls.get() == 1 }
        assertEquals("24H still loads by itself", 1, remote.historyCalls.get())

        vm.selectTimeRange(TimeRange.M1)
        awaitCondition { vm.isHistoryDeferred.value }
        assertTrue("1M waits for a tap", vm.isHistoryDeferred.value)
        assertEquals("no download for 1M yet", 1, remote.historyCalls.get())

        vm.onAppResumed()
        awaitCondition { !vm.isHistoryLoading.value }
        assertEquals("coming back to the app does not download it either", 1, remote.historyCalls.get())

        vm.loadDeferredHistory()
        awaitCondition { remote.historyCalls.get() == 2 && vm.historyPoints.value.size >= 2 }
        assertEquals(2, remote.historyCalls.get())
        assertFalse(vm.isHistoryDeferred.value)
        assertTrue(vm.historyPoints.value.size >= 2)
        vm.closeAssetDetail()
    }

    @Test
    fun `on Wi-Fi with the automatic setting a 1M chart loads as before`() = runTest(testDispatcher) {
        val (vm, remote) = viewModel(DataSaverMode.AUTOMATIC, unmetered)
        val eur = asset("EURWF_${System.nanoTime()}")

        vm.openAssetDetail(eur)
        awaitCondition { !vm.isHistoryLoading.value && remote.historyCalls.get() == 1 }
        vm.selectTimeRange(TimeRange.M1)
        awaitCondition { remote.historyCalls.get() == 2 && vm.historyPoints.value.size >= 2 }
        assertEquals(2, remote.historyCalls.get())
        assertFalse(vm.isHistoryDeferred.value)
        vm.closeAssetDetail()
    }

    @Test
    fun `a retry always downloads, even with the saver always on`() = runTest(testDispatcher) {
        val (vm, remote) = viewModel(DataSaverMode.ALWAYS, unmetered)
        val eur = asset("EURRT_${System.nanoTime()}")

        vm.openAssetDetail(eur)
        awaitCondition { !vm.isHistoryLoading.value && remote.historyCalls.get() == 1 }
        vm.selectTimeRange(TimeRange.Y1)
        awaitCondition { vm.isHistoryDeferred.value }
        assertEquals(1, remote.historyCalls.get())

        vm.retryHistory()
        awaitCondition { remote.historyCalls.get() == 2 }
        assertEquals(2, remote.historyCalls.get())
        vm.closeAssetDetail()
    }
}

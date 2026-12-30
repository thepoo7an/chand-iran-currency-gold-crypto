package ir.thepoo7an.chand

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import ir.thepoo7an.chand.data.MarketRepository
import ir.thepoo7an.chand.data.PreferencesRepository
import ir.thepoo7an.chand.data.PriceSample
import ir.thepoo7an.chand.data.PriceSamplePolicy
import ir.thepoo7an.chand.data.PriceSampleStore
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.AssetHistoryResult
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.MarketDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.TomanRateBasis
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The "charts disappear after the app was in the background" regression: a good series must survive an
 * empty, failed or cancelled reload, in the repository and in the ViewModel, and the on-device price samples
 * fill rows and 24H charts the source cannot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class ChartReliabilityTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        LiveConfigRegistry.resetToDefault()
    }

    @After
    fun tearDown() {
        LiveConfigRegistry.resetToDefault()
        Dispatchers.resetMain()
    }

    private sealed interface Reply {
        data class Result(val result: AssetHistoryResult) : Reply
        data class Fail(val error: Throwable) : Reply
    }

    private class ScriptedRemote : MarketDataSource {
        val historyCalls = AtomicInteger(0)
        @Volatile var reply: Reply = Reply.Result(AssetHistoryResult(emptyList(), "", false))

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
            return when (val r = reply) {
                is Reply.Result -> r.result
                is Reply.Fail -> throw r.error
            }
        }
    }

    private fun asset(id: String, priceToman: Double = 85_000.0, sourceTsMillis: Long = 0L) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = AssetCategory.FIAT,
        badgeText = "€",
        accentHex = 0xFF3B82F6,
        priceToman = priceToman,
        freshness = DataFreshness.LIVE,
        sourceLabel = "Wallex",
        sourceTimestampMillis = sourceTsMillis,
        updatedAtMillis = 1_796_400_000_000L
    )

    private val good = AssetHistoryResult(
        points = listOf(
            AssetHistoryPoint(1_796_400_000L, 84_000.0),
            AssetHistoryPoint(1_796_403_600L, 84_500.0),
            AssetHistoryPoint(1_796_407_200L, 85_000.0)
        ),
        sourceLabel = "Wallex",
        isRealData = true
    )
    private val empty = AssetHistoryResult(emptyList(), "", false)

    private fun repository(
        remote: MarketDataSource,
        clock: () -> Long,
        sampleStore: PriceSampleStore = PriceSampleStore { File(tmpDir.root, "samples_${System.nanoTime()}.json") }
    ): Pair<PreferencesRepository, MarketRepository> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = tmpDir.newFile("rel_prefs_${System.nanoTime()}.preferences_pb")
        val prefsRepo = PreferencesRepository(context, PreferenceDataStoreFactory.create { dsFile })
        return prefsRepo to MarketRepository(
            context, prefsRepo, remote = remote, clockMillis = clock, priceSampleStore = sampleStore
        )
    }

    private fun uniqueId(prefix: String) = "${prefix}_${System.nanoTime()}"

    // ------------------------------------------------------------------ repository

    @Test
    fun `repository keeps the last good series through empty, failed and cancelled reloads, whatever its age`() = runTest {
        var now = 1_796_410_000_000L
        val remote = ScriptedRemote()
        val (_, repo) = repository(remote, clock = { now })
        val eur = asset(uniqueId("EURREL"))

        remote.reply = Reply.Result(good)
        assertEquals(good.points, repo.fetchHistory(eur, TimeRange.D7).points)

        now += 2L * 24L * 3600L * 1000L // two days in the background: far past the cache TTL
        remote.reply = Reply.Result(empty)
        val afterEmpty = repo.fetchHistory(eur, TimeRange.D7)
        assertEquals(2, remote.historyCalls.get())
        assertEquals("an empty reload returns the last good series", good.points, afterEmpty.points)
        assertTrue(afterEmpty.isRealData)

        remote.reply = Reply.Fail(IOException("radio still waking up"))
        assertEquals(good.points, repo.fetchHistory(eur, TimeRange.D7, forceRefresh = true).points)

        remote.reply = Reply.Fail(CancellationException("the other waiter gave up"))
        val afterCancel = repo.fetchHistory(eur, TimeRange.D7, forceRefresh = true)
        assertEquals("a request cancelled underneath is a failure, not our cancellation", good.points, afterCancel.points)

        remote.reply = Reply.Result(AssetHistoryResult(listOf(AssetHistoryPoint(1_796_500_000L, 86_000.0)), "Wallex", true))
        assertEquals("a single point never replaces a series", good.points, repo.fetchHistory(eur, TimeRange.D7, true).points)

        val fresher = good.copy(points = good.points.map { it.copy(priceToman = it.priceToman + 100.0) })
        remote.reply = Reply.Result(fresher)
        assertEquals(fresher.points, repo.fetchHistory(eur, TimeRange.D7, forceRefresh = true).points)
    }

    @Test
    fun `a 24H chart with no source series is drawn from this device's recorded prices`() = runTest {
        val nowMillis = 1_796_460_000_000L
        val nowSec = nowMillis / 1000L
        val store = PriceSampleStore { File(tmpDir.root, "samples_24h.json") }
        val remote = ScriptedRemote().apply { reply = Reply.Result(empty) }
        val (_, repo) = repository(remote, clock = { nowMillis }, sampleStore = store)
        val id = uniqueId("AEDREL")

        store.record(listOf(asset(id, 23_000.0, (nowSec - 3_600L) * 1000L)), nowSec)
        store.record(listOf(asset(id, 23_100.0, (nowSec - 600L) * 1000L)), nowSec)

        val result = repo.fetchHistory(asset(id), TimeRange.H24)
        assertTrue(result.isRealData)
        assertEquals(MarketRepository.DEVICE_SAMPLES_LABEL, result.sourceLabel)
        assertEquals(listOf(nowSec - 3_600L, nowSec - 600L), result.points.map { it.timestampSec })
        assertEquals(listOf(23_000.0, 23_100.0), result.points.map { it.priceToman })
    }

    @Test
    fun `expired H24 history cache older than 24H window is pruned rather than served days later`() = runTest {
        var now = 1_796_410_000_000L
        val remote = ScriptedRemote()
        val (_, repo) = repository(remote, clock = { now })
        val eur = asset(uniqueId("EUR_OLD_H24"))

        remote.reply = Reply.Result(good)
        assertEquals(good.points, repo.fetchHistory(eur, TimeRange.H24).points)

        // Advance 3 days without a valid remote response: those 3-day-old points must NOT appear as 24H data.
        now += 3L * 24L * 3600L * 1000L
        remote.reply = Reply.Result(empty)
        val afterThreeDays = repo.fetchHistory(eur, TimeRange.H24)
        assertTrue(afterThreeDays.points.isEmpty())
        assertFalse(afterThreeDays.isRealData)
    }

    // ------------------------------------------------------------------ sample store and sparklines

    @Test
    fun `price samples take only fresh, source-stamped prices, one per five minutes, for 26 hours`() = runTest {
        val nowSec = 1_796_460_000L
        val ts = (nowSec - 100L) * 1000L
        val samples = PriceSamplePolicy.samplesFrom(
            listOf(
                asset("A", 10.0, ts),
                asset("NO_TS", 10.0, 0L),
                asset("CACHED", 10.0, ts).copy(servedFromCacheAtMillis = 1L),
                asset("DISPUTED", 10.0, ts).copy(disputed = true),
                asset("STALE", 10.0, ts).copy(freshness = DataFreshness.CACHED),
                asset("ZERO", 0.0, ts)
            )
        )
        assertEquals(setOf("A"), samples.keys)
        assertEquals(PriceSample(nowSec - 100L, 10.0), samples.getValue("A"))

        var merged = PriceSamplePolicy.merge(emptyMap(), samples, nowSec)
        // Same 5-minute bucket: ignored. Next bucket: added.
        val bucketStart = Math.floorDiv(nowSec - 100L, PriceSamplePolicy.BUCKET_SEC) * PriceSamplePolicy.BUCKET_SEC
        merged = PriceSamplePolicy.merge(merged, mapOf("A" to PriceSample(bucketStart + 1L, 11.0)), nowSec)
        assertEquals(1, merged.getValue("A").size)
        merged = PriceSamplePolicy.merge(merged, mapOf("A" to PriceSample(bucketStart + 300L, 12.0)), nowSec + 400L)
        assertEquals(listOf(10.0, 12.0), merged.getValue("A").map { it.price })

        val expired = PriceSamplePolicy.compact(merged.getValue("A"), nowSec + PriceSamplePolicy.RETENTION_SEC + 1_000L)
        assertTrue(expired.isEmpty())
        val future = PriceSamplePolicy.merge(emptyMap(), mapOf("B" to PriceSample(nowSec + 3_600L, 5.0)), nowSec)
        assertFalse("a future sample is dropped", future.containsKey("B"))
    }

    @Test
    fun `rows without a source sparkline get their recorded line, else keep the previous one, never a fake`() {
        val nowSec = 1_796_460_000L
        val samples = mapOf(
            "EUR" to listOf(PriceSample(nowSec - 7_200L, 1.0), PriceSample(nowSec - 3_600L, 2.0)),
            "ONE" to listOf(PriceSample(nowSec - 60L, 3.0))
        )
        val previous = mapOf("GBP" to asset("GBP").copy(sparkline = listOf(7.0, 8.0)))
        val out = PriceSamplePolicy.withSparklines(
            listOf(
                asset("EUR"),
                asset("BTC").copy(sparkline = listOf(5.0, 6.0, 7.0)),
                asset("GBP"),
                asset("ONE")
            ),
            samples,
            previous,
            nowSec
        ).associateBy { it.id }

        assertEquals(listOf(1.0, 2.0), out.getValue("EUR").sparkline)
        assertEquals("a source sparkline is kept", listOf(5.0, 6.0, 7.0), out.getValue("BTC").sparkline)
        assertEquals("the previous line is kept when nothing new exists", listOf(7.0, 8.0), out.getValue("GBP").sparkline)
        assertTrue("one sample is not a line", out.getValue("ONE").sparkline.isEmpty())
    }

    @Test
    fun `the sample store persists across instances and a failed write leaves the old file intact`() = runTest {
        val nowSec = 1_796_460_000L
        val file = File(tmpDir.root, "persist_samples.json")
        val store = PriceSampleStore { file }
        store.record(listOf(asset("EUR", 90_000.0, (nowSec - 900L) * 1000L)), nowSec)

        val reopened = PriceSampleStore { file }
        assertEquals(listOf(PriceSample(nowSec - 900L, 90_000.0)), reopened.load(nowSec)["EUR"])

        val before = file.readText()
        val failing = PriceSampleStore({ file }, { _, _ -> false })
        val result = failing.record(listOf(asset("EUR", 91_000.0, (nowSec - 100L) * 1000L)), nowSec)
        assertEquals(before, file.readText())
        assertEquals(1, result.getValue("EUR").size)
        assertFalse(File(tmpDir.root, "persist_samples.json.tmp").exists())
    }

    @Test
    fun `a recorded series fills only the gaps of a source series`() {
        val source = listOf(AssetHistoryPoint(1_000L, 1.0), AssetHistoryPoint(5_000L, 2.0))
        val recorded = listOf(AssetHistoryPoint(1_060L, 9.0), AssetHistoryPoint(3_000L, 1.5))
        assertEquals(
            listOf(AssetHistoryPoint(1_000L, 1.0), AssetHistoryPoint(3_000L, 1.5), AssetHistoryPoint(5_000L, 2.0)),
            PriceSamplePolicy.mergeIntoHistory(source, recorded)
        )
    }

    // ------------------------------------------------------------------ ViewModel background -> resume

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

    @Test
    fun `an open chart survives an empty, failed or cancelled reload after the app resumes`() = runTest(testDispatcher) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var now = 1_796_410_000_000L
        val remote = ScriptedRemote().apply { reply = Reply.Result(good) }
        val (prefsRepo, repo) = repository(remote, clock = { now })
        val vm = MarketViewModel(app, prefsRepo, repo, autoStart = false, clockMillis = { now })
        val eur = asset(uniqueId("EURVM"))
        val cacheFile = File(app.filesDir, "history_cache/${eur.id}_H24.json")

        vm.openAssetDetail(eur)
        awaitCondition { vm.historyPoints.value.size == 3 && !vm.isHistoryLoading.value }
        assertEquals(good.points, vm.historyPoints.value)

        // Background for an hour; the on-disk cache is gone too, so the repository has nothing to fall back on.
        listOf<Reply>(
            Reply.Result(empty),
            Reply.Fail(IOException("network unreachable")),
            Reply.Fail(CancellationException("shared request cancelled"))
        ).forEach { reply ->
            now += 3_600_000L
            cacheFile.delete()
            remote.reply = reply
            val calls = remote.historyCalls.get()
            vm.onAppResumed()
            awaitCondition { remote.historyCalls.get() > calls && !vm.isHistoryLoading.value }
            assertEquals("after $reply the chart still shows the good series", good.points, vm.historyPoints.value)
            assertEquals("Wallex", vm.historySourceLabel.value)
        }

        // Reopening the sheet shows the remembered series at once, and an empty reload does not wipe it.
        vm.closeAssetDetail()
        cacheFile.delete()
        remote.reply = Reply.Result(empty)
        val calls = remote.historyCalls.get()
        vm.openAssetDetail(eur)
        assertEquals(good.points, vm.historyPoints.value)
        awaitCondition { remote.historyCalls.get() > calls && !vm.isHistoryLoading.value }
        assertEquals(good.points, vm.historyPoints.value)

        // A good reload replaces it.
        val fresher = good.copy(points = good.points.map { it.copy(priceToman = it.priceToman + 50.0) })
        remote.reply = Reply.Result(fresher)
        val calls2 = remote.historyCalls.get()
        vm.retryHistory()
        awaitCondition { remote.historyCalls.get() > calls2 && vm.historyPoints.value == fresher.points }
        assertEquals(fresher.points, vm.historyPoints.value)
    }
}

package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.SpreadSample
import ir.thepoo7an.chand.data.SpreadSamplePolicy
import ir.thepoo7an.chand.data.SpreadSampleStore
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import ir.thepoo7an.chand.model.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertSame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric: the store logs through android.util.Log on its failure paths.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class SpreadSamplesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private fun asset(
        id: String,
        price: Double,
        freshness: DataFreshness = DataFreshness.LIVE,
        primarySource: String? = null,
        calculated: Boolean = false,
        disputed: Boolean = false,
        servedFromCache: Long = 0L
    ) = MarketAsset(
        id = id,
        symbol = id,
        nameFa = id,
        nameEn = id,
        category = if (id == "USDT") AssetCategory.CRYPTO else AssetCategory.FIAT,
        badgeText = "",
        accentHex = 0L,
        priceToman = price,
        freshness = freshness,
        isCalculatedPrice = calculated,
        disputed = disputed,
        servedFromCacheAtMillis = servedFromCache,
        candidates = primarySource?.let {
            listOf(SourceCandidateRecord(sourceName = it, priceToman = price, isPrimary = true, status = CandidateStatus.INCLUDED))
        }.orEmpty()
    )

    private fun pair(
        usd: MarketAsset = asset("USD", 103_000.0, primarySource = "TehranOTC"),
        usdt: MarketAsset = asset("USDT", 100_000.0)
    ) = SpreadSamplePolicy.pairFrom(listOf(usd, usdt), now)

    @Test
    fun `records a pair when both sides are fresh and USD comes from an independent source`() {
        val sample = pair()
        assertNotNull(sample)
        assertEquals(3.0, sample!!.spreadPercent, 1e-9)
        assertEquals(now, sample.timestampMillis)
    }

    @Test
    fun `skips USD that came from the USDT fallback`() {
        assertNull(pair(usd = asset("USD", 100_000.0, primarySource = "Wallex")))
        assertNull(pair(usd = asset("USD", 100_000.0, primarySource = null)))
        assertNull(pair(usd = asset("USD", 100_000.0, primarySource = "TehranOTC", calculated = true)))
    }

    @Test
    fun `skips stale, cached, disputed or missing sides`() {
        assertNull(pair(usd = asset("USD", 103_000.0, DataFreshness.DELAYED, "TehranOTC")))
        assertNull(pair(usdt = asset("USDT", 100_000.0, DataFreshness.CACHED)))
        assertNull(pair(usdt = asset("USDT", 100_000.0, servedFromCache = now - minute)))
        assertNull(pair(usdt = asset("USDT", 100_000.0, disputed = true)))
        assertNull(pair(usdt = asset("USDT", 0.0)))
        assertNull(SpreadSamplePolicy.pairFrom(listOf(asset("USD", 103_000.0, primarySource = "TehranOTC")), now))
    }

    @Test
    fun `rejects an implausible spread instead of storing it`() {
        assertNull(pair(usd = asset("USD", 1_030_000.0, primarySource = "TehranOTC")))
    }

    @Test
    fun `compaction keeps real samples only and thins by age`() {
        val recent = (0 until 10).map { SpreadSample(now - it * minute, 100_000.0 + it, 99_000.0) }
        val old = (0 until 10).map { SpreadSample(now - 10 * day - it * 5 * minute, 101_000.0, 99_000.0) }
        val expired = SpreadSample(now - 400 * day, 101_000.0, 99_000.0)
        val future = SpreadSample(now + day, 101_000.0, 99_000.0)
        val input = recent + old + expired + future
        val out = SpreadSamplePolicy.compact(input, now)

        assertFalse(out.contains(expired))
        assertFalse(out.contains(future))
        // Every kept sample is one of the inputs: nothing interpolated.
        assertTrue(out.all { it in input })
        // 10 one-minute samples fall in at most 3 five-minute buckets; 10 five-minute samples 10 days
        // back fall in at most 2 hourly buckets.
        assertTrue(out.count { it in recent } <= 3)
        assertTrue(out.count { it in old } <= 2)
        assertEquals(out.sortedBy { it.timestampMillis }, out)
    }

    @Test
    fun `range is shown only with enough points`() {
        val few = (0 until 5).map { SpreadSample(now - it * hour, 103_000.0, 100_000.0) }
        val summaryFew = SpreadSamplePolicy.summarize(few, TimeRange.H24, now)
        assertFalse(summaryFew.hasEnoughData)
        assertNull(summaryFew.minPercent)
        assertTrue(summaryFew.points.isEmpty())
        assertNotNull(summaryFew.latest)

        val many = (0 until 24).map { SpreadSample(now - it * hour, 100_000.0 + it * 100, 100_000.0) }
        val summary = SpreadSamplePolicy.summarize(many, TimeRange.H24, now)
        assertTrue(summary.hasEnoughData)
        assertEquals(0.0, summary.minPercent!!, 1e-9)
        assertEquals(2.3, summary.maxPercent!!, 1e-9)
        assertEquals(now, summary.latest!!.timestampMillis)
    }

    @Test
    fun `points bunched in a corner of the range do not count as a range`() {
        val bunched = (0 until 30).map { SpreadSample(now - it * 5 * minute, 103_000.0, 100_000.0) }
        assertFalse(SpreadSamplePolicy.summarize(bunched, TimeRange.D7, now).hasEnoughData)
    }

    @Test
    fun `store survives a reload and ignores a corrupt file`() = runTest {
        val file = java.io.File(tmp.root, "spread_samples.json")
        val store = SpreadSampleStore { file }
        store.record(SpreadSample(now - minute, 103_000.0, 100_000.0), now)
        store.record(SpreadSample(now - 20 * minute, 102_000.0, 100_000.0), now)

        val reloaded = SpreadSampleStore { file }.reload(now)
        assertEquals(2, reloaded.size)

        file.writeText("{not json")
        assertTrue(SpreadSampleStore { file }.reload(now).isEmpty())
    }

    @Test
    fun `every store on the same file shares one lock`() {
        val file = java.io.File(tmp.root, "spread_samples.json")
        val sameFileOtherSpelling = java.io.File(java.io.File(tmp.root, "sub/.."), "spread_samples.json")
        assertSame(SpreadSampleStore.lockFor(file), SpreadSampleStore.lockFor(sameFileOtherSpelling))
        assertFalse(SpreadSampleStore.lockFor(file) === SpreadSampleStore.lockFor(java.io.File(tmp.root, "other.json")))
    }

    @Test
    fun `two store instances writing at the same time lose no sample`() = runTest {
        val file = java.io.File(tmp.root, "spread_samples.json")
        val appStore = SpreadSampleStore { file }
        val workerStore = SpreadSampleStore { file }
        // 10 minutes apart: every sample lands in its own 5-minute bucket, so compaction keeps all of them.
        withContext(Dispatchers.Default) {
            (0 until 40).map { i ->
                val store = if (i % 2 == 0) appStore else workerStore
                async { store.record(SpreadSample(now - i * 10 * minute, 103_000.0 + i, 100_000.0), now) }
            }.awaitAll()
        }
        assertEquals(40, SpreadSampleStore { file }.reload(now).size)
    }

    @Test
    fun `a failed rename leaves the previous file untouched`() = runTest {
        val file = java.io.File(tmp.root, "spread_samples.json")
        assertTrue(SpreadSampleStore { file }.record(SpreadSample(now - minute, 103_000.0, 100_000.0), now))
        val before = file.readText()

        val failing = SpreadSampleStore({ file }, { _, _ -> false })
        assertFalse(failing.record(SpreadSample(now - 20 * minute, 102_000.0, 100_000.0), now))

        assertEquals(before, file.readText())
        assertFalse(java.io.File(tmp.root, "spread_samples.json.tmp").exists())
        assertEquals(1, failing.samples.value.size)
        assertEquals(1, SpreadSampleStore { file }.reload(now).size)
    }
}

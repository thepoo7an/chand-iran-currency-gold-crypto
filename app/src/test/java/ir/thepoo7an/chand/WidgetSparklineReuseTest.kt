package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CachedMarketSnapshot
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.LiveExtrasMemo
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.widget.WidgetSparklineSeed
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The widget half of the 1.7.1 report: 0 memo hits and 159 misses on the widget path.
 *
 * The cause was never the TTL. A widget sync runs in a new process, so the memo of slow extras was born empty
 * every 15 minutes and the three 24h sparklines were re-fetched for a screen that was already holding them in
 * the snapshot it had just loaded. These tests pin the two halves of the fix: a memo that can be *handed* a
 * series (and still behaves exactly like a fetched one), and a seed rule that refuses anything it cannot
 * honestly reuse.
 */
class WidgetSparklineReuseTest {

    private val now = longArrayOf(1_700_000_000_000L)
    private val events = Collections.synchronizedList(mutableListOf<TrafficEvent>())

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

    // ------------------------------------------------------------------ a seeded memo

    @Test
    fun `a series seeded from the snapshot is served without a single fetch`(): Unit = runBlocking {
        val memo = LiveExtrasMemo(clock = { now[0] })
        val seeded = listOf(70_000.0, 70_800.0, 71_500.0)
        memo.seed(
            key = LiveExtrasMemo.sparklineKey(3, "USDT"),
            value = seeded,
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS
        )
        var fetches = 0

        val series = memo.getOrFetch<List<Double>>(
            key = LiveExtrasMemo.sparklineKey(3, "USDT"),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
            keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
            isEmpty = { it.isEmpty() }
        ) {
            fetches++
            throw AssertionError("a seeded sparkline must never reach the network")
        }

        assertEquals(seeded, series)
        assertEquals("no fetch at all", 0, fetches)
        assertEquals(
            "the reuse is counted as a hit, which is what the widget row was missing",
            listOf(TrafficCounter.LIVE_EXTRAS_MEMO_HIT),
            counters()
        )
    }

    @Test
    fun `a seeded series that is older than the TTL is fetched again`(): Unit = runBlocking {
        val memo = LiveExtrasMemo(clock = { now[0] })
        memo.seed(
            key = LiveExtrasMemo.sparklineKey(3, "BTC"),
            value = listOf(3.0e9, 3.1e9),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS
        )
        now[0] += LiveExtrasMemo.SPARKLINE_TTL_MILLIS
        var fetches = 0

        val series = memo.getOrFetch<List<Double>>(
            key = LiveExtrasMemo.sparklineKey(3, "BTC"),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
            keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
            isEmpty = { it.isEmpty() }
        ) {
            fetches++
            listOf(3.2e9, 3.3e9)
        }

        assertEquals(1, fetches)
        assertEquals(listOf(3.2e9, 3.3e9), series)
    }

    @Test
    fun `a failed fetch never replaces the seeded series with nothing`(): Unit = runBlocking {
        val memo = LiveExtrasMemo(clock = { now[0] })
        val seeded = listOf(1.0, 2.0, 3.0)
        memo.seed(
            key = LiveExtrasMemo.sparklineKey(3, "ETH"),
            value = seeded,
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS
        )
        // Past the TTL, so the memo has to try the network - and the network comes back empty.
        now[0] += LiveExtrasMemo.SPARKLINE_TTL_MILLIS + 1L

        val series = memo.getOrFetch<List<Double>>(
            key = LiveExtrasMemo.sparklineKey(3, "ETH"),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
            keepLastGoodMillis = LiveExtrasMemo.KEEP_LAST_GOOD_MILLIS,
            isEmpty = { it.isEmpty() }
        ) { emptyList<Double>() }

        assertEquals("the last good series wins over an empty answer", seeded, series)
    }

    @Test
    fun `a zero or negative TTL refuses to seed anything`(): Unit = runBlocking {
        val memo = LiveExtrasMemo(clock = { now[0] })
        memo.seed(LiveExtrasMemo.sparklineKey(3, "USDT"), listOf(1.0), ttlMillis = 0L)
        memo.seed(LiveExtrasMemo.sparklineKey(3, "BTC"), listOf(1.0), ttlMillis = -5L)
        var fetches = 0

        val usdt = memo.getOrFetch<List<Double>>(
            key = LiveExtrasMemo.sparklineKey(3, "USDT"),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
            isEmpty = { it.isEmpty() }
        ) {
            fetches++
            listOf(9.0)
        }
        val btc = memo.getOrFetch<List<Double>>(
            key = LiveExtrasMemo.sparklineKey(3, "BTC"),
            ttlMillis = LiveExtrasMemo.SPARKLINE_TTL_MILLIS,
            isEmpty = { it.isEmpty() }
        ) {
            fetches++
            listOf(8.0)
        }

        assertEquals("a refused seed must never answer for the key", listOf(9.0), usdt)
        assertEquals(listOf(8.0), btc)
        assertEquals("both keys had to be fetched", 2, fetches)
    }

    @Test
    fun `the widget and the refresh agree on the key, version included`() {
        assertEquals("cfg7|spark-BTC", LiveExtrasMemo.sparklineKey(7, "BTC"))
        assertFalse(
            "a new live config version must not read the old series",
            LiveExtrasMemo.sparklineKey(7, "BTC") == LiveExtrasMemo.sparklineKey(8, "BTC")
        )
    }

    // ------------------------------------------------------------------ what may be seeded

    @Test
    fun `a fresh snapshot seeds all three sparklines, and only those`() {
        val plan = WidgetSparklineSeed.plan(snapshot(ageMillis = 2L * 60L * 1000L), now[0])

        assertEquals(WidgetSparklineSeed.SYMBOLS.toSet(), plan.keys)
        assertEquals(listOf(70_000.0, 70_500.0, 71_000.0), plan["USDT"])
    }

    @Test
    fun `a snapshot older than one hour seeds nothing`() {
        assertTrue(WidgetSparklineSeed.plan(snapshot(WidgetSparklineSeed.MAX_AGE_MILLIS), now[0]).isNotEmpty())
        assertTrue(
            "one millisecond past the bar resolution is enough to refuse",
            WidgetSparklineSeed.plan(snapshot(WidgetSparklineSeed.MAX_AGE_MILLIS + 1L), now[0]).isEmpty()
        )
    }

    @Test
    fun `a snapshot from the future or without a timestamp seeds nothing`() {
        assertTrue(WidgetSparklineSeed.plan(snapshot(ageMillis = -60_000L), now[0]).isEmpty())
        assertTrue(WidgetSparklineSeed.plan(snapshot(ageMillis = 0L).copy(updatedAtMillis = 0L), now[0]).isEmpty())
        assertTrue(WidgetSparklineSeed.plan(null, now[0]).isEmpty())
    }

    @Test
    fun `a series too short to be a sparkline is not reused`() {
        val cached = snapshot(ageMillis = 60_000L)
        val plan = WidgetSparklineSeed.plan(
            cached.copy(
                assets = cached.assets.map { asset ->
                    if (asset.id == "BTC") asset.copy(sparkline = listOf(3.0e9, 3.1e9)) else asset
                }
            ),
            now[0]
        )

        assertFalse("two points are a line, not a sparkline", plan.containsKey("BTC"))
        assertTrue(plan.containsKey("USDT"))
    }

    // ------------------------------------------------------------------ fixtures

    private fun snapshot(ageMillis: Long): CachedMarketSnapshot = CachedMarketSnapshot(
        assets = WidgetSparklineSeed.SYMBOLS.map { symbol ->
            MarketAsset(
                id = symbol,
                symbol = symbol,
                nameFa = symbol,
                nameEn = symbol,
                category = AssetCategory.CRYPTO,
                badgeText = "",
                accentHex = 0xFF10B981,
                priceToman = 71_000.0,
                priceUsd = 1.0,
                sourceLabel = "Wallex",
                freshness = DataFreshness.CACHED,
                sparkline = listOf(70_000.0, 70_500.0, 71_000.0)
            )
        },
        updatedAtMillis = now[0] - ageMillis,
        sourceSummary = "Wallex"
    )

    private fun counters(): List<TrafficCounter> =
        synchronized(events) { events.filterIsInstance<TrafficEvent.Counter>().toList() }.map { it.counter }
}

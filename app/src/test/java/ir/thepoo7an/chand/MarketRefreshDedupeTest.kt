package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.InFlightRequestDeduplicator
import ir.thepoo7an.chand.network.MarketRemoteDataSource
import ir.thepoo7an.chand.network.RemoteFetchResult
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import java.net.ConnectException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A widget sync builds its own [MarketRemoteDataSource] every 15 minutes. Both in-flight deduplicators used to
 * be **instance** fields, so that data source could never join a refresh the foreground was already running -
 * the ledger shows 1076 leaders against 122 waiters, with 269 Wallex UDF calls for a 15-minute cadence.
 *
 * These tests pin the fix at the level where it matters: two separate data sources (two *clients*, so nothing
 * can quietly coalesce below them) must produce **one** refresh worth of attempts while their refresh inputs
 * are identical, and two data sources with their own deduplicators must still produce two.
 */
class MarketRefreshDedupeTest {

    private val counters = AwaitableList<TrafficEvent.Counter>()

    @After
    fun tearDown() {
        NetworkTrafficRecorder.uninstall()
        counters.clear()
    }

    @Test
    fun `two data sources share one in-flight refresh by default`(): Unit = runBlocking {
        val single = attemptsOfOneRefresh()

        val attempts = AtomicInteger(0)
        val gate = CountDownLatch(1)
        val first = MarketRemoteDataSource(client = countingClient(attempts, gate))
        val second = MarketRemoteDataSource(client = countingClient(attempts, gate))

        runConcurrently(first, second, gate)

        assertEquals(
            "the second refresh joined the one already in flight instead of asking the providers again",
            single.toLong(),
            attempts.get().toLong()
        )
        assertTrue(
            "the second refresh was a waiter on the first",
            counters.snapshot().any { it.counter == TrafficCounter.DEDUPE_WAITER && it.origin == JOINER_ORIGIN }
        )
    }

    @Test
    fun `two data sources with their own deduplicators still refresh twice`(): Unit = runBlocking {
        val single = attemptsOfOneRefresh()

        val attempts = AtomicInteger(0)
        val gate = CountDownLatch(1)
        val first = MarketRemoteDataSource(
            client = countingClient(attempts, gate),
            liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
        )
        val second = MarketRemoteDataSource(
            client = countingClient(attempts, gate),
            liveMarketDeduplicator = InFlightRequestDeduplicator<String, RemoteFetchResult>()
        )

        runConcurrently(first, second, gate)

        assertEquals(
            "without sharing, the same input costs the providers a second full fan-out",
            (2 * single).toLong(),
            attempts.get().toLong()
        )
    }

    // ------------------------------------------------------------------ fixtures

    private suspend fun attemptsOfOneRefresh(): Int {
        val attempts = AtomicInteger(0)
        MarketRemoteDataSource(client = countingClient(attempts, gate = null))
            .fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
        return attempts.get()
    }

    /**
     * Starts [first], waits until its refresh is registered as in flight, starts [second], waits until the
     * second one has reached its deduplicator (as a waiter when they share one, as its own leader when they
     * do not), and only then lets the provider calls through [gate].
     *
     * The overlap used to come from holding every call for a fixed 400 ms and starting the second refresh
     * 100 ms after the first; now it is guaranteed by ordering instead of by timing. Each refresh carries
     * its own traffic origin so its first deduplicator decision can be told apart from the other's.
     */
    private suspend fun runConcurrently(
        first: MarketRemoteDataSource,
        second: MarketRemoteDataSource,
        gate: CountDownLatch
    ): Unit = coroutineScope {
        NetworkTrafficRecorder.install(TrafficEventSink { event -> (event as? TrafficEvent.Counter)?.let(counters::add) })
        try {
            val leader = async(Dispatchers.IO) {
                TrafficContext.withOrigin(LEADER_ORIGIN) {
                    first.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
                }
            }
            awaitDedupeDecision(LEADER_ORIGIN)
            val joiner = async(Dispatchers.IO) {
                TrafficContext.withOrigin(JOINER_ORIGIN) {
                    second.fetchLiveMarket(lastKnownUsdToman = null, cachedAssetsById = emptyMap())
                }
            }
            awaitDedupeDecision(JOINER_ORIGIN)
            gate.countDown()
            leader.await()
            joiner.await()
        } finally {
            // Never leave a provider call parked if an assertion above threw.
            gate.countDown()
            NetworkTrafficRecorder.uninstall()
        }
    }

    /** The first leader/waiter counter a refresh records is its market-level deduplicator's decision. */
    private fun awaitDedupeDecision(origin: TrafficOrigin) {
        val seen = counters.awaitSnapshot { events ->
            events.any {
                it.origin == origin &&
                    (it.counter == TrafficCounter.DEDUPE_LEADER || it.counter == TrafficCounter.DEDUPE_WAITER)
            }
        }
        assertTrue(
            "the $origin refresh never reached its deduplicator; saw ${seen.map { it.counter to it.origin }}",
            seen.any { it.origin == origin }
        )
    }

    /**
     * A client that fails every call the way a dead network does - a refused connection - after [gate] opens
     * (at once when there is no gate), so two concurrent refreshes genuinely overlap.
     *
     * A refused connection is judged the same way however long the attempt took (only a DNS failure is judged
     * by its measured time), so the attempt count of a gated refresh equals that of an ungated one.
     *
     * A custom base client also makes [ir.thepoo7an.chand.network.NetworkConfig.clientFor] build per-call
     * profiled clients, so the HTTP-level deduplication cannot mask what the market-level one does here.
     */
    private fun countingClient(attempts: AtomicInteger, gate: CountDownLatch?): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            attempts.incrementAndGet()
            gate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            throw ConnectException("Failed to connect to ${chain.request().url.host}")
        })
        .build()

    private companion object {
        val LEADER_ORIGIN = TrafficOrigin.FOREGROUND_REFRESH
        val JOINER_ORIGIN = TrafficOrigin.WIDGET_SYNC

        /** Only reached when the ordering above is broken; a passing run opens the gate within milliseconds. */
        const val GATE_TIMEOUT_SECONDS = 10L
    }
}

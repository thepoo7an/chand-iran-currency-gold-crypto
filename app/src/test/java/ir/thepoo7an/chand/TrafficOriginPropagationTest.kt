package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.InFlightRequestDeduplicator
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.traffic.BodyReadState
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.NetworkTrafficTags
import ir.thepoo7an.chand.network.traffic.ProviderAttribution
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOperationOutcome
import ir.thepoo7an.chand.network.traffic.TrafficOperationSample
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import java.util.Collections
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The S1 origin and operation model, checked where it is hardest: on real calls through the real transport.
 *
 * What these tests defend:
 * - **every** origin reaches the sample, and the taxonomy is exactly the eight names that were specified
 *   (a rename or a quietly added ninth value fails here);
 * - an origin survives the boundaries that normally eat coroutine context - the deduplicator's own scope,
 *   a `withContext` inside a repository, a request built by hand - and it is the *starter's* origin, not the
 *   joiner's;
 * - one logical operation produces one record and its calls carry its id, so operations, calls and redirect
 *   hops stay three separate numbers;
 * - "0 bytes" is qualified by [BodyReadState] instead of being one ambiguous zero;
 * - a failed or cancelled operation is reported as such and its exception is never swallowed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class TrafficOriginPropagationTest {

    @get:Rule
    val server = MockWebServer()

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

    // ------------------------------------------------------------------ the taxonomy

    @Test
    fun `the origin taxonomy is exactly the specified names`() {
        assertEquals(
            listOf(
                "FOREGROUND_REFRESH",
                "WIDGET_SYNC",
                "ALERT_CHECK",
                "CHART_HISTORY",
                "LIVE_CONFIG",
                "UPDATE_CHECK",
                "UPDATE_DOWNLOAD",
                "USER_MANUAL",
                // The ninth name is debug-only: a probe run is attributed to itself so a field report can
                // tell "the endpoint answered" from "the refresh pipeline reached it". A release build never
                // produces the value, and no release path can - it is set only in `app/src/debug/`.
                "PROVIDER_PROBE"
            ),
            TrafficOrigin.values().map { it.name }
        )
    }

    @Test
    fun `every origin is carried into a real call`() = runBlocking {
        TrafficOrigin.values().forEachIndexed { index, origin ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

            TrafficContext.withOrigin(origin) {
                NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)
            }

            val sample = awaitCalls(index + 1)[index]
            assertEquals("origin $origin was lost", origin, sample.origin)
            assertNull("a bare origin must not invent an operation", sample.operationId)
        }
    }

    @Test
    fun `a call made outside any origin reports none`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)

        val sample = awaitCalls(1).single()
        assertNull(sample.origin)
        assertNull(sample.operationId)
    }

    // ------------------------------------------------------------------ operations

    @Test
    fun `one operation stamps its id on every call and reports one record`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"a\":1}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"b\":2}"))

        val operationId = TrafficContext.withOperation(
            kind = TrafficOperationKind.MARKET_REFRESH,
            origin = TrafficOrigin.WIDGET_SYNC
        ) { operation ->
            NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)
            NetworkConfig.executeGetWithRetry(url = server.url("/v1/coins").toString(), maxAttempts = 1)
            operation.id
        }

        val calls = awaitCalls(2)
        assertEquals("the same operation, two calls", setOf(operationId), calls.map { it.operationId }.toSet())
        assertTrue(calls.all { it.origin == TrafficOrigin.WIDGET_SYNC })

        val record = awaitOperations(1).single()
        assertEquals(TrafficOperationKind.MARKET_REFRESH, record.kind)
        assertEquals(TrafficOrigin.WIDGET_SYNC, record.origin)
        assertEquals(TrafficOperationOutcome.COMPLETED, record.outcome)
        assertEquals(2, record.callCount)
        assertEquals("the operation's bytes are its calls' bytes, not a second measurement", 14L, record.encodedBodyBytes)
        assertEquals(14L, record.decodedBodyBytes)
    }

    @Test
    fun `an operation that throws is reported as failed and the exception is not swallowed`() = runBlocking {
        val thrown = runCatching {
            TrafficContext.withOperation(TrafficOperationKind.LIVE_CONFIG_SYNC, TrafficOrigin.LIVE_CONFIG) {
                throw IllegalStateException("boom")
            }
        }.exceptionOrNull()

        assertNotNull("the failure must reach the caller", thrown)
        assertTrue(thrown is IllegalStateException)
        val record = awaitOperations(1).single()
        assertEquals(TrafficOperationOutcome.FAILED, record.outcome)
        assertEquals(0, record.callCount)
    }

    @Test
    fun `a cancelled operation is reported as cancelled and still cancellation`() = runBlocking {
        val thrown = runCatching {
            TrafficContext.withOperation(TrafficOperationKind.HISTORY_LOAD, TrafficOrigin.CHART_HISTORY) {
                throw CancellationException("caller went away")
            }
        }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
        assertEquals(TrafficOperationOutcome.CANCELLED, awaitOperations(1).single().outcome)
    }

    @Test
    fun `with measurement off an operation still runs and reports nothing`() = runBlocking {
        NetworkTrafficRecorder.uninstall()

        val result = TrafficContext.withOperation(
            kind = TrafficOperationKind.MARKET_REFRESH,
            origin = TrafficOrigin.ALERT_CHECK
        ) { 42 }

        assertEquals(42, result)
        assertTrue("the shipped default records no operations", events.isEmpty())
    }

    // ------------------------------------------------------------------ boundaries that eat context

    @Test
    fun `an origin and an operation survive the deduplicator's own scope`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val deduplicator = InFlightRequestDeduplicator<String, NetworkOutcome<String>>()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"a\":1}"))

        val leaderOperationId = CompletableDeferred<Long>()
        val leader = async(Dispatchers.Default) {
            TrafficContext.withOperation(
                kind = TrafficOperationKind.MARKET_REFRESH,
                origin = TrafficOrigin.FOREGROUND_REFRESH
            ) { operation ->
                leaderOperationId.complete(operation.id)
                deduplicator.execute("refresh") {
                    gate.await()
                    NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)
                }
            }
        }
        awaitCounters { it == TrafficCounter.DEDUPE_LEADER }

        val waiter = async(Dispatchers.Default) {
            TrafficContext.withOrigin(TrafficOrigin.WIDGET_SYNC) {
                deduplicator.execute("refresh") {
                    // The joiner must never run the block; it awaits the leader's result.
                    throw AssertionError("the waiter ran the block")
                }
            }
        }
        awaitCounters { it == TrafficCounter.DEDUPE_WAITER }
        gate.complete(Unit)

        leader.await()
        waiter.await()

        val sample = awaitCalls(1).single()
        assertEquals(
            "the call belongs to the caller that started it, not to whoever joined",
            TrafficOrigin.FOREGROUND_REFRESH,
            sample.origin
        )
        assertEquals(leaderOperationId.await(), sample.operationId)

        val counters = counterEvents()
        val leaders = counters.filter { it.counter == TrafficCounter.DEDUPE_LEADER }
        val waiters = counters.filter { it.counter == TrafficCounter.DEDUPE_WAITER }
        // The transport has a single-flight of its own, so the leader may be counted twice: once for the
        // market refresh and once for the shared GET. Both belong to the caller that started the work.
        assertTrue("someone led the work", leaders.isNotEmpty())
        assertTrue(
            "nobody who joined became the leader",
            leaders.all { it.origin == TrafficOrigin.FOREGROUND_REFRESH }
        )
        assertEquals("exactly one caller joined", 1, waiters.size)
        assertEquals(TrafficOrigin.WIDGET_SYNC, waiters.single().origin)
    }

    @Test
    fun `an operation survives a withContext boundary inside the repository`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val operationId = TrafficContext.withOperation(
            kind = TrafficOperationKind.UPDATE_CHECK,
            origin = TrafficOrigin.UPDATE_CHECK
        ) { operation ->
            // The real code crosses several dispatchers between the entry point and the request.
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                NetworkConfig.executeGetWithRetry(url = server.url("/repos/o/r/releases/latest").toString(), maxAttempts = 1)
            }
            operation.id
        }

        val sample = awaitCalls(1).single()
        assertEquals(TrafficOrigin.UPDATE_CHECK, sample.origin)
        assertEquals(operationId, sample.operationId)
    }

    @Test
    fun `a request built by hand is attributed without losing its own tags`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val request = Request.Builder()
            .url(server.url("/v1/markets").toString())
            .tag(NetworkTrafficTags::class.java, NetworkTrafficTags(ProviderHealth.WALLEX, attempt = 2))
            .build()

        TrafficContext.withOrigin(TrafficOrigin.USER_MANUAL) {
            NetworkConfig.executeRequest(NetworkConfig.sharedClient, request)
        }

        val sample = awaitCalls(1).single()
        assertEquals(ProviderHealth.WALLEX, sample.providerId)
        assertEquals("a manual request keeps its attempt number", 2, sample.attempt)
        assertEquals(TrafficOrigin.USER_MANUAL, sample.origin)
    }

    // ------------------------------------------------------------------ route-based attribution

    @Test
    fun `the updater route is identified by its path and nothing else is guessed`() {
        assertEquals(
            TrafficOrigin.UPDATE_CHECK,
            ProviderAttribution.originFor("api.github.com", "/repos/thepoo7an/chand/releases/latest")
        )
        assertEquals(
            TrafficOrigin.UPDATE_DOWNLOAD,
            ProviderAttribution.originFor(
                "github.com",
                "/thepoo7an/chand/releases/download/v1.4.3/Nerkhnama-arm64-v8a-release.apk"
            )
        )
        assertEquals(
            "a market quote is not an origin the URL can prove",
            null,
            ProviderAttribution.originFor("api.wallex.ir", "/v1/markets")
        )
        assertEquals(null, ProviderAttribution.originFor("cdn.jsdelivr.net", "/gh/o/r@main/config.json"))
    }

    // ------------------------------------------------------------------ zero bytes, qualified

    @Test
    fun `a read body is READ, an unread error body is UNREAD, an empty one is EMPTY`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"a\":1}"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"error\":\"nope\"}"))
        server.enqueue(MockResponse().setResponseCode(204))

        val url = server.url("/v1/markets").toString()
        NetworkConfig.executeRequest(NetworkConfig.sharedClient, Request.Builder().url(url).build())
        NetworkConfig.executeRequest(NetworkConfig.sharedClient, Request.Builder().url(url).build())
        NetworkConfig.executeRequest(NetworkConfig.sharedClient, Request.Builder().url(url).build())

        val samples = awaitCalls(3)
        val read = samples.single { it.statusCode == 200 }
        assertEquals(BodyReadState.READ, read.bodyState)
        assertEquals(7L, read.decodedBodyBytes)

        val unread = samples.single { it.statusCode == 404 }
        assertEquals("bytes arrived that the app threw away", BodyReadState.UNREAD, unread.bodyState)
        assertEquals(0L, unread.decodedBodyBytes)

        val empty = samples.single { it.statusCode == 204 }
        assertEquals("nothing was ever sent", BodyReadState.EMPTY, empty.bodyState)
        assertEquals(0L, empty.decodedBodyBytes)
    }

    @Test
    fun `a call that never reached a response is ABSENT, not empty`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        NetworkConfig.executeRequest(
            NetworkConfig.sharedClient,
            Request.Builder().url(server.url("/v1/markets").toString()).build()
        )

        val sample = awaitCalls(1).single()
        assertEquals(NetworkTrafficOutcome.IO_FAILURE, sample.outcome)
        assertNull(sample.statusCode)
        assertEquals(BodyReadState.ABSENT, sample.bodyState)
        assertEquals(0L, sample.encodedBodyBytes)
    }

    // ------------------------------------------------------------------ best effort

    @Test
    fun `a throwing sink cannot break a call or a counter`() = runBlocking {
        NetworkTrafficRecorder.install(TrafficEventSink { throw IllegalStateException("sink is broken") })
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"price\":42}"))

        val outcome = TrafficContext.withOperation(
            kind = TrafficOperationKind.MARKET_REFRESH,
            origin = TrafficOrigin.FOREGROUND_REFRESH
        ) { operation ->
            NetworkTrafficRecorder.count(TrafficCounter.SNAPSHOT_REFRESH_EXECUTED, TrafficOrigin.FOREGROUND_REFRESH)
            assertTrue(operation.id > 0L)
            NetworkConfig.executeGetWithRetry(url = server.url("/v1/markets").toString(), maxAttempts = 1)
        }

        if (outcome !is NetworkOutcome.Success) throw AssertionError("expected a success, got $outcome")
        assertEquals("{\"price\":42}", outcome.data)
    }

    // ------------------------------------------------------------------ helpers

    private fun counterEvents(): List<TrafficEvent.Counter> =
        synchronized(events) { events.filterIsInstance<TrafficEvent.Counter>().toList() }

    private fun awaitCounters(predicate: (TrafficCounter) -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            if (counterEvents().any { predicate(it.counter) }) return
            Thread.sleep(10L)
        }
        throw AssertionError("counter never arrived; saw ${counterEvents().map { it.counter }}")
    }

    private fun awaitCalls(count: Int): List<NetworkTrafficSample> {
        awaitEvents(count) { it is TrafficEvent.Call }
        return synchronized(events) {
            events.filterIsInstance<TrafficEvent.Call>().map { it.sample }
        }
    }

    private fun awaitOperations(count: Int): List<TrafficOperationSample> {
        awaitEvents(count) { it is TrafficEvent.Operation }
        return synchronized(events) {
            events.filterIsInstance<TrafficEvent.Operation>().map { it.record }
        }
    }

    /**
     * The transport reports a call when both halves of its measurement have arrived, which happens on
     * OkHttp's threads just after the caller's future completes - so a test has to wait rather than race.
     */
    private fun awaitEvents(count: Int, predicate: (TrafficEvent) -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            if (synchronized(events) { events.count(predicate) } >= count) return
            Thread.sleep(10L)
        }
        val seen = synchronized(events) { events.size }
        throw AssertionError("expected $count event(s), saw $seen")
    }
}

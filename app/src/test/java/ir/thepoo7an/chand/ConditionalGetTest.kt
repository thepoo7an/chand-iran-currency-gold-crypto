package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.ConditionalGetStore
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import java.util.Collections
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * `Wallex /v1/markets` was the most expensive route of the 65-hour report: 124 calls, 8.9 MB on the wire and
 * 48.5 MB decoded - about 370 KB per call to read a handful of pairs. HTTP already answers this when a provider
 * publishes a validator, so a refresh sends `If-None-Match` and a `304` costs headers instead of the table.
 *
 * These tests pin what makes that safe: the body that answers a `304` is the one the provider validated and
 * keeps its own receive time, nothing is remembered without an `ETag`, and a `304` that arrives with nothing to
 * serve falls back to a real request instead of becoming an empty success.
 */
class ConditionalGetTest {

    @get:Rule
    val server = MockWebServer()

    private val payload = """{"result":{"symbols":{"BTCTMN":{"stats":{"lastPrice":"3.5e9"}}}}}"""
    private val events = Collections.synchronizedList(mutableListOf<TrafficEvent>())

    @Before
    fun setUp() {
        events.clear()
        NetworkConfig.conditionalGetStore.clear()
        NetworkTrafficRecorder.install(TrafficEventSink { events.add(it) })
    }

    @After
    fun tearDown() {
        NetworkConfig.conditionalGetStore.clear()
        NetworkTrafficRecorder.uninstall()
        events.clear()
    }

    @Test
    fun `an unchanged payload is revalidated instead of downloaded again`(): Unit = runBlocking {
        enqueueFullPayload(etag = "\"v1\"")
        enqueueNotModified()

        val first = TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) { fetch() }
        val second = TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) { fetch() }

        assertEquals(
            "the full table came down once",
            payload,
            (first as NetworkOutcome.Success<String>).data
        )
        assertEquals(
            "the 304 is served from what we already validated",
            payload,
            (second as NetworkOutcome.Success<String>).data
        )
        assertNull("the first request was a plain one", server.takeRequest().getHeader("If-None-Match"))
        assertEquals(
            "the second request asked for the validator the first one received",
            "\"v1\"",
            server.takeRequest().getHeader("If-None-Match")
        )
        assertEquals("a 304 is a saving, not a failure", 1, revalidations())
    }

    @Test
    fun `a 304 keeps the payload's own receive time, never the moment it was revalidated`(): Unit = runBlocking {
        // The payload says when it was produced; the 304 arrives a day later with its own Date. Both stamps are
        // fixed, so the test no longer has to wait for the wall clock to move to tell them apart.
        enqueueFullPayload(etag = "\"v1\"", date = PAYLOAD_DATE_HEADER)
        enqueueNotModified(date = REVALIDATION_DATE_HEADER)

        val first = fetch() as NetworkOutcome.Success<String>
        // The clock the app uses for freshness must not move just because the provider said "unchanged".
        val second = fetch() as NetworkOutcome.Success<String>

        assertEquals("the payload keeps the Date it was served with", PAYLOAD_DATE_MILLIS, first.receivedAtMillis)
        assertEquals(first.receivedAtMillis, second.receivedAtMillis)
        assertTrue("the payload is older than the revalidation", second.receivedAtMillis < REVALIDATION_DATE_MILLIS)
    }

    @Test
    fun `a payload without an ETag is downloaded every time`(): Unit = runBlocking {
        enqueueFullPayload(etag = null)
        enqueueFullPayload(etag = null)

        fetch()
        fetch()

        assertNull("no validator, no conditional request", server.takeRequest().getHeader("If-None-Match"))
        assertNull("and none on the second request either", server.takeRequest().getHeader("If-None-Match"))
        assertEquals("nothing was counted as revalidated", 0, revalidations())
    }

    @Test
    fun `a 304 nobody can serve ends as a plain HTTP error, never as an empty success`(): Unit = runBlocking {
        // The server answers 304 without us ever having asked conditionally: there is no body to serve.
        enqueueNotModified()
        enqueueNotModified()

        val outcome = fetch()

        assertEquals(304, (outcome as NetworkOutcome.HttpError).code)
        assertEquals("nothing was counted as revalidated", 0, revalidations())
        assertEquals("and nothing was remembered", 0, NetworkConfig.conditionalGetStore.size())
    }

    @Test
    fun `an expired entry stops being used as a validator`() {
        val now = longArrayOf(1_700_000_000_000L)
        val store = ConditionalGetStore(clock = { now[0] })
        store.remember("https://api.wallex.ir/v1/markets", "\"v1\"", payload, receivedAtMillis = 1L)

        assertNotNull("fresh entries answer", store.validatorFor("https://api.wallex.ir/v1/markets"))
        now[0] += ConditionalGetStore.MAX_AGE_MILLIS + 1L
        assertNull("an old entry is not revalidated any more", store.validatorFor("https://api.wallex.ir/v1/markets"))
        assertNull("and it is not served either", store.remembered("https://api.wallex.ir/v1/markets"))
    }

    @Test
    fun `an oversized payload is not remembered`() {
        val store = ConditionalGetStore(maxBodyChars = 16)
        store.remember("https://api.wallex.ir/v1/markets", "\"v1\"", payload, receivedAtMillis = 1L)

        assertEquals(0, store.size())
        assertNull(store.validatorFor("https://api.wallex.ir/v1/markets"))
    }

    // ------------------------------------------------------------------ fixtures

    private fun enqueueFullPayload(etag: String?, date: String? = null) {
        val response = MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(payload)
        if (etag != null) response.addHeader("ETag", etag)
        if (date != null) response.addHeader("Date", date)
        server.enqueue(response)
    }

    private fun enqueueNotModified(date: String? = null) {
        val response = MockResponse().setResponseCode(304)
        if (date != null) response.addHeader("Date", date)
        server.enqueue(response)
    }

    private suspend fun fetch(): NetworkOutcome<String> =
        NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            profile = NetworkConfig.RequestProfile.FAST_QUOTE,
            maxAttempts = 2
        )

    private fun revalidations(): Int =
        synchronized(events) {
            events.filterIsInstance<TrafficEvent.Counter>()
                .count { it.counter == TrafficCounter.CONDITIONAL_NOT_MODIFIED }
        }

    private companion object {
        const val PAYLOAD_DATE_HEADER = "Tue, 01 Dec 2026 10:00:00 GMT"
        const val PAYLOAD_DATE_MILLIS = 1_796_119_200_000L
        const val REVALIDATION_DATE_HEADER = "Wed, 02 Dec 2026 10:00:00 GMT"
        const val REVALIDATION_DATE_MILLIS = 1_796_205_600_000L
    }
}

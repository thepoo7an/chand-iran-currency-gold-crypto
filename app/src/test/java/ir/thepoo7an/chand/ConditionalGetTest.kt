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
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `Wallex /v1/markets` was the most expensive route of the 65-hour report: 124 calls, 8.9 MB on the wire and
 * 45.8 MB decoded - about 370 KB per call to read a handful of pairs. HTTP already has the answer when a
 * provider publishes a validator, so a refresh sends `If-None-Match` and a `304` costs headers instead of the
 * table.
 *
 * These tests pin the three things that make that safe: the body that answers a `304` is the one the provider
 * validated (and keeps its own receive time), nothing is remembered without an `ETag`, and a `304` that arrives
 * with nothing to serve falls back to a real request instead of an error.
 */
class ConditionalGetTest {

    private val url = "https://api.wallex.ir/v1/markets"
    private val payload = """{"result":{"symbols":{"BTCTMN":{"stats":{"lastPrice":"3.5e9"}}}}}"""
    private val events = Collections.synchronizedList(mutableListOf<TrafficEvent>())
    private val sentValidators = Collections.synchronizedList(mutableListOf<String?>())

    @Before
    fun setUp() {
        events.clear()
        sentValidators.clear()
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
        val client = client(answerNotModified = true)

        val first = TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) { fetch(client) }
        val second = TrafficContext.withOrigin(TrafficOrigin.FOREGROUND_REFRESH) { fetch(client) }

        assertEquals("the full table came down once", payload, (first as NetworkOutcome.Success<String>).data)
        assertEquals("the 304 is served from what we already validated", payload, (second as NetworkOutcome.Success<String>).data)
        assertEquals(
            "the second request asked for the validator the first one received",
            listOf(null, "\"v1\""),
            sentValidators.toList()
        )
        assertEquals(
            "a 304 is a saving, not a failure",
            listOf(TrafficCounter.CONDITIONAL_NOT_MODIFIED),
            counters()
        )
    }

    @Test
    fun `a 304 keeps the payload's own receive time, never the moment it was revalidated`(): Unit = runBlocking {
        val client = client(answerNotModified = true)
        val first = fetch(client) as NetworkOutcome.Success<String>
        // The clock the app uses for freshness must not move just because the provider said "unchanged".
        Thread.sleep(5)
        val second = fetch(client) as NetworkOutcome.Success<String>

        assertEquals(first.receivedAtMillis, second.receivedAtMillis)
    }

    @Test
    fun `a payload without an ETag is downloaded every time`(): Unit = runBlocking {
        val client = client(answerNotModified = true, etag = null)

        fetch(client)
        fetch(client)

        assertEquals(
            "no validator, no conditional request",
            listOf(null, null),
            sentValidators.toList()
        )
        assertTrue("nothing was counted as revalidated", counters().isEmpty())
    }

    @Test
    fun `an expired entry stops being used as a validator`(): Unit = runBlocking {
        val store = ConditionalGetStore(clock = { storeNow[0] })
        store.remember(url, "\"v1\"", payload, receivedAtMillis = 1L)

        assertNotNull("fresh entries answer", store.validatorFor(url))
        storeNow[0] += ConditionalGetStore.MAX_AGE_MILLIS + 1L
        assertNull("an old entry is not revalidated any more", store.validatorFor(url))
        assertNull("and it is not served either", store.remembered(url))
    }

    @Test
    fun `an oversized payload is not remembered`() {
        val store = ConditionalGetStore(maxBodyChars = 16)
        store.remember(url, "\"v1\"", payload, receivedAtMillis = 1L)

        assertEquals(0, store.size())
        assertNull(store.validatorFor(url))
    }

    @Test
    fun `a 304 nobody can serve ends as a plain HTTP error, never as an empty success`(): Unit = runBlocking {
        // A server that answers 304 without us ever having asked conditionally: there is no body to serve, so
        // this must not become a success with an empty payload.
        val alwaysNotModified = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(304)
                    .message("Not Modified")
                    .build()
            })
            .build()

        val outcome = fetch(alwaysNotModified)

        assertEquals(304, (outcome as NetworkOutcome.HttpError).code)
        assertTrue("nothing was counted as revalidated", counters().isEmpty())
        assertEquals("and nothing was remembered", 0, NetworkConfig.conditionalGetStore.size())
    }

    // ------------------------------------------------------------------ fixtures

    private val storeNow = longArrayOf(1_700_000_000_000L)

    /** A client whose first answer is the full table with an `ETag`, and every later answer is a `304`. */
    private fun client(answerNotModified: Boolean, etag: String? = "\"v1\""): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                sentValidators.add(chain.request().header("If-None-Match"))
                val conditional = chain.request().header("If-None-Match") != null
                if (answerNotModified && conditional) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(304)
                        .message("Not Modified")
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .apply { if (etag != null) header("ETag", etag) }
                        .body(payload.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

    private suspend fun fetch(client: OkHttpClient): NetworkOutcome<String> =
        NetworkConfig.executeGetWithRetry(
            client = client,
            url = url,
            profile = NetworkConfig.RequestProfile.FAST_QUOTE,
            maxAttempts = 2
        )

    private fun counters(): List<TrafficCounter> =
        synchronized(events) { events.filterIsInstance<TrafficEvent.Counter>().toList() }.map { it.counter }
}

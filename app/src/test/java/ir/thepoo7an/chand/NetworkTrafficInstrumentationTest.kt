package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.traffic.NetworkTrafficOutcome
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.NetworkTrafficSample
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.network.traffic.NetworkTrafficTags
import ir.thepoo7an.chand.network.traffic.ProviderAttribution
import ir.thepoo7an.chand.network.traffic.summarizeTraffic
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The S0 transport measurement, pinned against the exact OkHttp version this project ships (4.10.0).
 *
 * What these tests are for: the numbers a later stage will persist and show must mean what their names say.
 * That is why they assert semantics rather than "something was recorded":
 * - encoded vs decoded body bytes, including a gzipped response, because the OkHttp event listener counts
 *   what it read off the connection while gzip removal happens above it;
 * - one sample per call, one call per retry attempt, and redirects inside a single sample (no double
 *   counting of either);
 * - a failed or cancelled call reports no body bytes instead of inventing them;
 * - a sink that throws cannot affect the payload the app receives.
 *
 * The numbers here are observation only: nothing is persisted, no UI reads them, and the recorder is off
 * unless a test installs a sink.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class NetworkTrafficInstrumentationTest {

    @get:Rule
    val server = MockWebServer()

    private val samples = Collections.synchronizedList(mutableListOf<NetworkTrafficSample>())

    @Before
    fun installRecorder() {
        samples.clear()
        // S1 widened the sink to every measured fact; these S0 tests care about the calls only.
        NetworkTrafficRecorder.install(
            TrafficEventSink { event -> (event as? TrafficEvent.Call)?.let { samples.add(it.sample) } }
        )
    }

    @After
    fun removeRecorder() {
        NetworkTrafficRecorder.uninstall()
        samples.clear()
    }

    // ------------------------------------------------------------------ encoded vs decoded

    @Test
    fun `an uncompressed 200 reports the body once, the same size encoded and decoded`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"a\":1}"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1
        )

        assertTrue(outcome is NetworkOutcome.Success)
        val sample = awaitSample(1).single()
        assertEquals(NetworkTrafficOutcome.SUCCESS, sample.outcome)
        assertEquals(200, sample.statusCode)
        assertEquals(1, sample.attempt)
        assertEquals(0, sample.redirectHops)
        assertEquals("/v1/markets", sample.route)
        // No Content-Encoding: what went over the connection is what the app read.
        assertEquals(7L, sample.encodedBodyBytes)
        assertEquals(7L, sample.decodedBodyBytes)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a gzipped 200 reports the compressed size encoded and the real size decoded`() = runBlocking {
        // Highly compressible on purpose: the two numbers must be visibly different, so a swapped pair
        // cannot pass by accident.
        val plain = "A".repeat(4_096)
        val gzipBytes = gzipOf(plain)
        assertTrue("the fixture really is compressed", gzipBytes.size < plain.length / 8)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Encoding", "gzip")
                .setBody(Buffer().write(gzipBytes))
        )

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/market/udf/history").toString(),
            maxAttempts = 1
        )

        if (outcome !is NetworkOutcome.Success) throw AssertionError("expected a success, got $outcome")
        assertEquals("the app read the decompressed body", 4_096, outcome.data.length)
        val sample = awaitSample(1).single()
        assertEquals("encoded = what OkHttp read off the connection", gzipBytes.size.toLong(), sample.encodedBodyBytes)
        assertEquals("decoded = what the application read", 4_096L, sample.decodedBodyBytes)
    }

    @Test
    fun `a 404 is one HTTP error sample and a body nobody read counts as zero`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/market/stats").toString(),
            maxAttempts = 2
        )

        assertTrue(outcome is NetworkOutcome.HttpError)
        assertEquals("a 404 is not retried", 1, server.requestCount)
        val sample = awaitSample(1).single()
        assertEquals(NetworkTrafficOutcome.HTTP_ERROR, sample.outcome)
        assertEquals(404, sample.statusCode)
        assertEquals(0L, sample.encodedBodyBytes)
        assertEquals(0L, sample.decodedBodyBytes)
    }

    // ------------------------------------------------------------------ retries and redirects

    @Test
    fun `a retried 500 and then 200 are two samples with the same route and different attempts`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 2
        )

        assertTrue(outcome is NetworkOutcome.Success)
        val measured = awaitSample(2).sortedBy { it.attempt }
        assertEquals("a retry is a real second trip, not the same sample", 2, measured.size)
        assertEquals(listOf(1, 2), measured.map { it.attempt })
        assertEquals(
            listOf(NetworkTrafficOutcome.HTTP_ERROR, NetworkTrafficOutcome.SUCCESS),
            measured.map { it.outcome }
        )
        assertEquals("/v1/markets", measured.map { it.route }.toSet().single())
        assertEquals("each attempt is one request", 2, server.requestCount)

        val summary = summarizeTraffic(measured)
        assertEquals(2, summary.calls)
        assertEquals(1, summary.failed)
        assertEquals(measured.sumOf { it.decodedBodyBytes }, summary.decodedBodyBytes)
    }

    @Test
    fun `a followed redirect is one sample with one hop, not two samples`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/final").toString())
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("final"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1
        )

        assertTrue(outcome is NetworkOutcome.Success)
        val sample = awaitSample(1).single()
        assertEquals("the final status, not the 302", 200, sample.statusCode)
        assertEquals("one redirect leg after the first request", 1, sample.redirectHops)
        assertEquals(NetworkTrafficOutcome.SUCCESS, sample.outcome)
        assertEquals("the redirect body never reached the app", 5L, sample.decodedBodyBytes)
        assertEquals(2, server.requestCount)
    }

    // ------------------------------------------------------------------ failures and cancellation

    @Test
    fun `a read timeout is one IO failure with no body bytes`() = runBlocking {
        // NO_RESPONSE: the server accepts the connection and says nothing, so the read timeout is the only
        // thing that can end the call - and no status code exists to report.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        // Same instrumentation (sharedClient is the base), shorter patience so the test stays quick.
        val impatient = NetworkConfig.sharedClient.newBuilder()
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(server.url("/v1/markets"))
            .tag(NetworkTrafficTags::class.java, NetworkTrafficTags(providerId = null, attempt = 1))
            .build()

        val outcome = NetworkConfig.executeRequest(impatient, request)

        assertTrue(outcome is NetworkOutcome.Failure)
        val sample = awaitSample(1).single()
        assertEquals(NetworkTrafficOutcome.IO_FAILURE, sample.outcome)
        assertNull(sample.statusCode)
        assertEquals(0L, sample.encodedBodyBytes)
        assertEquals(0L, sample.decodedBodyBytes)
    }

    @Test
    fun `a client derived with newBuilder keeps the instrumentation`() = runBlocking {
        // The app never calls the shared client directly for quotes: it uses per-profile clients built with
        // `sharedClient.newBuilder()`. If those lost the listener or the interceptor, most real traffic would
        // be invisible, so the inheritance is pinned here rather than assumed.
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"a\":1}"))
        val derived = NetworkConfig.sharedClient.newBuilder()
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(server.url("/v1/markets")).build()

        val outcome = NetworkConfig.executeRequest(derived, request)

        assertTrue(outcome is NetworkOutcome.Success)
        val sample = awaitSample(1).single()
        assertEquals(7L, sample.encodedBodyBytes)
        assertEquals(7L, sample.decodedBodyBytes)
    }

    @Test
    fun `a cancelled call is reported as cancelled, with only the bytes it actually read`() = runBlocking {
        server.enqueue(MockResponse().setBody("slow body").setBodyDelay(5, TimeUnit.SECONDS))

        val result = withTimeoutOrNull(400L) {
            NetworkConfig.executeGetWithRetry(
                url = server.url("/v1/markets").toString(),
                maxAttempts = 1
            )
        }

        assertNull("the caller gave up before the body arrived", result)
        val sample = awaitSample(1).single()
        assertEquals(NetworkTrafficOutcome.CANCELLED, sample.outcome)
        assertEquals(0L, sample.decodedBodyBytes)
        assertEquals(0L, sample.encodedBodyBytes)
    }

    // ------------------------------------------------------------------ queue time is not network time

    @Test
    fun `a completed call reports the time it spent executing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok").setBodyDelay(150, TimeUnit.MILLISECONDS))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1
        )

        assertTrue(outcome is NetworkOutcome.Success)
        val sample = awaitSample(1).single()
        assertTrue(
            "a call that waited 150 ms for its body reported ${sample.durationMillis} ms",
            sample.durationMillis >= 120L
        )
    }

    @Test
    fun `a call that waited in the dispatcher does not report its queue time`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("first").setBodyDelay(600, TimeUnit.MILLISECONDS))
        server.enqueue(MockResponse().setResponseCode(200).setBody("second"))

        // One call at a time: the second request cannot start until the first body has been consumed.
        val serial = okhttp3.Dispatcher().apply {
            maxRequests = 1
            maxRequestsPerHost = 1
        }
        val serialClient = NetworkConfig.sharedClient.newBuilder().dispatcher(serial).build()

        val first = async(Dispatchers.IO) {
            NetworkConfig.executeGetWithRetry(
                client = serialClient,
                url = server.url("/one").toString(),
                maxAttempts = 1
            )
        }
        // Give the first call the dispatcher's only slot before the second one is even created.
        delay(200)

        val secondStartedAt = System.nanoTime()
        val second = NetworkConfig.executeGetWithRetry(
            client = serialClient,
            url = server.url("/two").toString(),
            maxAttempts = 1
        )
        val secondWallMillis = (System.nanoTime() - secondStartedAt) / 1_000_000L

        assertTrue(first.await() is NetworkOutcome.Success)
        assertTrue(second is NetworkOutcome.Success)
        val measured = awaitSample(2)
        val firstSample = measured.single { it.route == "/one" }
        val secondSample = measured.single { it.route == "/two" }

        assertTrue(
            "the first call really waited on its body, but reported ${firstSample.durationMillis} ms",
            firstSample.durationMillis >= 500L
        )
        assertTrue("the second call really was queued (${secondWallMillis} ms wall)", secondWallMillis >= 350L)
        // The old clock started in the listener's constructor, i.e. before the dispatcher queue, so it would
        // have reported (at least) the whole wait. 200 ms is far above this request's real cost and far below
        // the wait, so the two implementations cannot both pass.
        assertTrue(
            "queue time is not network time: ${secondSample.durationMillis} ms reported of " +
                "$secondWallMillis ms wall",
            secondSample.durationMillis <= 200L
        )
    }

    @Test
    // `: Unit` is explicit because the body's last expression is the busy call's result, and JUnit refuses a
    // test method that is inferred to return anything but void.
    fun `a call cancelled before it ever ran reports zero execution time`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("busy").setBodyDelay(1_200, TimeUnit.MILLISECONDS))
        // Only one slot, held by the busy call, so the second one is cancelled while still in the queue.
        val serial = okhttp3.Dispatcher().apply {
            maxRequests = 1
            maxRequestsPerHost = 1
        }
        val serialClient = NetworkConfig.sharedClient.newBuilder().dispatcher(serial).build()

        val busy = async(Dispatchers.IO) {
            NetworkConfig.executeGetWithRetry(
                client = serialClient,
                url = server.url("/busy").toString(),
                maxAttempts = 1
            )
        }
        delay(200)
        val queued = withTimeoutOrNull(150L) {
            NetworkConfig.executeGetWithRetry(
                client = serialClient,
                url = server.url("/queued").toString(),
                maxAttempts = 1
            )
        }

        assertNull("the caller gave up while the call was still queued", queued)
        val queuedSample = awaitSample(2).single { it.route == "/queued" }
        assertEquals(NetworkTrafficOutcome.CANCELLED, queuedSample.outcome)
        assertEquals("a call that never ran spent no network time", 0L, queuedSample.durationMillis)

        busy.await()
    }

    // ------------------------------------------------------------------ one call, one sample

    @Test
    fun `two concurrent identical GETs are coalesced into one network call and one sample`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("{\"ok\":true}")
                .setBodyDelay(300, TimeUnit.MILLISECONDS)
        )
        val url = server.url("/v1/markets").toString()

        val first = async(Dispatchers.IO) {
            NetworkConfig.executeGetWithRetry(url = url, maxAttempts = 1)
        }
        delay(80)
        val second = async(Dispatchers.IO) {
            NetworkConfig.executeGetWithRetry(url = url, maxAttempts = 1)
        }
        awaitAll(first, second)

        assertEquals("single-flight: one trip to the server", 1, server.requestCount)
        assertEquals("and therefore one measured call", 1, awaitSample(1).size)
    }

    // ------------------------------------------------------------------ attribution and privacy

    @Test
    fun `a tagged request is attributed to its provider, an untagged one by host`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1,
            providerId = ProviderHealth.WALLEX
        )
        NetworkConfig.executeGetWithRetry(
            url = server.url("/anything").toString(),
            maxAttempts = 1
        )

        val measured = awaitSample(2)
        assertEquals(ProviderHealth.WALLEX, measured.first().providerId)
        // The test server's host is not a known provider, so it must land in the catch-all bucket
        // instead of being folded into someone else's numbers.
        assertEquals(ProviderAttribution.OTHER, measured.last().providerId)
    }

    @Test
    fun `the recorded route never carries the query string`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/udf/history?symbol=BTCTMN&resolution=60&from=1&to=2&probe=ZZPROBE").toString(),
            maxAttempts = 1
        )

        val sample = awaitSample(1).single()
        assertEquals("/v1/udf/history", sample.route)
        // Rendered as a data class, so this covers every field: the query string must appear in none of them.
        val rendered = sample.toString()
        assertTrue("a query parameter name leaked: $rendered", "symbol" !in rendered)
        assertTrue("a query parameter name leaked: $rendered", "resolution" !in rendered)
        assertTrue("a query parameter value leaked: $rendered", "ZZPROBE" !in rendered)
    }

    // ------------------------------------------------------------------ best effort

    @Test
    fun `a sink that throws cannot change the response the caller receives`() = runBlocking {
        NetworkTrafficRecorder.install(TrafficEventSink { throw IllegalStateException("sink is broken") })
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"price\":42}"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1
        )

        if (outcome !is NetworkOutcome.Success) throw AssertionError("expected a success, got $outcome")
        assertEquals("{\"price\":42}", outcome.data)
    }

    @Test
    fun `with no sink installed nothing is measured`() = runBlocking {
        NetworkTrafficRecorder.uninstall()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1
        )

        assertTrue(outcome is NetworkOutcome.Success)
        assertEquals(1, server.requestCount)
        assertTrue("the shipped default measures nothing", samples.isEmpty())
    }

    // ------------------------------------------------------------------ attribution table

    @Test
    fun `the attribution table maps only what it can prove and never guesses`() {
        assertEquals(
            ProviderHealth.WALLEX,
            ProviderAttribution.providerFor("api.wallex.ir", "/v1/markets")
        )
        assertEquals(
            ProviderHealth.BITPIN,
            ProviderAttribution.providerFor("api.bitpin.ir", "/api/v1/mkt/tickers/")
        )
        assertEquals(
            ProviderHealth.NOBITEX,
            ProviderAttribution.providerFor("apiv2.nobitex.ir", "/market/stats")
        )
        assertEquals(
            ProviderAttribution.LIVE_CONFIG,
            ProviderAttribution.providerFor("cdn.jsdelivr.net", "/gh/owner/repo@main/chand-live-config.json")
        )
        assertEquals(
            ProviderAttribution.FX_CROSS_RATES,
            ProviderAttribution.providerFor("cdn.jsdelivr.net", "/npm/@scope/pkg@date/v1/currencies/usd.min.json")
        )
        assertEquals(
            ProviderAttribution.FX_CROSS_RATES,
            ProviderAttribution.providerFor("2026-12-06.rates.pages.dev", "/v1/currencies/usd.min.json")
        )
        assertEquals(
            ProviderAttribution.UPDATER,
            ProviderAttribution.providerFor("api.github.com", "/repos/owner/repo/releases/latest")
        )
        assertEquals(
            ProviderAttribution.UPDATER_DOWNLOAD,
            ProviderAttribution.providerFor(
                "github.com",
                "/owner/repo/releases/download/v1.4.2/Nerkhnama-arm64-v8a-release.apk"
            )
        )
        assertEquals(
            "an unknown host is never attributed to a provider",
            ProviderAttribution.OTHER,
            ProviderAttribution.providerFor("example.invalid", "/v1/markets")
        )

        val url = "https://anything.example/v1/markets?token=secret".toHttpUrl()
        assertEquals("/v1/markets", ProviderAttribution.routeOf(url))
        assertEquals("anything.example", ProviderAttribution.hostOf(url))
        val catchAll = ProviderAttribution.OTHER
        assertTrue(
            "the catch-all bucket is not one of the provider ids",
            catchAll != ProviderHealth.WALLEX &&
                catchAll != ProviderHealth.BITPIN &&
                catchAll != ProviderHealth.NOBITEX
        )
    }

    // ------------------------------------------------------------------ helpers

    private fun gzipOf(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    /**
     * Waits for [count] samples. The event listener reports a call when OkHttp finishes it, which for a
     * cancellation happens on OkHttp's own thread just after the caller has given up - so a test that
     * asserted immediately would be racing the listener, not testing it.
     */
    private fun awaitSample(count: Int): List<NetworkTrafficSample> {
        val deadline = System.currentTimeMillis() + 5_000L
        while (samples.size < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }
        val snapshot = synchronized(samples) { samples.toList() }
        assertEquals("expected $count measured call(s), got ${snapshot.size}", count, snapshot.size)
        return snapshot
    }
}

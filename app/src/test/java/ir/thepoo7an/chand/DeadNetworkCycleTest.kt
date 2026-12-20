package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.NetworkDownException
import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import java.net.UnknownHostException
import java.util.Collections
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "The connection is down, not these providers": a cycle that has already lost several providers to DNS does
 * not spend an attempt ladder on the next one.
 *
 * Why this exists at all, from the 65-hour 1.7.1 report (951 calls): 117 failures ended in 10 ms or less with
 * no status code, and 86 retries were spent on them. In four of the six affected minutes **no host succeeded
 * at all**, and in four minutes all three exchanges failed at once. A widget cycle in that state fired three
 * attempts per provider against a resolver that was not answering - dozens of requests that could not succeed.
 *
 * What this test pins:
 * - the threshold is three *different* providers failing at DNS, never one;
 * - a skip is not a network call: nothing reaches the server, and a [TrafficCounter.NETWORK_DOWN_SKIPPED] event
 *   records it, so a report can count the skips;
 * - a skip is not the provider's fault: no strike, no cooldown, no `lastFailureAtMillis`;
 * - the verdict dies with the cycle, so a manual refresh (which begins a new cycle) always really tries;
 * - one success in the cycle is enough to keep asking everybody.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class DeadNetworkCycleTest {

    @get:Rule
    val server = MockWebServer()

    private val counters = Collections.synchronizedList(mutableListOf<TrafficEvent.Counter>())

    @Before
    fun installRecorder() {
        counters.clear()
        NetworkTrafficRecorder.install(
            TrafficEventSink { event -> (event as? TrafficEvent.Counter)?.let { counters.add(it) } }
        )
    }

    @After
    fun removeRecorder() {
        NetworkTrafficRecorder.uninstall()
        counters.clear()
    }

    /**
     * A loopback port that was bound and then released, so connecting to it is refused instantly and locally.
     * The failure is a real `ConnectException` from the socket layer, not a mock or a fake DNS name.
     */
    private fun closedLocalPort(): Int = java.net.ServerSocket(0).use { it.localPort }

    /** A host that cannot resolve, so the failure is a real [UnknownHostException] and not a mock. */
    private fun unresolvable(index: Int) = "https://host-$index.invalid/v1/markets"

    /**
     * Fails [count] different providers at DNS inside one cycle. `.invalid` is reserved by RFC 2606, so the
     * resolver answers immediately and no test ever reaches the network.
     */
    private suspend fun loseProvidersToDns(registry: ProviderHealthRegistry, count: Int) {
        val providers = listOf(
            ProviderHealth.WALLEX,
            ProviderHealth.BITPIN,
            ProviderHealth.NOBITEX,
            ProviderHealth.TGJU
        )
        for (index in 0 until count) {
            val outcome = NetworkConfig.executeGetWithRetry(
                url = unresolvable(index),
                maxAttempts = 2,
                providerId = providers[index],
                health = registry
            )
            assertTrue("provider ${providers[index]} should have failed", outcome is NetworkOutcome.Failure)
            assertTrue(
                "the failure must look like DNS for this test to mean anything",
                (outcome as NetworkOutcome.Failure).cause is UnknownHostException
            )
        }
    }

    @Test
    fun `three DNS failures in one cycle make the next provider a skip instead of an attempt`() = runBlocking {
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        loseProvidersToDns(registry, 3)
        assertTrue("three different providers failed at DNS", registry.isNetworkDownThisCycle())

        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val skipped = NetworkConfig.executeGetWithRetry(
            url = server.url("/market/stats?srcCurrency=btc&dstCurrency=rls").toString(),
            maxAttempts = 1,
            providerId = ProviderHealth.TGJU,
            health = registry
        )

        assertTrue(skipped is NetworkOutcome.Failure)
        assertTrue((skipped as NetworkOutcome.Failure).cause is NetworkDownException)
        assertEquals("a skip is not a request", 0, server.requestCount)
        assertEquals(
            "and it is on the ledger, so a report can count it",
            1,
            counters.count { it.counter == TrafficCounter.NETWORK_DOWN_SKIPPED }
        )

        // Not the provider's fault: no strike, no window, and no failure timestamp to explain in the UI.
        val record = registry.record(ProviderHealth.TGJU)
        assertNull("a skipped provider keeps no failure", record.lastFailureKind)
        assertEquals(0L, record.lastFailureAtMillis)
        assertEquals(0, record.consecutiveUnreachable)
        assertEquals(0L, record.cooldownUntilMillis)
    }

    @Test
    fun `three refused sockets arm the same verdict as three DNS failures`() = runBlocking {
        // The 1.7.2 gap: a network that still answers DNS and then resets or refuses every connection (a
        // captive portal, a broken VPN, an operator-side RST) failed every provider and was still reported as
        // "the exchanges did not answer", because only UnknownHostException was counted.
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        val port = closedLocalPort()
        for (providerId in listOf(ProviderHealth.WALLEX, ProviderHealth.BITPIN, ProviderHealth.NOBITEX)) {
            val outcome = NetworkConfig.executeGetWithRetry(
                url = "http://127.0.0.1:$port/v1/markets",
                maxAttempts = 2,
                providerId = providerId,
                health = registry
            )
            assertTrue("a refused socket must fail ($providerId)", outcome is NetworkOutcome.Failure)
            assertTrue(
                "and it must look like the connection, not the provider ($providerId)",
                ProviderHealthRegistry.isConnectionLevelFailure((outcome as NetworkOutcome.Failure).cause)
            )
        }
        assertTrue("nothing succeeded and three providers were refused", registry.isNetworkDownThisCycle())

        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val skipped = NetworkConfig.executeGetWithRetry(
            url = server.url("/market/stats").toString(),
            maxAttempts = 1,
            providerId = ProviderHealth.TGJU,
            health = registry
        )

        assertTrue(skipped is NetworkOutcome.Failure)
        assertTrue((skipped as NetworkOutcome.Failure).cause is NetworkDownException)
        assertEquals("a skip is not a request", 0, server.requestCount)
    }

    @Test
    fun `two failing providers are not enough to stop asking the others`() = runBlocking {
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        loseProvidersToDns(registry, 2)

        assertFalse("two is an outage, three is a pattern", registry.isNetworkDownThisCycle())

        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/market/stats").toString(),
            maxAttempts = 1,
            providerId = ProviderHealth.NOBITEX,
            health = registry
        )

        assertTrue("the third provider is still really tried", outcome is NetworkOutcome.Success)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `one success in the cycle keeps the connection healthy`() = runBlocking {
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        loseProvidersToDns(registry, 3)
        assertTrue(registry.isNetworkDownThisCycle())

        // A provider answered after those failures: the connection works, so nothing is skipped any more.
        registry.recordSuccess(ProviderHealth.WALLEX)
        assertFalse(registry.isNetworkDownThisCycle())
    }

    @Test
    fun `the verdict dies with the cycle, so a new refresh really tries`() = runBlocking {
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        loseProvidersToDns(registry, 3)
        assertTrue(registry.isNetworkDownThisCycle())

        // What a manual refresh does before it contacts anybody.
        registry.beginCycle()
        assertFalse("a new cycle starts from zero", registry.isNetworkDownThisCycle())

        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        val outcome = NetworkConfig.executeGetWithRetry(
            url = server.url("/v1/markets").toString(),
            maxAttempts = 1,
            providerId = ProviderHealth.WALLEX,
            health = registry
        )

        assertTrue("the user's refresh is never suppressed", outcome is NetworkOutcome.Success)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a request with no provider id is never skipped, even when the cycle looks dead`() = runBlocking {
        // The gate is `providerId != null && health != null`. The live-config fetch and the release lookup pass
        // neither: a dead-looking provider cycle must never stop the app from applying its own configuration.
        val registry = ProviderHealthRegistry()
        registry.beginCycle()
        loseProvidersToDns(registry, 3)
        assertTrue(registry.isNetworkDownThisCycle())

        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"live\":true}"))
        val liveConfig = NetworkConfig.executeGetWithRetry(
            url = server.url("/chand-live-config.json").toString(),
            maxAttempts = 1
        )

        assertTrue("the live config is still fetched", liveConfig is NetworkOutcome.Success)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a skip is not a provider failure in the health vocabulary`() {
        assertEquals(
            "a skip says nothing about the provider",
            ProviderFailureKind.UNKNOWN,
            ProviderCooldownPolicy.kindForThrowable(NetworkDownException(ProviderHealth.WALLEX, "https://x.invalid/"))
        )
        assertEquals(
            "and it opens no window",
            0L,
            ProviderCooldownPolicy.cooldownMillisFor(ProviderFailureKind.UNKNOWN)
        )
    }
}

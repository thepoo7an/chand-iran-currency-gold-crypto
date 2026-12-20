package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.ProviderSuppressedException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Resilience contract for a provider outage.
 *
 * The rules this file pins down:
 * - 403/451 are explicit refusals: one request, then the provider is left alone for [MAX_COOLDOWN_MILLIS]
 *   and never probed again by background cycles until the window expires;
 * - 5xx and timeouts keep the existing bounded retry and do **not** cool the provider down;
 * - a user-initiated refresh may bypass a cooldown exactly once, and a second refusal re-arms the window;
 * - a failed or unusable response records a reason (never a zero price), and a success clears the cooldown.
 */
class ProviderHealthTest {

    private companion object {
        const val URL_403 = "https://blocked.provider.test/quotes"
        const val URL_451 = "https://legal.provider.test/quotes"
        const val URL_500 = "https://broken.provider.test/quotes"
        const val URL_TIMEOUT = "https://slow.provider.test/quotes"
        const val URL_DNS = "https://missing.provider.test/quotes"
        const val URL_OK = "https://healthy.provider.test/quotes"
        const val URL_MANUAL = "https://refusing.provider.test/quotes"
        const val URL_EXPIRY = "https://expiring.provider.test/quotes"
    }

    private val start = 1_700_000_000_000L
    private var now = start
    private val registry = ProviderHealthRegistry(clock = { now })
    private val provider = "TestProvider"

    private fun client(
        code: Int = 200,
        body: String = """{"status":"ok"}""",
        counter: AtomicInteger? = null,
        failure: Throwable? = null
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                counter?.incrementAndGet()
                if (failure != null) throw failure
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("test")
                    .body(body.toResponseBody(null))
                    .build()
            }
        )
        .build()

    private suspend fun call(
        url: String,
        http: OkHttpClient,
        attempts: Int = 1
    ): NetworkOutcome<String> = NetworkConfig.executeGetWithRetry(
        client = http,
        url = url,
        maxAttempts = attempts,
        baseDelayMillis = 0L,
        providerId = provider,
        health = registry
    )

    @Test
    fun `403 blocks the provider for thirty minutes and is never retried within the cycle`() = runBlocking {
        val requests = AtomicInteger()
        val outcome = call(URL_403, client(code = 403, counter = requests))

        assertTrue(outcome is NetworkOutcome.HttpError)
        assertEquals("an explicit refusal must not be retried", 1, requests.get())
        assertEquals(ProviderFailureKind.BLOCKED, registry.record(provider).lastFailureKind)
        assertEquals(
            start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )
        assertEquals(30L * 60L * 1000L, ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS)
    }

    @Test
    fun `451 is treated exactly like 403`() = runBlocking {
        val requests = AtomicInteger()
        call(URL_451, client(code = 451, counter = requests))

        assertEquals(1, requests.get())
        assertEquals(ProviderFailureKind.BLOCKED, registry.record(provider).lastFailureKind)
        assertTrue(registry.isCoolingDown(provider, now))
    }

    @Test
    fun `a cooling provider is not contacted at all`() = runBlocking {
        val requests = AtomicInteger()
        call(URL_403, client(code = 403, counter = requests))
        val afterBlock = requests.get()

        now += 60_000L
        val outcome = call(URL_403, client(code = 403, counter = requests))

        assertEquals("the second cycle must not touch the network", afterBlock, requests.get())
        assertTrue(outcome is NetworkOutcome.Failure)
        assertTrue(
            "the skip is reported as a suppression, not as a new network error",
            (outcome as NetworkOutcome.Failure).cause is ProviderSuppressedException
        )
        assertEquals(
            "a suppressed request must not extend the cooldown",
            start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )
    }

    @Test
    fun `the cooldown expires after thirty minutes and the provider is probed again`() = runBlocking {
        val requests = AtomicInteger()
        call(URL_EXPIRY, client(code = 403, counter = requests))

        now = start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS + 1L
        val outcome = call(URL_EXPIRY, client(code = 200, counter = requests))

        assertTrue(outcome is NetworkOutcome.Success)
        assertEquals(2, requests.get())
        assertEquals(
            "a probe alone proves nothing about the payload",
            start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )

        registry.recordParsedPayload(provider, """{"price":"1"}""", usable = true)
        assertEquals("a usable payload clears the cooldown", 0L, registry.cooldownUntilMillis(provider))
        assertEquals(now, registry.lastSuccessAtMillis(provider))
    }

    @Test
    fun `5xx keeps the bounded retry and does not cool the provider down`() = runBlocking {
        val requests = AtomicInteger()
        val outcome = call(URL_500, client(code = 500, counter = requests), attempts = 2)

        assertTrue(outcome is NetworkOutcome.HttpError)
        assertEquals("two attempts, then give up", 2, requests.get())
        assertEquals(ProviderFailureKind.HTTP_5XX, registry.record(provider).lastFailureKind)
        assertFalse(registry.isCoolingDown(provider, now))
    }

    @Test
    fun `a timeout is recorded as TIMEOUT without a cooldown`() = runBlocking {
        val outcome = call(URL_TIMEOUT, client(failure = SocketTimeoutException("read timed out")))

        assertTrue(outcome is NetworkOutcome.Failure)
        assertEquals(ProviderFailureKind.TIMEOUT, registry.record(provider).lastFailureKind)
        assertFalse(registry.isCoolingDown(provider, now))
    }

    @Test
    fun `a DNS failure is UNREACHABLE per request and only the cycle can call it OFFLINE`() = runBlocking {
        registry.beginCycle()
        call(URL_DNS, client(failure = UnknownHostException("api.example.test")))

        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record(provider).lastFailureKind)
        assertFalse(registry.isCoolingDown(provider, now))
    }

    @Test
    fun `a TLS handshake failure and a connection reset are UNREACHABLE, not OFFLINE`() = runBlocking {
        registry.beginCycle()
        call(URL_DNS, client(failure = javax.net.ssl.SSLHandshakeException("unexpected end of stream")))
        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record(provider).lastFailureKind)

        call(URL_DNS, client(failure = java.net.SocketException("Connection reset")))
        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record(provider).lastFailureKind)
    }

    @Test
    fun `a connect timeout is UNREACHABLE while a read timeout stays TIMEOUT`() {
        assertEquals(
            ProviderFailureKind.UNREACHABLE,
            ProviderCooldownPolicy.kindForThrowable(
                SocketTimeoutException("failed to connect to api.example.test/1.2.3.4:443")
            )
        )
        assertEquals(
            ProviderFailureKind.TIMEOUT,
            ProviderCooldownPolicy.kindForThrowable(SocketTimeoutException("read timed out"))
        )
    }

    /** One refresh cycle in which [provider] could not be reached; the device itself stays online. */
    private fun unreachableCycle(deviceOnline: Boolean = true) {
        registry.beginCycle()
        registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)
        registry.finishCycle(deviceOnline = deviceOnline)
    }

    @Test
    fun `three consecutive unreachable cycles cost a short window, and a success resets the strikes`() {
        repeat(ProviderCooldownPolicy.UNREACHABLE_STRIKES_BEFORE_COOLDOWN - 1) { strike ->
            now += 60_000L
            unreachableCycle()
            assertFalse(
                "strike ${strike + 1} must not cool the provider down",
                registry.isCoolingDown(provider, now)
            )
        }

        now += 60_000L
        unreachableCycle()

        assertEquals(
            "the third strike is a short window, never the block window",
            now + ProviderCooldownPolicy.UNREACHABLE_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )
        assertTrue(registry.cooldownUntilMillis(provider) < now + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS)
        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record(provider).cooldownReason)

        registry.recordParsedPayload(provider, """{"price":"1"}""", usable = true)
        assertEquals(0, registry.record(provider).consecutiveUnreachable)
        assertFalse(registry.isCoolingDown(provider, now))
    }

    @Test
    fun `several unreachable requests inside one cycle are a single strike`() {
        registry.beginCycle()
        // Quotes, history and one order book per symbol: many requests, one lost cycle.
        repeat(ProviderCooldownPolicy.UNREACHABLE_STRIKES_BEFORE_COOLDOWN + 2) {
            registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)
        }

        assertEquals(1, registry.record(provider).consecutiveUnreachable)
        assertFalse(
            "one bad cycle must never open the window on its own",
            registry.isCoolingDown(provider, now)
        )
        registry.finishCycle(deviceOnline = true)
        assertEquals(1, registry.record(provider).consecutiveUnreachable)
    }

    @Test
    fun `an offline cycle relabels UNREACHABLE as OFFLINE and clears its strikes and short window`() {
        repeat(ProviderCooldownPolicy.UNREACHABLE_STRIKES_BEFORE_COOLDOWN - 1) { unreachableCycle() }
        registry.beginCycle()
        registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)
        assertTrue(registry.isCoolingDown(provider, now))

        registry.finishCycle(deviceOnline = false)

        assertEquals(ProviderFailureKind.OFFLINE, registry.record(provider).lastFailureKind)
        assertEquals(0, registry.record(provider).consecutiveUnreachable)
        assertFalse(
            "a window opened by the user's own connection must not sideline the provider",
            registry.isCoolingDown(provider, now)
        )
    }

    @Test
    fun `an offline cycle never touches a block window`() {
        registry.beginCycle()
        registry.recordFailure(provider, ProviderFailureKind.BLOCKED, now)
        registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)

        registry.finishCycle(deviceOnline = false)

        assertEquals(
            "a 403 stays a 403 even if the connection dies in the same cycle",
            now + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )
        assertEquals(
            "the window keeps saying why it was opened",
            ProviderFailureKind.BLOCKED,
            registry.record(provider).cooldownReason
        )
    }

    @Test
    fun `every provider failing at connection level with nothing succeeding means the cycle is OFFLINE`() {
        registry.beginCycle()
        registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)
        registry.recordConnectionFailure(provider)
        registry.recordFailure("Second", ProviderFailureKind.UNREACHABLE, now)
        registry.recordConnectionFailure("Second")

        registry.finishCycle(deviceOnline = true)

        assertEquals(ProviderFailureKind.OFFLINE, registry.record(provider).lastFailureKind)
        assertEquals(ProviderFailureKind.OFFLINE, registry.record("Second").lastFailureKind)
    }

    @Test
    fun `a failure that says nothing about the connection keeps the cycle UNREACHABLE`() {
        registry.beginCycle()
        registry.recordFailure(provider, ProviderFailureKind.UNREACHABLE, now)
        registry.recordConnectionFailure(provider)
        // "Second" failed for a reason that is not evidence about the connection (a bare IOException), so the
        // cycle must not be relabelled OFFLINE - the network cannot be accused on that basis.
        registry.recordFailure("Second", ProviderFailureKind.UNREACHABLE, now)

        registry.finishCycle(deviceOnline = true)

        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record(provider).lastFailureKind)
        assertEquals(ProviderFailureKind.UNREACHABLE, registry.record("Second").lastFailureKind)
    }

    @Test
    fun `a reset or a TLS failure is evidence about the connection, a timeout is not`() {
        // What a real broken connection looks like when DNS still answers: RST, refused, TLS reset.
        assertTrue(ProviderHealthRegistry.isConnectionLevelFailure(UnknownHostException("no host")))
        assertTrue(ProviderHealthRegistry.isConnectionLevelFailure(ConnectException("refused")))
        assertTrue(ProviderHealthRegistry.isConnectionLevelFailure(SocketException("Connection reset")))
        assertTrue(ProviderHealthRegistry.isConnectionLevelFailure(SSLHandshakeException("handshake")))
        // A slow provider and a filtered foreign host both look like a timeout, so it proves nothing about the
        // user's network - and declaring the network dead there would be a lie the UI repeats.
        assertFalse(ProviderHealthRegistry.isConnectionLevelFailure(SocketTimeoutException("read timed out")))
        assertFalse(ProviderHealthRegistry.isConnectionLevelFailure(java.io.IOException("unknown")))
    }

    @Test
    fun `a cycle that lost every provider to resets or TLS is OFFLINE, not the providers' fault`() {
        registry.beginCycle()
        for (id in listOf(provider, "Second", "Third")) {
            registry.recordFailure(id, ProviderFailureKind.UNREACHABLE, now)
            registry.recordConnectionFailure(id)
        }

        registry.finishCycle(deviceOnline = true)

        for (id in listOf(provider, "Second", "Third")) {
            assertEquals(
                "a reset is the connection, not the provider",
                ProviderFailureKind.OFFLINE,
                registry.record(id).lastFailureKind
            )
        }
    }

    @Test
    fun `a manual refresh bypasses the cooldown once and a second refusal re-arms it`() = runBlocking {
        val requests = AtomicInteger()
        call(URL_MANUAL, client(code = 403, counter = requests))
        assertEquals(1, requests.get())

        now += 5 * 60_000L
        assertTrue(registry.grantManualAttempts(now))
        val second = call(URL_MANUAL, client(code = 403, counter = requests))

        assertEquals("the bypass must actually hit the network", 2, requests.get())
        assertTrue(second is NetworkOutcome.HttpError)
        assertEquals(
            "a failed override restarts the window from now",
            now + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            registry.cooldownUntilMillis(provider)
        )

        // The bypass was consumed: the next cycle is skipped again.
        now += 1_000L
        call(URL_MANUAL, client(code = 403, counter = requests))
        assertEquals(2, requests.get())
    }

    @Test
    fun `manual refresh grants are rate limited so refresh spam cannot flood a blocked provider`() {
        registry.recordFailure(provider, ProviderFailureKind.BLOCKED, now)

        assertTrue(registry.grantManualAttempts(now))
        assertFalse(
            "a second grant inside the same minute is refused",
            registry.grantManualAttempts(now + 59_000L)
        )
        assertTrue(
            "after the floor, a new grant is allowed",
            registry.grantManualAttempts(now + ProviderCooldownPolicy.MANUAL_OVERRIDE_MIN_INTERVAL_MILLIS)
        )
    }

    @Test
    fun `an HTTP 200 on its own is not a successful fetch`() = runBlocking {
        val outcome = call(URL_OK, client(code = 200))

        assertTrue(outcome is NetworkOutcome.Success)
        assertEquals(
            "only a parsed, usable payload may claim a success",
            0L,
            registry.lastSuccessAtMillis(provider)
        )
        assertNull("a 200 records no failure", registry.record(provider).lastFailureKind)
    }

    @Test
    fun `a 200 that carries a block page never looks like a successful fetch`() = runBlocking {
        val blockPage = "<!DOCTYPE html><html><body>Access denied</body></html>"
        val outcome = call(URL_OK, client(code = 200, body = blockPage))
        assertTrue(outcome is NetworkOutcome.Success)

        registry.recordParsedPayload(provider, blockPage, usable = false)

        assertEquals(0L, registry.lastSuccessAtMillis(provider))
        assertEquals(ProviderFailureKind.MALFORMED, registry.record(provider).lastFailureKind)
    }

    @Test
    fun `only a usable payload clears a cooldown`() {
        registry.recordFailure(provider, ProviderFailureKind.BLOCKED, now)
        assertTrue(registry.isCoolingDown(provider, now))

        now += 60_000L
        registry.recordParsedPayload(provider, "<html>blocked</html>", usable = false)
        assertTrue(
            "an unusable payload must not lift a cooldown",
            registry.isCoolingDown(provider, now)
        )
        assertEquals(0L, registry.lastSuccessAtMillis(provider))

        now += 60_000L
        registry.recordParsedPayload(provider, """{"price":"1"}""", usable = true)
        assertFalse(registry.isCoolingDown(provider, now))
        assertEquals(now, registry.lastSuccessAtMillis(provider))
    }

    @Test
    fun `a payload without a usable price is recorded as malformed or empty, never as a price`() {
        registry.recordUnusablePayload(ProviderHealth.BITPIN, "<html>403 Forbidden</html>")
        assertEquals(
            ProviderFailureKind.MALFORMED,
            registry.record(ProviderHealth.BITPIN).lastFailureKind
        )
        assertEquals(
            "a payload that is not a quote must not cool the provider down",
            0L,
            registry.cooldownUntilMillis(ProviderHealth.BITPIN)
        )

        registry.recordUnusablePayload(ProviderHealth.NOBITEX, "   ")
        assertEquals(
            ProviderFailureKind.EMPTY,
            registry.record(ProviderHealth.NOBITEX).lastFailureKind
        )
    }

    @Test
    fun `restore keeps a newer in-memory success instead of resurrecting an older refusal`() {
        registry.recordSuccess(provider, start + 5_000L)
        val stored = ProviderHealthRecord(
            providerId = provider,
            lastFailureAtMillis = start,
            lastFailureKind = ProviderFailureKind.BLOCKED,
            cooldownUntilMillis = start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS
        )

        registry.restore(listOf(stored))

        assertEquals(start + 5_000L, registry.lastSuccessAtMillis(provider))
        assertFalse(
            "a success recorded after the refusal has already proven the provider usable",
            registry.isCoolingDown(provider, start + 10_000L)
        )
        assertEquals(0L, registry.cooldownUntilMillis(provider))
    }

    @Test
    fun `restore adopts a refusal that is newer than the in-memory success`() {
        registry.recordSuccess(provider, start)
        val stored = ProviderHealthRecord(
            providerId = provider,
            lastFailureAtMillis = start + 5_000L,
            lastFailureKind = ProviderFailureKind.BLOCKED,
            cooldownUntilMillis = start + 5_000L + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS
        )

        registry.restore(listOf(stored))

        assertTrue(registry.isCoolingDown(provider, start + 6_000L))
        assertEquals(start, registry.lastSuccessAtMillis(provider))
        assertEquals(ProviderFailureKind.BLOCKED, registry.record(provider).lastFailureKind)
    }

    @Test
    fun `an unspent manual grant is dropped when the cycle ends`() {
        registry.recordFailure(provider, ProviderFailureKind.BLOCKED, now)
        assertTrue(registry.grantManualAttempts(now))
        assertTrue("the grant is spendable inside the cycle", registry.takeManualAttempt(provider))

        assertTrue(registry.grantManualAttempts(now + 60_000L))
        registry.clearManualAttempts()

        assertFalse(
            "a background cycle must never spend a bypass the user did not ask for",
            registry.takeManualAttempt(provider)
        )
    }

    @Test
    fun `the health snapshot survives a round trip and keeps cooldown and last success`() {
        registry.recordSuccess(provider, start - 10_000L)
        registry.recordFailure(provider, ProviderFailureKind.BLOCKED, start)

        val restored = ProviderHealthRegistry(clock = { now })
        restored.restore(registry.snapshot())

        val record = restored.record(provider)
        assertNotNull(record.lastFailureKind)
        assertEquals(ProviderFailureKind.BLOCKED, record.lastFailureKind)
        assertEquals(start - 10_000L, record.lastSuccessAtMillis)
        assertEquals(start + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, restored.cooldownUntilMillis(provider))
        assertTrue(restored.isCoolingDown(provider, now))
    }

    @Test
    fun `an HTTP refusal is classified without inventing a cooldown for other codes`() {
        assertEquals(
            ProviderFailureKind.BLOCKED,
            ProviderCooldownPolicy.kindForHttpCode(403)
        )
        assertEquals(
            ProviderFailureKind.BLOCKED,
            ProviderCooldownPolicy.kindForHttpCode(451)
        )
        assertEquals(
            ProviderFailureKind.HTTP_5XX,
            ProviderCooldownPolicy.kindForHttpCode(503)
        )
        assertEquals(
            ProviderFailureKind.UNKNOWN,
            ProviderCooldownPolicy.kindForHttpCode(404)
        )
        assertEquals(
            0L,
            ProviderCooldownPolicy.cooldownMillisFor(ProviderFailureKind.HTTP_5XX)
        )
        assertEquals(
            ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS,
            ProviderCooldownPolicy.cooldownMillisFor(ProviderFailureKind.BLOCKED)
        )
    }
}

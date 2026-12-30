package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.CloudflareChallenge
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.ProviderCooldownPolicy
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.network.ProviderHealthRegistry
import ir.thepoo7an.chand.network.asyncWithinBudget
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Focused tests for the provider-health fixes: blank 200 → EMPTY, 429 → RATE_LIMITED with `Retry-After`,
 * live-budget cancellation → TIMEOUT, and Cloudflare challenges served with 200 → BLOCKED.
 */
class ProviderHealthFixesTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    // ------------------------------------------------------------ Retry-After parsing

    @Test
    fun `Retry-After delta-seconds is parsed`() {
        assertEquals(120_000L, ProviderCooldownPolicy.parseRetryAfterMillis("120", now))
        assertEquals(30_000L, ProviderCooldownPolicy.parseRetryAfterMillis("  30 ", now))
        assertEquals(0L, ProviderCooldownPolicy.parseRetryAfterMillis("0", now))
    }

    @Test
    fun `Retry-After HTTP-date is parsed in all three RFC 9110 forms`() {
        // Wed, 21 Oct 2015 07:28:00 GMT
        val date = 1_445_412_480_000L
        val reference = date - 90_000L
        assertEquals(90_000L, ProviderCooldownPolicy.parseRetryAfterMillis("Wed, 21 Oct 2015 07:28:00 GMT", reference))
        assertEquals(90_000L, ProviderCooldownPolicy.parseRetryAfterMillis("Wednesday, 21-Oct-15 07:28:00 GMT", reference))
        assertEquals(90_000L, ProviderCooldownPolicy.parseRetryAfterMillis("Wed Oct 21 07:28:00 2015", reference))
    }

    @Test
    fun `absent or unparseable Retry-After is null`() {
        listOf(null, "", "   ", "soon", "-5", "1.5", "Wed, 99 Foo 2015 07:28:00 GMT").forEach { raw ->
            assertNull("<$raw>", ProviderCooldownPolicy.parseRetryAfterMillis(raw, now))
        }
    }

    @Test
    fun `the rate-limit cooldown is clamped to one minute and thirty minutes, five minutes by default`() {
        val min = ProviderCooldownPolicy.RATE_LIMIT_MIN_COOLDOWN_MILLIS
        val max = ProviderCooldownPolicy.RATE_LIMIT_MAX_COOLDOWN_MILLIS
        val default = ProviderCooldownPolicy.RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS
        assertEquals(60_000L, min)
        assertEquals(30L * minute, max)
        assertEquals(5L * minute, default)

        assertEquals(120_000L, ProviderCooldownPolicy.rateLimitCooldownMillis("120", now))
        assertEquals(min, ProviderCooldownPolicy.rateLimitCooldownMillis("0", now))
        assertEquals(min, ProviderCooldownPolicy.rateLimitCooldownMillis("1", now))
        assertEquals(max, ProviderCooldownPolicy.rateLimitCooldownMillis("7200", now))
        assertEquals(max, ProviderCooldownPolicy.rateLimitCooldownMillis("99999999999999999999999", now))
        assertEquals(default, ProviderCooldownPolicy.rateLimitCooldownMillis(null, now))
        assertEquals(default, ProviderCooldownPolicy.rateLimitCooldownMillis("later", now))

        val date = 1_445_412_480_000L
        // A date in the past still costs the minimum, a date far ahead the maximum.
        assertEquals(min, ProviderCooldownPolicy.rateLimitCooldownMillis("Wed, 21 Oct 2015 07:28:00 GMT", date + minute))
        assertEquals(max, ProviderCooldownPolicy.rateLimitCooldownMillis("Wed, 21 Oct 2015 07:28:00 GMT", date - 3_600_000L))
        assertEquals(
            10L * minute,
            ProviderCooldownPolicy.rateLimitCooldownMillis("Wed, 21 Oct 2015 07:28:00 GMT", date - 10L * minute)
        )
    }

    // ------------------------------------------------------------ classification and registry

    @Test
    fun `status codes map to the new kinds`() {
        assertEquals(ProviderFailureKind.RATE_LIMITED, ProviderCooldownPolicy.kindForHttpCode(429))
        assertEquals(ProviderFailureKind.EMPTY, ProviderCooldownPolicy.kindForHttpCode(200))
        assertEquals(ProviderFailureKind.EMPTY, ProviderCooldownPolicy.kindForHttpCode(204))
        assertEquals(ProviderFailureKind.UNKNOWN, ProviderCooldownPolicy.kindForHttpCode(404))
        assertFalse("429 is not retried within the call", NetworkConfig.isRetryableHttpCode(429))
        assertEquals(0L, ProviderCooldownPolicy.cooldownMillisFor(ProviderFailureKind.EMPTY))
        assertEquals(0L, ProviderCooldownPolicy.cooldownMillisFor(ProviderFailureKind.TIMEOUT))
    }

    @Test
    fun `a 429 opens its Retry-After window and a manual refresh buys one attempt per minute`() {
        var clock = now
        val registry = ProviderHealthRegistry(clock = { clock })
        registry.recordFailure("P", ProviderFailureKind.UNREACHABLE)
        registry.recordRateLimited("P", "180")

        val record = registry.record("P")
        assertEquals(ProviderFailureKind.RATE_LIMITED, record.lastFailureKind)
        assertEquals(ProviderFailureKind.RATE_LIMITED, record.cooldownReason)
        assertEquals(now + 180_000L, record.cooldownUntilMillis)
        assertEquals(0, record.consecutiveUnreachable)
        assertTrue(registry.isCoolingDown("P"))

        assertTrue(registry.grantManualAttempts())
        assertTrue(registry.takeManualAttempt("P"))
        assertFalse("single use", registry.takeManualAttempt("P"))
        clock += 30_000L
        assertFalse("no second grant within a minute", registry.grantManualAttempts())

        // The offline verdict of a cycle never lifts a rate-limit window.
        registry.finishCycle(deviceOnline = false)
        assertEquals(now + 180_000L, registry.cooldownUntilMillis("P"))

        clock = now + 181_000L
        assertFalse(registry.isCoolingDown("P"))
    }

    @Test
    fun `a sources-sheet label exists for RATE_LIMITED in both languages`() {
        assertEquals("محدودیت تعداد درخواست (HTTP 429)", FaStrings.outageReason(ProviderFailureKind.RATE_LIMITED))
        assertEquals("Rate limited (HTTP 429)", EnStrings.outageReason(ProviderFailureKind.RATE_LIMITED))
    }

    // ------------------------------------------------------------ persistence back-compat

    /** The same configuration the preferences store decodes provider health with. */
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `health persisted by an older build still decodes`() {
        val old = """[{"providerId":"Nobitex","lastSuccessAtMillis":5,"lastFailureAtMillis":9,""" +
            """"lastFailureKind":"BLOCKED","cooldownUntilMillis":100,"cooldownReason":"BLOCKED"},""" +
            """{"providerId":"Wallex","lastFailureKind":"UNKNOWN"},{"providerId":"Bitpin"}]"""

        val decoded = json.decodeFromString<List<ProviderHealthRecord>>(old)

        assertEquals(3, decoded.size)
        assertEquals(ProviderFailureKind.BLOCKED, decoded[0].lastFailureKind)
        assertEquals(100L, decoded[0].cooldownUntilMillis)
        assertEquals(ProviderFailureKind.BLOCKED, decoded[0].cooldownReason)
        assertEquals(ProviderFailureKind.UNKNOWN, decoded[1].lastFailureKind)
        assertNull(decoded[2].lastFailureKind)
        assertNull(decoded[2].cooldownReason)
    }

    @Test
    fun `RATE_LIMITED round-trips by name, the same encoding older builds used`() {
        val record = ProviderHealthRecord(
            providerId = "Binance",
            lastFailureAtMillis = 7L,
            lastFailureKind = ProviderFailureKind.RATE_LIMITED,
            cooldownUntilMillis = 99L,
            cooldownReason = ProviderFailureKind.RATE_LIMITED
        )
        val encoded = json.encodeToString(listOf(record))

        assertTrue(encoded, encoded.contains(""""lastFailureKind":"RATE_LIMITED""""))
        assertEquals(listOf(record), json.decodeFromString<List<ProviderHealthRecord>>(encoded))

        val blocked = json.encodeToString(record.copy(lastFailureKind = ProviderFailureKind.BLOCKED, cooldownReason = null))
        assertTrue(blocked, blocked.contains(""""lastFailureKind":"BLOCKED""""))
    }

    @Test
    fun `an unknown kind name decodes as UNKNOWN instead of dropping every record`() {
        val future = """[{"providerId":"Nobitex","lastFailureAtMillis":9,"lastFailureKind":"SOMETHING_NEWER",""" +
            """"cooldownUntilMillis":100,"cooldownReason":"SOMETHING_NEWER"},{"providerId":"Wallex","lastFailureKind":"TIMEOUT"}]"""

        val decoded = json.decodeFromString<List<ProviderHealthRecord>>(future)

        assertEquals(2, decoded.size)
        assertEquals(ProviderFailureKind.UNKNOWN, decoded[0].lastFailureKind)
        assertEquals(ProviderFailureKind.UNKNOWN, decoded[0].cooldownReason)
        assertEquals("the cooldown survives", 100L, decoded[0].cooldownUntilMillis)
        assertEquals(ProviderFailureKind.TIMEOUT, decoded[1].lastFailureKind)
    }

    // ------------------------------------------------------------ live-budget cancellation

    private val release = CountDownLatch(1)

    @After
    fun releaseHangingRequests() {
        release.countDown()
    }

    private fun hangingClient(requests: AtomicInteger): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor {
            requests.incrementAndGet()
            release.await(30, TimeUnit.SECONDS)
            throw IOException("released by the test")
        })
        .build()

    @Test
    fun `a request the live budget cancels is recorded as TIMEOUT without a strike`() = runBlocking {
        val registry = ProviderHealthRegistry(clock = { now })
        val requests = AtomicInteger(0)
        registry.beginCycle()
        registry.recordFailure("P", ProviderFailureKind.UNREACHABLE)
        assertEquals(1, registry.record("P").consecutiveUnreachable)

        withContext(Dispatchers.Default) {
            val call = asyncWithinBudget {
                NetworkConfig.executeGetWithRetry(
                    client = hangingClient(requests),
                    url = "https://example.invalid/budget-timeout",
                    providerId = "P",
                    health = registry
                )
            }
            // Bounded: if the request never reaches the client, fail with a timeout instead of hanging the worker.
            withTimeout(5_000L) { while (requests.get() == 0) delay(10L) }
            call.cancelForBudget()
            call.deferred.join()
            assertTrue(call.deferred.isCancelled)
        }

        val record = registry.record("P")
        assertEquals(ProviderFailureKind.TIMEOUT, record.lastFailureKind)
        assertEquals("TIMEOUT semantics: not a strike", 0, record.consecutiveUnreachable)
        assertEquals(0L, record.cooldownUntilMillis)
        assertNull(record.cooldownReason)
    }

    @Test
    fun `a request cancelled for any other reason records nothing`() = runBlocking {
        val registry = ProviderHealthRegistry(clock = { now })
        val requests = AtomicInteger(0)

        withContext(Dispatchers.Default) {
            // Same budgeted source, but cancelled by its scope (the screen went away), not by the budget.
            val call = asyncWithinBudget {
                NetworkConfig.executeGetWithRetry(
                    client = hangingClient(requests),
                    url = "https://example.invalid/scope-cancel",
                    providerId = "P",
                    health = registry
                )
            }
            // Bounded: if the request never reaches the client, fail with a timeout instead of hanging the worker.
            withTimeout(5_000L) { while (requests.get() == 0) delay(10L) }
            call.deferred.cancel()
            call.deferred.join()

            // And a caller's own timeout, outside any live refresh.
            val outcome: NetworkOutcome<String>? = withTimeoutOrNull(200L) {
                NetworkConfig.executeGetWithRetry(
                    client = hangingClient(requests),
                    url = "https://example.invalid/caller-timeout",
                    providerId = "P",
                    health = registry
                )
            }
            assertNull(outcome)
        }

        assertEquals(ProviderHealthRecord(providerId = "P"), registry.record("P"))
    }

    // ------------------------------------------------------------ Cloudflare challenge on 200

    private val challengeHtml =
        "<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title>" +
            "<meta http-equiv=\"refresh\" content=\"390\"></head><body><div id=\"challenge-body-text\"></div>" +
            "<script>(function(){window._cf_chl_opt={cvId: '3',cType: 'managed'};" +
            "var a=document.createElement('script');a.src='/cdn-cgi/challenge-platform/h/g/orchestrate/chl_page/v1';" +
            "})();</script></body></html>"

    @Test
    fun `Cloudflare challenges are recognised`() {
        // Cloudflare's explicit header is enough on its own.
        assertTrue(CloudflareChallenge.isChallenge("challenge", "application/json", null, "{}"))
        assertTrue(CloudflareChallenge.isChallenge(" Challenge ", null, null, null))
        // Challenge-platform markers in an HTML body.
        assertTrue(CloudflareChallenge.isChallenge(null, "text/html; charset=UTF-8", "cloudflare", challengeHtml))
        assertTrue(CloudflareChallenge.isChallenge(null, null, null, challengeHtml))
        assertTrue(CloudflareChallenge.isChallenge(null, "text/html", null, "<div class=\"cf-browser-verification\"></div>"))
        // The interstitial title together with an explicit Cloudflare signal.
        assertTrue(
            CloudflareChallenge.isChallenge(
                null,
                "text/html",
                null,
                "<html><head><title>Just a moment...</title></head><body>Performance &amp; security by Cloudflare</body></html>"
            )
        )
        assertTrue(
            CloudflareChallenge.isChallenge(null, "text/html", "cloudflare", "<html><title>Just a moment...</title></html>")
        )
    }

    @Test
    fun `ordinary malformed or HTML payloads are not challenges`() {
        assertFalse(CloudflareChallenge.isChallenge(null, null, null, null))
        assertFalse(CloudflareChallenge.isChallenge(null, "application/json", null, "{\"price\":1}"))
        assertFalse(CloudflareChallenge.isChallenge(null, "application/json", null, "{\"result\": {\"markets\": {"))
        assertFalse(CloudflareChallenge.isChallenge(null, null, null, "not json at all"))
        assertFalse(CloudflareChallenge.isChallenge(null, "text/html", null, "<html><body>502 Bad Gateway</body></html>"))
        // A JSON payload that merely mentions a marker is not HTML.
        assertFalse(
            CloudflareChallenge.isChallenge(null, "application/json", null, "{\"note\":\"challenge-platform cf-chl-x\"}")
        )
        // A bare "Just a moment..." page with no Cloudflare signal is left alone (conservative).
        assertFalse(CloudflareChallenge.isChallenge(null, "text/html", null, "<html><title>Just a moment...</title></html>"))
        // Behind Cloudflare is not the same as challenged.
        assertFalse(CloudflareChallenge.isChallenge(null, "text/html", "cloudflare", "<html><body>Welcome</body></html>"))
        assertFalse(CloudflareChallenge.isChallenge("bypass", "text/html", "cloudflare", "<html>ok</html>"))
    }

    @Test
    fun `a 200 challenge is a blocked refusal and a blank 200 is EMPTY in the tracked pipeline`() = runBlocking {
        val registry = ProviderHealthRegistry(clock = { now })
        val attempts = AtomicInteger(0)
        fun client(code: Int, body: String, vararg headers: Pair<String, String>): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                attempts.incrementAndGet()
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody(null))
                headers.forEach { (k, v) -> builder.header(k, v) }
                builder.build()
            })
            .build()

        val challenged = NetworkConfig.executeGetWithRetry(
            client = client(200, challengeHtml, "Content-Type" to "text/html"),
            url = "https://example.invalid/cf",
            providerId = "CF",
            health = registry
        )
        assertTrue(challenged is NetworkOutcome.HttpError && challenged.cloudflareChallenge)
        assertEquals(1, attempts.get())
        assertEquals(ProviderFailureKind.BLOCKED, registry.record("CF").lastFailureKind)
        assertEquals(now + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS, registry.cooldownUntilMillis("CF"))

        val blank = NetworkConfig.executeGetWithRetry(
            client = client(200, "  "),
            url = "https://example.invalid/blank",
            providerId = "E",
            health = registry
        )
        assertTrue(blank is NetworkOutcome.HttpError)
        assertEquals(ProviderFailureKind.EMPTY, registry.record("E").lastFailureKind)
        assertEquals(0L, registry.cooldownUntilMillis("E"))

        val limited = NetworkConfig.executeGetWithRetry(
            client = client(429, "", "Retry-After" to "240"),
            url = "https://example.invalid/limited",
            providerId = "R",
            health = registry
        )
        assertEquals("240", (limited as NetworkOutcome.HttpError).retryAfter)
        assertEquals(ProviderFailureKind.RATE_LIMITED, registry.record("R").lastFailureKind)
        assertEquals(now + 240_000L, registry.cooldownUntilMillis("R"))
    }
}

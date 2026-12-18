package ir.thepoo7an.chand.network.traffic

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.Response

/**
 * The encoded half of the measurement: what OkHttp itself saw while the call was on the wire.
 *
 * One [EventListener] instance is created per call by OkHttp, so per-call state can live in plain fields;
 * the listener hands the finished call to [CallTrafficState], which joins it with the decoded count and
 * emits exactly one sample (see [CallTrafficState] for why the two halves cannot report separately).
 *
 * Why [NetworkTrafficSample.encodedBodyBytes] is "encoded" and not "network usage" - verified against the
 * OkHttp 4.10.0 source this project compiles against, and pinned by a test:
 * - `EventListener.responseBodyEnd(call, byteCount)` is fired by `Exchange.ResponseBodySource`, whose
 *   `read()` counts bytes returned by the **connection's** body source.
 * - `BridgeInterceptor` is *inside* that source and is what removes `Content-Encoding: gzip`
 *   (`GzipSource(responseBody.source())`), so the counted bytes are the compressed body the server sent.
 * - Nothing counts TLS records, TCP/IP headers, retransmissions, the handshake or DNS, and OkHttp has no
 *   visibility of them at all. That is why this number must never be called, or compared with, the
 *   device's Data usage figure.
 *
 * Redirects: `RetryAndFollowUpInterceptor` re-runs the network interceptors for each leg of the same
 * call, so `requestHeadersStart` fires once per leg. The count of legs minus one is
 * [NetworkTrafficSample.redirectHops]; the body bytes of every leg are summed into one sample, and the
 * call is reported once - no leg is a separate sample, so nothing is counted twice.
 *
 * Retries are the opposite case on purpose: an `executeGetWithRetry` attempt is its own `Call`, so a retry
 * produces its own sample with `attempt = 2`. The traffic really happened twice; collapsing it would
 * under-report the network and make a flaky provider look cheap.
 */
internal class TrafficEventListenerFactory : EventListener.Factory {
    override fun create(call: Call): EventListener = TrafficCallListener()
}

/**
 * One call's bookkeeping. Fields are atomic/volatile because OkHttp documents that `canceled` may fire on
 * another thread, concurrently with any other event.
 */
private class TrafficCallListener : EventListener() {

    private val startedAtEpochMillis = System.currentTimeMillis()
    /** Execution time only: armed by the first network event, never by the constructor (see [CallTiming]). */
    private val timing = CallTiming()
    private val encodedBytes = AtomicLong(0L)
    private val requestLegs = AtomicInteger(0)
    private val reported = AtomicBoolean(false)

    /** Set in [callStart]; the same object the interceptor counts decoded bytes into. */
    @Volatile
    private var state: CallTrafficState = CallTrafficState()

    @Volatile
    private var statusCode: Int? = null

    @Volatile
    private var cancelled = false

    override fun callStart(call: Call) {
        // Deliberately no timing here. OkHttp 4.10 fires `callStart` in `RealCall.enqueue`, *before*
        // `Dispatcher.enqueue`, so a call can wait in `readyAsyncCalls` after this event; arming the clock here
        // would count that wait as network time (see [CallTiming]).
        // Adopt the registry's state when the interceptor already created one, so both halves count into and
        // read from the same object.
        state = TrafficCallRegistry.stateFor(call) ?: state
    }

    // The six events that can be the *first* proof that this call is really running. At least one of them
    // always fires before anything reaches the wire; a call that waited in the queue fires none of them until
    // its turn comes. Every one of them only arms an idempotent clock.

    override fun proxySelectStart(call: Call, url: HttpUrl) {
        timing.markNetworkStart()
    }

    override fun dnsStart(call: Call, domainName: String) {
        timing.markNetworkStart()
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        timing.markNetworkStart()
    }

    override fun secureConnectStart(call: Call) {
        timing.markNetworkStart()
    }

    override fun connectionAcquired(call: Call, connection: Connection) {
        // A pooled connection skips DNS and connect entirely; this is then the first event of the call.
        timing.markNetworkStart()
    }

    override fun requestHeadersStart(call: Call) {
        timing.markNetworkStart()
        // Once per redirect leg of this call (OkHttp re-runs the network interceptors for each leg).
        requestLegs.incrementAndGet()
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        // The last leg wins: a followed redirect reports its final status here.
        statusCode = response.code
        // From here on "no body" and "an unread body" are different answers.
        state.onResponseArrived()
    }

    override fun responseBodyEnd(call: Call, byteCount: Long) {
        if (byteCount > 0L) encodedBytes.addAndGet(byteCount)
    }

    override fun canceled(call: Call) {
        // Documented as best-effort and possibly concurrent with other events; may also arrive after
        // callEnd, which [report] ignores because it reports once.
        cancelled = true
    }

    override fun callEnd(call: Call) {
        report(call, failureOutcome = null, failure = null)
    }

    override fun callFailed(call: Call, ioe: IOException) {
        // `canceled` may fire on another thread, so the flag is a hint and `isCanceled` is the answer: a
        // cancelled call must be reported as cancelled, not as a mysterious IO failure.
        val wasCancelled = cancelled || call.isCanceled()
        report(
            call = call,
            failureOutcome = if (wasCancelled) NetworkTrafficOutcome.CANCELLED else NetworkTrafficOutcome.IO_FAILURE,
            // A cancelled call is not a diagnosis: the reason is the cancellation itself.
            failure = if (wasCancelled) null else ioe
        )
    }

    private fun report(
        call: Call,
        failureOutcome: NetworkTrafficOutcome?,
        failure: IOException?
    ) {
        if (!reported.compareAndSet(false, true)) return
        // Closes the clock before anything else can be slow, so the sample is about the call, not about
        // building the sample.
        timing.onFinished()
        try {
            if (!NetworkTrafficRecorder.isEnabled) return

            val request = call.request()
            val url = request.url
            val tags = request.tag(NetworkTrafficTags::class.java)
            val host = ProviderAttribution.hostOf(url)
            val route = ProviderAttribution.routeOf(url)
            val code = statusCode
            // 3xx counts as success: a redirect leg is not an error and a 304 is a valid answer.
            val outcome = failureOutcome ?: NetworkTrafficOutcome.forStatus(code)

            state.onCallFinished(
                NetworkTrafficSample(
                    providerId = tags?.providerId ?: ProviderAttribution.providerFor(host, route),
                    host = host,
                    route = route,
                    method = request.method,
                    statusCode = code,
                    // A request we build carries its origin in the tag; one we do not build (the Retrofit
                    // release lookup) is identified by host and path instead of being guessed.
                    origin = tags?.origin ?: ProviderAttribution.originFor(host, route),
                    operationId = tags?.operationId,
                    attempt = tags?.attempt ?: 1,
                    redirectHops = (requestLegs.get() - 1).coerceAtLeast(0),
                    encodedBodyBytes = encodedBytes.get(),
                    // Filled in by CallTrafficState once the body is finished: at this instant OkHttp has not
                    // returned the last chunk to the application yet.
                    decodedBodyBytes = 0L,
                    durationMillis = timing.durationMillis(),
                    outcome = outcome,
                    startedAtEpochMillis = startedAtEpochMillis,
                    failureReason = NetworkFailureReason.classify(failure),
                    failureClass = NetworkFailureReason.classNameOf(failure)
                )
            )
        } catch (_: Throwable) {
            // Best-effort: a measurement failure is not a network failure.
        } finally {
            TrafficCallRegistry.unregister(call)
        }
    }
}

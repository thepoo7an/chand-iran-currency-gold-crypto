package ir.thepoo7an.chand.network.traffic

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Response

/**
 * The encoded half of the measurement: what OkHttp itself saw while the call was on the wire.
 *
 * One [EventListener] instance is created per call by OkHttp, so per-call state can live in plain fields;
 * the listener reports exactly one [NetworkTrafficSample] when the call ends.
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

    internal companion object {
        val debugStarts = java.util.concurrent.atomic.AtomicInteger()
        val debugCallEnds = java.util.concurrent.atomic.AtomicInteger()
        val debugMissingState = java.util.concurrent.atomic.AtomicInteger()
        val debugLastReportState = java.util.concurrent.atomic.AtomicInteger()
        val debugReportDecoded = java.util.concurrent.atomic.AtomicLong()
    }
}

/**
 * One call's bookkeeping. Fields are atomic/volatile because OkHttp documents that `canceled` may fire on
 * another thread, concurrently with any other event.
 */
private class TrafficCallListener : EventListener() {

    private val startedAtEpochMillis = System.currentTimeMillis()
    private val startedNanos = System.nanoTime()
    private val encodedBytes = AtomicLong(0L)
    private val requestLegs = AtomicInteger(0)
    private val decodedState = CallTrafficState()
    private val reported = AtomicBoolean(false)

    @Volatile
    private var statusCode: Int? = null

    @Volatile
    private var cancelled = false

    override fun callStart(call: Call) {
        TrafficEventListenerFactory.debugStarts.incrementAndGet()
        TrafficCallRegistry.register(call, decodedState)
    }

    override fun requestHeadersStart(call: Call) {
        // Once per redirect leg of this call (OkHttp re-runs the network interceptors for each leg).
        requestLegs.incrementAndGet()
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        // The last leg wins: a followed redirect reports its final status here.
        statusCode = response.code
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
        report(call, failureOutcome = null)
    }

    override fun callFailed(call: Call, ioe: IOException) {
        // `canceled` may fire on another thread, so the flag is a hint and `isCanceled` is the answer: a
        // cancelled call must be reported as cancelled, not as a mysterious IO failure.
        val wasCancelled = cancelled || call.isCanceled()
        report(
            call = call,
            failureOutcome = if (wasCancelled) NetworkTrafficOutcome.CANCELLED else NetworkTrafficOutcome.IO_FAILURE
        )
    }

    private fun report(call: Call, failureOutcome: NetworkTrafficOutcome?) {
        if (!reported.compareAndSet(false, true)) return
        TrafficEventListenerFactory.debugCallEnds.incrementAndGet()
        // Read the shared state before dropping the entry: whichever half created it holds the counts.
        val registered = TrafficCallRegistry.stateOf(call)
        if (registered == null) TrafficEventListenerFactory.debugMissingState.incrementAndGet()
        val state = registered ?: decodedState
        TrafficEventListenerFactory.debugLastReportState.set(System.identityHashCode(state))
        TrafficEventListenerFactory.debugReportDecoded.set(state.decodedBodyBytes)
        try {
            if (!NetworkTrafficRecorder.isEnabled) return

            val request = call.request()
            val url = request.url
            val tags = request.tag(NetworkTrafficTags::class.java)
            val host = ProviderAttribution.hostOf(url)
            val route = ProviderAttribution.routeOf(url)
            val code = statusCode
            val outcome = failureOutcome
                ?: if (code != null && code in 200..299) {
                    NetworkTrafficOutcome.SUCCESS
                } else {
                    NetworkTrafficOutcome.HTTP_ERROR
                }

            NetworkTrafficRecorder.record(
                NetworkTrafficSample(
                    providerId = tags?.providerId ?: ProviderAttribution.providerFor(host, route),
                    host = host,
                    route = route,
                    method = request.method,
                    statusCode = code,
                    attempt = tags?.attempt ?: 1,
                    redirectHops = (requestLegs.get() - 1).coerceAtLeast(0),
                    encodedBodyBytes = encodedBytes.get(),
                    decodedBodyBytes = state.decodedBodyBytes,
                    durationMillis = (System.nanoTime() - startedNanos) / 1_000_000L,
                    outcome = outcome,
                    startedAtEpochMillis = startedAtEpochMillis
                )
            )
        } catch (_: Throwable) {
            // Best-effort: a measurement failure is not a network failure.
        } finally {
            TrafficCallRegistry.unregister(call)
        }
    }
}

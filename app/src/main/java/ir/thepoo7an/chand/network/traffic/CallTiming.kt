package ir.thepoo7an.chand.network.traffic

/**
 * When one call started **touching the network**, and how long it then took.
 *
 * The ledger used to start this clock in the event listener's **constructor**. OkHttp builds a listener inside
 * `newCall(request)`, i.e. before the call is handed to the dispatcher, so a call that waited behind others
 * reported that wait as network time. It was visible in a 65-hour field report: five `CANCELLED` records showed
 * 16.6-22.1 s on profiles whose call timeout is 12-15 s, which is only possible if the number includes time the
 * network never saw.
 *
 * The obvious repair - "start at `callStart`" - is **measured, not assumed**, and it is wrong for OkHttp 4.10:
 * `RealCall.enqueue` calls `callStart()` *before* `Dispatcher.enqueue`, and `Dispatcher.promoteAndExecute` may
 * leave that call in `readyAsyncCalls` behind the `maxRequests`/`maxRequestsPerHost` limits. So `callStart`
 * means "accepted for execution", not "running now", and arming there would have kept the queue time in the
 * number.
 *
 * The first event that proves the call is actually running is the first network-phase event OkHttp fires inside
 * `getResponseWithInterceptorChain`: `proxySelectStart`, `dnsStart`, `connectStart`, `secureConnectStart`,
 * `connectionAcquired` (a pooled connection) or `requestHeadersStart`. Whichever comes first wins, so DNS,
 * connection setup, TLS and the request write are all inside the measurement - they are time the network saw.
 *
 * Consequences, all three deliberate:
 * - a call that waited in the queue and **then** ran reports only what it ran;
 * - a call cancelled while still queued reports `0`, because it never reached the network (it fails inside
 *   `RetryAndFollowUpInterceptor` with "Canceled" and fires no network event at all);
 * - a response served from a local cache reports `0`, which is exactly right - it consumed no network. The
 *   app's shared client is built with `.cache(null)`, so this only concerns a client built elsewhere.
 *
 * `callFailed`/`callEnd` may arrive on a different thread from the network event, and `canceled` is documented
 * as possibly concurrent, so the two stamps are volatile and written once.
 */
internal class CallTiming(private val nanoClock: () -> Long = System::nanoTime) {

    @Volatile
    private var startedNanos = 0L

    @Volatile
    private var finishedNanos = 0L

    /**
     * Marks the moment the call first touched the network; the first of the six events wins and later ones are
     * free. Named after the phase, not after OkHttp's `callStart`, which fires at enqueue time.
     */
    fun markNetworkStart() {
        if (startedNanos == 0L) startedNanos = nanoClock()
    }

    /** Marks the moment the sample is closed; the first call wins. */
    fun onFinished() {
        if (finishedNanos == 0L) finishedNanos = nanoClock()
    }

    /** Time on the network in milliseconds: `0` when the call never reached it. Never negative. */
    fun durationMillis(): Long {
        val started = startedNanos
        if (started == 0L) return 0L
        val finished = finishedNanos.takeIf { it != 0L } ?: nanoClock()
        return (finished - started).coerceAtLeast(0L) / 1_000_000L
    }
}

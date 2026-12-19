package ir.thepoo7an.chand.network.traffic

/**
 * How one HTTP **call** ended, seen from the transport.
 *
 * "Call" is OkHttp's unit of work, not ours: one `executeGetWithRetry` attempt is one call, and a
 * redirect that OkHttp follows is still the same call (see [NetworkTrafficSample.redirectHops]). A
 * retry is a *new* call and therefore a *new* sample - retries really do consume traffic, so hiding them
 * behind one "request" would under-report the network and over-report success.
 */
enum class NetworkTrafficOutcome {
    /**
     * A 2xx response (a followed redirect counts here: the status is the final one), **and** a 3xx one.
     *
     * A redirect is not a failure: OkHttp follows it inside the same call, and the hardened updater transport
     * follows the 302 to the asset host itself. Recording that leg as `HTTP_ERROR` used to paint a working
     * download as an error and was the reason `redirectHops` read as zero everywhere. A 304 belongs here too:
     * "not modified" is a valid answer.
     */
    SUCCESS,

    /** A response arrived, but its status is neither 2xx nor 3xx. */
    HTTP_ERROR,

    /** No response: connection refused/reset, read timeout, TLS handshake failure, DNS failure… */
    IO_FAILURE,

    /** The caller cancelled the call (its coroutine was cancelled or the call was cancelled). */
    CANCELLED;

    companion object {
        /**
         * What a status code alone means, with no failure to override it.
         *
         * 2xx and 3xx are success — the same rule the listener applies — because a redirect leg is not an
         * error (the hardened updater transport follows it itself) and a 304 is a valid answer. Only 4xx and
         * 5xx are [HTTP_ERROR]. A call that ended with no status at all stays [HTTP_ERROR] so existing totals
         * do not move: it means "ended without an answer", which is what the report already counted.
         */
        fun forStatus(code: Int?): NetworkTrafficOutcome = when {
            code == null -> HTTP_ERROR
            code in 200..399 -> SUCCESS
            else -> HTTP_ERROR
        }
    }
}

/**
 * What happened to the response body, because "zero bytes" means four different things.
 *
 * A 404 whose body nobody read costs the server a body the app discarded; a 204 genuinely has nothing to
 * send. Reporting both as "0 bytes" would hide the first and credit the app for the second.
 */
enum class BodyReadState {
    /** No response arrived, or the response had no body object at all. */
    ABSENT,

    /** The body existed and was empty: the stream ended without a byte (204, `Content-Length: 0`). */
    EMPTY,

    /** Bytes may have arrived, but the application never read them - a discarded error body. */
    UNREAD,

    /** The application read the body (through the counting wrapper). */
    READ,

    /** A response arrived but the measurement could not wrap the body; its state is simply unknown. */
    UNKNOWN
}

/**
 * Per-call tags the transport reads back when it reports a call.
 *
 * They are attached to the [okhttp3.Request] before it is sent, because an [okhttp3.EventListener] and an
 * [okhttp3.Interceptor] both run on OkHttp's own threads and cannot see the caller's coroutine context.
 *
 * @param providerId one of the [ir.thepoo7an.chand.network.ProviderHealth] identifiers, or `null` for a
 *   request that is not a provider quote (the live config, the updater, a cross-rate mirror). A `null`
 *   value is not a hole: [ProviderAttribution] resolves those by host and path.
 * @param attempt 1 for the first attempt, 2 for the first retry, and so on (see
 *   [ir.thepoo7an.chand.network.NetworkConfig.executeGetWithRetry]).
 * @param origin who asked for this call, when the caller declared it (see [TrafficOrigin]).
 * @param operationId the logical operation this call belongs to, when it was started through
 *   [TrafficContext.withOperation].
 */
data class NetworkTrafficTags(
    val providerId: String?,
    val attempt: Int,
    val origin: TrafficOrigin? = null,
    val operationId: Long? = null
)

/**
 * What one HTTP call moved, measured as best the public OkHttp API allows.
 *
 * **Both byte counts are body bytes, and neither is "network usage".**
 *
 * - [encodedBodyBytes] is the count OkHttp reports for the response body it read off the connection
 *   (`EventListener.responseBodyEnd`). Because gzip removal happens *above* the exchange body source
 *   (`BridgeInterceptor`), this is the **compressed/encoded** body size when the server compressed the
 *   response - and it is not the number Android's Data usage screen shows: TLS record overhead, TCP/IP
 *   headers, retransmissions, the handshake and DNS are all outside it. It must never be presented as
 *   interface-level consumption or compared with `TrafficStats`.
 * - [decodedBodyBytes] is what the application actually read after decompression, counted by our own
 *   `ResponseBody` wrapper (see `DecodedBodyCountingInterceptor`).
 *
 * A call that failed before a response has `encodedBodyBytes = 0` and `decodedBodyBytes = 0`; [bodyState]
 * says whether that means "nothing arrived" or "a body arrived and was thrown away".
 */
data class NetworkTrafficSample(
    val providerId: String,
    val host: String,
    /** Path only: never the query string, which carries symbols, ranges and cache-busters. */
    val route: String,
    val method: String,
    val statusCode: Int?,
    /** 1-based attempt number inside one `executeGetWithRetry` (1 = no retry yet). */
    val attempt: Int,
    /**
     * How many redirect legs **this call** needed; 0 when the first response was the final one.
     *
     * In-call hops only: OkHttp follows a redirect inside the same call and re-runs the network interceptors,
     * which is what this counts. The updater deliberately does *not* let OkHttp follow (`followRedirects(false)`
     * plus a per-hop validation in `VerifiedHttpsTransport`), so one hop there is one call and this field stays
     * 0; those hops are counted as [TrafficCounter.UPDATE_REDIRECT_HOP] instead.
     */
    val redirectHops: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long,
    /**
     * How long the call spent **on the network**: from the first network-phase event OkHttp fired for it
     * (`proxySelectStart`, `dnsStart`, `connectStart`, `secureConnectStart`, `connectionAcquired` or
     * `requestHeadersStart`) to `callEnd`/`callFailed`.
     *
     * Excludes dispatcher queue time, and is `0` for a call that was cancelled before it ever reached the
     * network. Note that OkHttp's `callStart` is **not** the start: 4.10 fires it in `RealCall.enqueue`, before
     * the queue (see `CallTiming`). Records written before this correction may include queue time, so a value
     * larger than the profile's `callTimeout` is a sign of an old record, not of a missing timeout.
     */
    val durationMillis: Long,
    val outcome: NetworkTrafficOutcome,
    val startedAtEpochMillis: Long,
    /** Who asked for this call; `null` when nothing in scope declared an origin. */
    val origin: TrafficOrigin? = null,
    /** The logical operation this call was made for, when it had one. */
    val operationId: Long? = null,
    val bodyState: BodyReadState = BodyReadState.UNKNOWN,
    /** Why the call failed, in a family a reader can act on; [NetworkFailureReason.NONE] when it did not. */
    val failureReason: NetworkFailureReason = NetworkFailureReason.NONE,
    /** Simple name of the exception class, for the cases where the family is too coarse. Never its message. */
    val failureClass: String? = null
)

/** Totals over a list of samples; the shape a later stage will persist and show. */
data class NetworkTrafficSummary(
    val calls: Int,
    val failed: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long,
    val callsByProvider: Map<String, Int>,
    val callsByOrigin: Map<TrafficOrigin, Int>
)

/**
 * Sums samples without merging anything: every sample is one call, so the totals are exactly the network
 * work that happened. Retries are already separate samples and redirect legs are already inside their
 * call, which is why this function cannot double-count either.
 */
fun summarizeTraffic(samples: List<NetworkTrafficSample>): NetworkTrafficSummary {
    var failed = 0
    var encoded = 0L
    var decoded = 0L
    val byProvider = LinkedHashMap<String, Int>()
    val byOrigin = LinkedHashMap<TrafficOrigin, Int>()
    samples.forEach { sample ->
        if (sample.outcome != NetworkTrafficOutcome.SUCCESS) failed++
        encoded += sample.encodedBodyBytes
        decoded += sample.decodedBodyBytes
        byProvider[sample.providerId] = (byProvider[sample.providerId] ?: 0) + 1
        sample.origin?.let { origin -> byOrigin[origin] = (byOrigin[origin] ?: 0) + 1 }
    }
    return NetworkTrafficSummary(
        calls = samples.size,
        failed = failed,
        encodedBodyBytes = encoded,
        decodedBodyBytes = decoded,
        callsByProvider = byProvider,
        callsByOrigin = byOrigin
    )
}

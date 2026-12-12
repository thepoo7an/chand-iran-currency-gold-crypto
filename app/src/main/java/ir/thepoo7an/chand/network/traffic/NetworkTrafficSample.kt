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
    /** A 2xx response (a followed redirect counts here: the status is the final one). */
    SUCCESS,

    /** A response arrived, but its status is not 2xx. */
    HTTP_ERROR,

    /** No response: connection refused/reset, read timeout, TLS handshake failure, DNS failure… */
    IO_FAILURE,

    /** The caller cancelled the call (its coroutine was cancelled or the call was cancelled). */
    CANCELLED
}

/**
 * Per-call tags the transport reads back when it reports the call.
 *
 * They are attached to the [okhttp3.Request] before it is sent, because an [okhttp3.EventListener] and an
 * [okhttp3.Interceptor] both run on OkHttp's own threads and cannot see the caller's coroutine context.
 *
 * @param providerId one of the [ir.thepoo7an.chand.network.ProviderHealth] identifiers, or `null` for a
 *   request that is not a provider quote (the live config, the updater, a cross-rate mirror). A `null`
 *   value is not a hole: [ProviderAttribution] resolves those by host and path.
 * @param attempt 1 for the first attempt, 2 for the first retry, and so on (see
 *   [ir.thepoo7an.chand.network.NetworkConfig.executeGetWithRetry]).
 */
data class NetworkTrafficTags(val providerId: String?, val attempt: Int)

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
 * A call that failed before a response has `encodedBodyBytes = 0` and `decodedBodyBytes = 0`; that is a
 * measurement of "nothing arrived", not an error.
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
    /** How many redirect legs this call needed; 0 when the first response was the final one. */
    val redirectHops: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long,
    val durationMillis: Long,
    val outcome: NetworkTrafficOutcome,
    val startedAtEpochMillis: Long
)

/** Totals over a list of samples; the shape a later stage will persist and show. */
data class NetworkTrafficSummary(
    val calls: Int,
    val failed: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long,
    val callsByProvider: Map<String, Int>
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
    samples.forEach { sample ->
        if (sample.outcome != NetworkTrafficOutcome.SUCCESS) failed++
        encoded += sample.encodedBodyBytes
        decoded += sample.decodedBodyBytes
        byProvider[sample.providerId] = (byProvider[sample.providerId] ?: 0) + 1
    }
    return NetworkTrafficSummary(
        calls = samples.size,
        failed = failed,
        encodedBodyBytes = encoded,
        decodedBodyBytes = decoded,
        callsByProvider = byProvider
    )
}

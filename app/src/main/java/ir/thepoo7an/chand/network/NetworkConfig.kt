package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.network.traffic.DecodedBodyCountingInterceptor
import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.NetworkTrafficTags
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficEventListenerFactory
import ir.thepoo7an.chand.network.traffic.TrafficOperationElement
import ir.thepoo7an.chand.network.traffic.TrafficOriginElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class TomanRateBasis(
    val id: String,
    val labelEn: String,
    val labelFa: String
) {
    USDT_FREE_MARKET_MEDIAN(
        id = "free_market_usdt",
        labelEn = "Free Market (USDT 24/7)",
        labelFa = "تتر آزاد (۲۴ ساعته)"
    ),
    CACHED_USD_ANCHOR(
        id = "cached_usd_anchor",
        labelEn = "Global FX + Cached USD",
        labelFa = "ارز جهانی + دلار ذخیره‌شده"
    ),
    OFFLINE_REFERENCE(
        id = "offline_reference",
        labelEn = "Offline Reference",
        labelFa = "مرجع آفلاین"
    );

    companion object {
        fun localizeSummary(summary: String, isFa: Boolean): String {
            if (!isFa || summary.isBlank()) return summary
            var localized = summary
            entries.forEach { basis ->
                localized = localized.replace(basis.labelEn, basis.labelFa)
            }
            return localized
        }
    }
}

sealed interface NetworkOutcome<out T> {
    /**
     * @param receivedAtMillis when the answer was produced: the response's `Date` header minus its `Age`
     * (see [NetworkConfig.responseTimestampMillis]), else the local receive time; `0L` when unknown (a
     * value that did not come off the wire). Only providers whose payload has no observation time use it.
     */
    data class Success<T>(val data: T, val receivedAtMillis: Long = 0L) : NetworkOutcome<T>
    /**
     * A response that carried no usable payload.
     *
     * @param retryAfter the raw `Retry-After` header of a non-2xx answer (only a 429 uses it), or `null`
     * @param cloudflareChallenge a 2xx whose body is a Cloudflare challenge page instead of the payload
     * (see [CloudflareChallenge]); such a request was refused just like a 403 challenge
     */
    data class HttpError(
        val code: Int,
        val url: String,
        val retryAfter: String? = null,
        val cloudflareChallenge: Boolean = false
    ) : NetworkOutcome<Nothing>
    data class Failure(val cause: Throwable, val url: String) : NetworkOutcome<Nothing>
}

/**
 * Shared OkHttp client, endpoint-differentiated timeout profiles, non-blocking exponential
 * backoff retries, and single-flight GET request deduplication across all network services.
 */
object NetworkConfig {
    const val CONNECT_TIMEOUT_SEC = 8L
    const val READ_TIMEOUT_SEC = 10L
    const val WRITE_TIMEOUT_SEC = 10L
    const val CALL_TIMEOUT_SEC = 14L
    const val DEFAULT_MAX_ATTEMPTS = 2
    const val DEFAULT_RETRY_BASE_DELAY_MS = 250L
    const val DEFAULT_RETRY_MAX_DELAY_MS = 2_000L

    enum class RequestProfile(
        val connectTimeoutSec: Long,
        val readTimeoutSec: Long,
        val writeTimeoutSec: Long,
        val callTimeoutSec: Long,
        val defaultMaxAttempts: Int,
        val baseDelayMillis: Long,
        val maxDelayMillis: Long
    ) {
        /** Fast live quote/ticker endpoints: fail promptly so fallback sources take over cleanly. */
        FAST_QUOTE(
            connectTimeoutSec = 5L,
            readTimeoutSec = 6L,
            writeTimeoutSec = 6L,
            callTimeoutSec = 9L,
            defaultMaxAttempts = 2,
            baseDelayMillis = DEFAULT_RETRY_BASE_DELAY_MS,
            maxDelayMillis = DEFAULT_RETRY_MAX_DELAY_MS
        ),
        /** Multi-day historical tables, klines, and archive series: tolerate larger payloads. */
        HISTORY(
            connectTimeoutSec = 6L,
            readTimeoutSec = 10L,
            writeTimeoutSec = 8L,
            callTimeoutSec = 15L,
            defaultMaxAttempts = 3,
            baseDelayMillis = DEFAULT_RETRY_BASE_DELAY_MS,
            maxDelayMillis = DEFAULT_RETRY_MAX_DELAY_MS
        ),
        /** GitHub Releases metadata check for app updates. */
        UPDATE_CHECK(
            connectTimeoutSec = 6L,
            readTimeoutSec = 8L,
            writeTimeoutSec = 6L,
            callTimeoutSec = 12L,
            defaultMaxAttempts = 2,
            baseDelayMillis = DEFAULT_RETRY_BASE_DELAY_MS,
            maxDelayMillis = DEFAULT_RETRY_MAX_DELAY_MS
        )
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val inFlightGetDeduplicator = InFlightRequestDeduplicator<String, NetworkOutcome<String>>()

    /**
     * The validators of the payloads this process has already downloaded, so an unchanged table is answered
     * with a `304` instead of 370 KB again (see [ConditionalGetStore] and the `Wallex /v1/markets` row of the
     * 1.7.1 report). Process-wide on purpose: a refresh that runs while the last full payload is still fresh
     * is exactly the caller that can revalidate instead of re-downloading.
     */
    val conditionalGetStore: ConditionalGetStore = ConditionalGetStore()

    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(null)
            .retryOnConnectionFailure(true)
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            // Measurement only: reads back what the call moved. Inert unless a sink is installed, and
            // never allowed to alter a response (see NetworkTrafficRecorder).
            .eventListenerFactory(TrafficEventListenerFactory())
            // Shortens only foreign hosts' timeouts so a filtered host fails fast on an Iranian IP.
            .addInterceptor(IranFirstPolicy.foreignTimeoutInterceptor)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Cache-Control", "no-cache, no-store")
                    .header("Pragma", "no-cache")
                    .header("Accept", "application/json, text/plain, */*")
                    .header("User-Agent", USER_AGENT)
                    .build()
                chain.proceed(req)
            }
            // Counts the bytes the application reads after decompression; a pass-through otherwise.
            .addInterceptor(DecodedBodyCountingInterceptor())
            .build()
    }

    private val fastQuoteClient: OkHttpClient by lazy { buildProfileClient(sharedClient, RequestProfile.FAST_QUOTE) }
    private val historyClient: OkHttpClient by lazy { buildProfileClient(sharedClient, RequestProfile.HISTORY) }
    private val updateCheckClient: OkHttpClient by lazy { buildProfileClient(sharedClient, RequestProfile.UPDATE_CHECK) }

    private fun buildProfileClient(base: OkHttpClient, profile: RequestProfile): OkHttpClient =
        base.newBuilder()
            .connectTimeout(profile.connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(profile.readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(profile.writeTimeoutSec, TimeUnit.SECONDS)
            .callTimeout(profile.callTimeoutSec, TimeUnit.SECONDS)
            .build()

    fun clientFor(
        profile: RequestProfile,
        base: OkHttpClient = sharedClient
    ): OkHttpClient {
        if (base === sharedClient) {
            return when (profile) {
                RequestProfile.FAST_QUOTE -> fastQuoteClient
                RequestProfile.HISTORY -> historyClient
                RequestProfile.UPDATE_CHECK -> updateCheckClient
            }
        }
        return buildProfileClient(base, profile)
    }

    fun profileForUrl(url: String): RequestProfile {
        val lower = url.lowercase()
        return when {
            "api.github.com/repos/" in lower -> RequestProfile.UPDATE_CHECK
            "/udf/history" in lower || "/mkt/candles" in lower -> RequestProfile.HISTORY
            else -> RequestProfile.FAST_QUOTE
        }
    }

    /** Host of [url], or `""` when it does not parse. */
    internal fun hostOf(url: String): String = url.toHttpUrlOrNull()?.host.orEmpty()

    /** The status that answers "the payload you hold is still current"; no body, no bytes. */
    private const val HTTP_NOT_MODIFIED = 304

    /** Longest `Age` a cached answer may subtract; a larger value is treated as garbage. */
    private const val MAX_AGE_HEADER_SECONDS = 24L * 3600L

    /**
     * When a response was produced, for providers whose payload carries no observation time (Nobitex
     * `/market/stats`, Wallex `/v1/markets`): the `Date` header minus a CDN's `Age`, else the local receive
     * time. A payload's own timestamp always wins over this (the callers only fill a `0L`).
     */
    fun responseTimestampMillis(dateHeaderMillis: Long?, ageHeader: String?, localReceiveMillis: Long): Long {
        val date = dateHeaderMillis?.takeIf { it > 0L } ?: return localReceiveMillis
        val ageSeconds = ageHeader?.trim()?.toLongOrNull()?.takeIf { it in 0L..MAX_AGE_HEADER_SECONDS } ?: 0L
        return date - ageSeconds * 1000L
    }

    fun computeBackoffMillis(
        attemptNumber: Int,
        baseDelayMillis: Long = DEFAULT_RETRY_BASE_DELAY_MS,
        maxDelayMillis: Long = DEFAULT_RETRY_MAX_DELAY_MS
    ): Long {
        if (attemptNumber <= 0 || baseDelayMillis <= 0L) return 0L
        val exponent = (attemptNumber - 1).coerceAtMost(10)
        val raw = baseDelayMillis * (1L shl exponent)
        return raw.coerceAtMost(maxDelayMillis.coerceAtLeast(baseDelayMillis))
    }

    /**
     * The wait before a retry: [computeBackoffMillis] plus up to [BACKOFF_JITTER_FRACTION] of its own length.
     *
     * Why (65-hour 1.7.1 report): the ladder was 250/500/1000/2000 ms for every caller, so the requests a
     * single refresh fires in parallel - nine providers, plus the sparkline fan-out - retried in lockstep and
     * came back at the provider in one burst. The report has 117 failures that failed within 10 ms and 86 of
     * them burned a retry; three of those minutes had no host succeed at all. Spreading the ladder over
     * [base, base + 50%] keeps the same ceiling (a retry never waits longer than 1.5x what it used to) while
     * turning one herd into a spread.
     *
     * Only the *sleep* is jittered: attempt count, retry eligibility and the give-up rules are unchanged, and
     * [computeBackoffMillis] stays pure so its rounded values remain pinned by tests. [random] is injectable
     * for exactly that reason.
     */
    fun jitteredBackoffMillis(
        attemptNumber: Int,
        baseDelayMillis: Long = DEFAULT_RETRY_BASE_DELAY_MS,
        maxDelayMillis: Long = DEFAULT_RETRY_MAX_DELAY_MS,
        random: () -> Double = { kotlin.random.Random.nextDouble() }
    ): Long {
        val base = computeBackoffMillis(attemptNumber, baseDelayMillis, maxDelayMillis)
        if (base <= 0L) return 0L
        val spread = (base * BACKOFF_JITTER_FRACTION).toLong()
        if (spread <= 0L) return base
        val offset = (random().coerceIn(0.0, 1.0) * spread.toDouble()).toLong()
        return base + offset
    }

    /**
     * 429 is deliberately not retryable: the provider asked us to slow down, so hammering it again within
     * the same call only extends the limit. The tracked pipeline records it as
     * [ProviderFailureKind.RATE_LIMITED] and honours its `Retry-After` as a cooldown instead.
     */
    /**
     * How much of the computed backoff may be added as jitter: half of it, so the longest possible wait is
     * 1.5x the pinned value (3 s for the 2 s cap in the history profile) and no call can time out because of
     * the spread alone.
     */
    private const val BACKOFF_JITTER_FRACTION = 0.5

    fun isRetryableHttpCode(code: Int): Boolean =
        code in 500..599 || code == 408

    /** Non-2xx HTTP status thrown by direct OkHttp callers participating in [retrySuspend]. */
    class HttpStatusException(val code: Int, message: String = "HTTP $code") : RuntimeException(message)

    fun isTransientThrowable(t: Throwable): Boolean = when (t) {
        is CancellationException -> throw t
        is HttpStatusException -> isRetryableHttpCode(t.code)
        is IOException -> true
        else -> false
    }

    /**
     * Non-blocking GET execution with endpoint-specific timeouts, exponential backoff retries on
     * transient network/server errors (never [Thread.sleep]), and concurrent single-flight deduplication.
     */
    suspend fun executeGetWithRetry(
        client: OkHttpClient = sharedClient,
        url: String,
        maxAttempts: Int? = null,
        profile: RequestProfile = profileForUrl(url),
        baseDelayMillis: Long = profile.baseDelayMillis,
        maxDelayMillis: Long = profile.maxDelayMillis,
        /**
         * Market provider this request belongs to (one of the [ProviderHealth] identifiers), or `null`
         * for requests that are not provider quotes (for example the live-config file itself).
         *
         * Passing it opts the request into the cooldown policy: a provider that answered 403/451 is not
         * contacted again until its window expires, and the outcome is recorded so the UI can explain the
         * outage and show the last success.
         *
         * A `null` [health] means "not part of the tracked refresh pipeline": nothing is recorded and no
         * provider is suppressed. Only the app pipeline (and tests that opt in) share a registry.
         */
        providerId: String? = null,
        health: ProviderHealthRegistry? = null
    ): NetworkOutcome<String> {
        val dedupeKey = "${System.identityHashCode(client)}|${profile.name}|$url"
        // Set when this request runs inside a live refresh whose time budget may cancel it (see LiveFetchBudget).
        val callerContext = currentCoroutineContext()
        val budgetToken = callerContext[LiveBudgetToken]
        // Who asked and for which logical operation. Read here because an EventListener runs on OkHttp's
        // own thread and would see neither.
        val trafficOrigin = callerContext[TrafficOriginElement]?.origin
        val trafficOperationId = callerContext[TrafficOperationElement]?.operation?.id
        val attempts = (maxAttempts ?: profile.defaultMaxAttempts).coerceAtLeast(1)
        val profiledClient = clientFor(profile, client)

        // The connection, not this provider: earlier in this same cycle several different providers already
        // failed at DNS and nothing has succeeded since. Asking the next one only spends another attempt
        // ladder while the resolver is refusing. The provider's own health is left untouched (see the
        // `NetworkDownException` branch below), and the next cycle - a manual refresh starts one - tries again.
        if (providerId != null && health != null && health.isNetworkDownThisCycle()) {
            NetworkTrafficRecorder.count(TrafficCounter.NETWORK_DOWN_SKIPPED, trafficOrigin)
            return NetworkOutcome.Failure(NetworkDownException(providerId, url), url)
        }

        // A cooling provider is skipped without touching the network. A manual refresh may spend one
        // bypass attempt; a second refusal re-arms the window from that moment.
        if (providerId != null && health != null && health.isCoolingDown(providerId)) {
            if (!health.takeManualAttempt(providerId)) {
                return NetworkOutcome.Failure(
                    ProviderSuppressedException(providerId, health.cooldownUntilMillis(providerId), url),
                    url
                )
            }
        }

        val outcome = try {
            inFlightGetDeduplicator.execute(dedupeKey) {
                var lastError: Throwable? = null
                var lastHttpError: NetworkOutcome.HttpError? = null

                for (attempt in 1..attempts) {
                    // Measured per attempt, because the retry decision needs to know whether this failure was
                    // the resolver answering or a call that actually spent time on the wire.
                    val attemptStartedAtNanos = System.nanoTime()
                    val attemptOutcome = try {
                        // The provider and the attempt travel on the request: an EventListener runs on
                        // OkHttp's thread and cannot read the caller's coroutine context.
                        val requestBuilder = Request.Builder()
                            .url(url)
                            .tag(
                                NetworkTrafficTags::class.java,
                                NetworkTrafficTags(providerId, attempt, trafficOrigin, trafficOperationId)
                            )
                        // Only `ETag` (see ConditionalGetStore for why `Last-Modified` is not used): a provider
                        // that publishes no validator gets a plain request, exactly as before.
                        conditionalGetStore.validatorFor(url)?.let { etag ->
                            requestBuilder.header("If-None-Match", etag)
                        }
                        val request = requestBuilder.build()
                        executeCallAsync(profiledClient, request, url, detectChallenge = true)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        return@execute NetworkOutcome.Failure(t, url)
                    }

                    // `304 Not Modified` is not a failure: it is the provider confirming that the payload we
                    // already hold - and validated - is still current. Served with its own receive time, so
                    // nothing on screen gets fresher because a header said so.
                    if (attemptOutcome is NetworkOutcome.HttpError && attemptOutcome.code == HTTP_NOT_MODIFIED) {
                        val remembered = conditionalGetStore.remembered(url)
                        if (remembered != null) {
                            NetworkTrafficRecorder.count(TrafficCounter.CONDITIONAL_NOT_MODIFIED, trafficOrigin)
                            return@execute NetworkOutcome.Success(
                                data = remembered.body,
                                receivedAtMillis = remembered.receivedAtMillis
                            )
                        }
                        // Nothing left to serve (the entry expired between the header and the answer): drop the
                        // validator and ask again as a plain request, without spending a backoff on it.
                        conditionalGetStore.forget(url)
                        lastHttpError = attemptOutcome
                        continue
                    }

                    when (attemptOutcome) {
                        is NetworkOutcome.Success -> return@execute attemptOutcome
                        is NetworkOutcome.HttpError -> {
                            lastHttpError = attemptOutcome
                            if (!isRetryableHttpCode(attemptOutcome.code)) {
                                return@execute attemptOutcome
                            }
                        }
                        is NetworkOutcome.Failure -> {
                            if (attemptOutcome.cause !is IOException) {
                                return@execute attemptOutcome
                            }
                            lastError = attemptOutcome.cause
                            // A foreign host that could not be reached or that timed out is filtered more
                            // often than flaky, and an instant DNS answer will not change in 250 ms: both are
                            // not worth a second attempt (IranFirstPolicy has the reasoning and the data).
                            val attemptElapsedMillis =
                                (System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L
                            val retryable = IranFirstPolicy.shouldRetryNetworkFailure(
                                host = hostOf(url),
                                cause = attemptOutcome.cause,
                                elapsedMillis = attemptElapsedMillis
                            )
                            if (!retryable) return@execute attemptOutcome
                        }
                    }

                    if (attempt < attempts) {
                        val backoffMs = jitteredBackoffMillis(attempt, baseDelayMillis, maxDelayMillis)
                        if (backoffMs > 0L) delay(backoffMs)
                    }
                }

                lastHttpError ?: NetworkOutcome.Failure(lastError ?: IOException("Request failed: $url"), url)
            }
        } catch (ce: CancellationException) {
            // A request the live refresh's time budget cut short is a provider that did not answer in time:
            // record it as TIMEOUT (never an UNREACHABLE strike), so a source that always overruns the budget
            // is visible instead of silently absent. Any other cancellation (the screen went away, the
            // caller's own timeout) records nothing. Recording does not suspend; cancellation still propagates.
            if (providerId != null && health != null && budgetToken?.isExceeded == true) {
                health.recordFailure(providerId, ProviderFailureKind.TIMEOUT)
            }
            throw ce
        }

        if (providerId != null && health != null) {
            when (val result = outcome) {
                // A 200 is not a success on its own: an HTML block page or an empty body is still an
                // outage. The caller records the success once the payload yielded something usable, so
                // lastSuccessAtMillis can never be moved by a useless payload.
                is NetworkOutcome.Success -> Unit
                is NetworkOutcome.HttpError -> when {
                    // A challenge page served with 200 is the same refusal as a 403 challenge.
                    result.cloudflareChallenge -> health.recordFailure(providerId, ProviderFailureKind.BLOCKED)
                    result.code == 429 -> health.recordRateLimited(providerId, result.retryAfter)
                    // A blank 2xx maps to EMPTY; everything else by its status code.
                    else -> health.recordFailure(providerId, ProviderCooldownPolicy.kindForHttpCode(result.code))
                }
                is NetworkOutcome.Failure -> {
                    // A suppressed request was never sent, so it must not overwrite the recorded failure
                    // (that would keep pushing the cooldown forward forever). The same is true of a request
                    // skipped because the connection, not the provider, was known to be down.
                    if (result.cause !is ProviderSuppressedException && result.cause !is NetworkDownException) {
                        health.recordFailure(providerId, ProviderCooldownPolicy.kindForThrowable(result.cause))
                        if (ProviderHealthRegistry.isConnectionLevelFailure(result.cause)) {
                            // The cycle decides whether a pile of connection-level failures (no DNS answer, a
                            // refused or reset socket, a TLS handshake that never completed) means the user's
                            // connection is down; a single one is just unreachable.
                            health.recordConnectionFailure(providerId)
                        }
                    }
                }
            }
        }
        return outcome
    }

    /**
     * One cancellable request, no retry and no deduplication: cancelling the caller cancels the OkHttp call
     * instead of leaving a thread blocked in `execute()` that a refresh would have to wait for.
     */
    suspend fun executeRequest(client: OkHttpClient, request: Request): NetworkOutcome<String> {
        val callerContext = currentCoroutineContext()
        val trafficOrigin = callerContext[TrafficOriginElement]?.origin
        val trafficOperationId = callerContext[TrafficOperationElement]?.operation?.id
        // A caller that prepared the request keeps its own tags; the origin and the operation are added on
        // top so a request handed in from outside is still attributed without the caller knowing the tags.
        val tagged = if (trafficOrigin == null && trafficOperationId == null) {
            request
        } else {
            val existing = request.tag(NetworkTrafficTags::class.java)
            request.newBuilder()
                .tag(
                    NetworkTrafficTags::class.java,
                    NetworkTrafficTags(
                        providerId = existing?.providerId,
                        attempt = existing?.attempt ?: 1,
                        origin = trafficOrigin,
                        operationId = trafficOperationId
                    )
                )
                .build()
        }
        return executeCallAsync(client, tagged, tagged.url.toString())
    }

    /**
     * @param detectChallenge when true, a 2xx whose body is a Cloudflare challenge page is reported as
     * [NetworkOutcome.HttpError] with [NetworkOutcome.HttpError.cloudflareChallenge] set instead of a success.
     * Only the provider pipeline ([executeGetWithRetry]) asks for it; [executeRequest] is unchanged.
     */
    private suspend fun executeCallAsync(
        client: OkHttpClient,
        request: Request,
        url: String,
        detectChallenge: Boolean = false
    ): NetworkOutcome<String> = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resume(NetworkOutcome.Failure(e, url))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val outcome = try {
                    response.use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string()
                            if (body.isNullOrBlank()) {
                                NetworkOutcome.HttpError(resp.code, url)
                            } else if (detectChallenge && CloudflareChallenge.isChallenge(
                                    cfMitigated = resp.header("cf-mitigated"),
                                    contentType = resp.header("Content-Type"),
                                    server = resp.header("Server"),
                                    body = body
                                )
                            ) {
                                NetworkOutcome.HttpError(resp.code, url, cloudflareChallenge = true)
                            } else {
                                val receivedAtMillis = responseTimestampMillis(
                                    dateHeaderMillis = runCatching { resp.headers.getDate("Date")?.time }.getOrNull(),
                                    ageHeader = resp.header("Age"),
                                    localReceiveMillis = System.currentTimeMillis()
                                )
                                // Remembered only when the provider published a validator, so the next refresh
                                // of this URL can ask "still current?" instead of downloading the table again.
                                conditionalGetStore.remember(
                                    url = url,
                                    etag = resp.header("ETag"),
                                    body = body,
                                    receivedAtMillis = receivedAtMillis
                                )
                                NetworkOutcome.Success(body, receivedAtMillis = receivedAtMillis)
                            }
                        } else {
                            NetworkOutcome.HttpError(resp.code, url, retryAfter = resp.header("Retry-After"))
                        }
                    }
                } catch (io: IOException) {
                    NetworkOutcome.Failure(io, url)
                } catch (t: Throwable) {
                    NetworkOutcome.Failure(t, url)
                }
                if (continuation.isActive) {
                    continuation.resume(outcome)
                }
            }
        })
    }

    /**
     * Non-blocking coroutine retry helper with exponential backoff for Retrofit and suspend calls.
     */
    suspend fun <T> retrySuspend(
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        baseDelayMillis: Long = DEFAULT_RETRY_BASE_DELAY_MS,
        maxDelayMillis: Long = DEFAULT_RETRY_MAX_DELAY_MS,
        shouldRetry: (Throwable) -> Boolean = ::isTransientThrowable,
        block: suspend () -> T
    ): T {
        val totalAttempts = maxAttempts.coerceAtLeast(1)
        var lastThrowable: Throwable? = null
        for (attempt in 1..totalAttempts) {
            try {
                return block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastThrowable = t
                if (attempt >= totalAttempts || !shouldRetry(t)) {
                    throw t
                }
                val backoffMs = jitteredBackoffMillis(attempt, baseDelayMillis, maxDelayMillis)
                if (backoffMs > 0L) delay(backoffMs)
            }
        }
        throw lastThrowable ?: IOException("Retry exhausted")
    }
}

package ir.thepoo7an.chand.network

import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.Response

/**
 * "Iran first": the app must show current prices on an Iranian IP without a VPN, where many foreign hosts
 * are filtered (DNS poisoning, SNI resets, black-holed connections) or refuse Iranian IPs.
 *
 * This object is the single place that decides which hosts are domestic and how fast a foreign host is
 * given up on. It does not decide *what* a price is - it only keeps a filtered foreign host from holding
 * the domestic prices back:
 *
 * - [isDomesticHost]: Iranian market sources (`*.ir`). Their requests keep the normal profile
 *   timeouts; they are the only market sources, except the daily fiat cross rates ([isFiatCrossRateHost]).
 * - [foreignTimeoutInterceptor]: every other host, except the GitHub hosts the updater downloads APKs and
 *   release metadata from, gets a short connect ([FOREIGN_CONNECT_TIMEOUT_MILLIS]) and read
 *   ([FOREIGN_READ_TIMEOUT_MILLIS]) timeout. The read timeout also bounds the TLS handshake, which is where
 *   SNI filtering usually stalls. A reachable foreign API connects and answers well inside both.
 * - [shouldRetryNetworkFailure]: a foreign host that could not be reached at all - or that timed out - is not
 *   retried within the same call: filtering is deterministic and the foreign window is already spent, so a
 *   second attempt only doubles the wait and the result is the same. A DNS answer that came back almost
 *   instantly is not retried on any host, because the retry asks the same resolver 250 ms later.
 * - [isForeignProvider]: the tracked foreign providers reach their unreachable cooldown after
 *   [ProviderCooldownPolicy.FOREIGN_UNREACHABLE_STRIKES_BEFORE_COOLDOWN] cycles instead of three.
 */
object IranFirstPolicy {

    /** TCP connect limit for a foreign host; a reachable one connects in well under a second. */
    const val FOREIGN_CONNECT_TIMEOUT_MILLIS: Int = 3_000

    /** Socket read (and TLS handshake) inactivity limit for a foreign host. */
    const val FOREIGN_READ_TIMEOUT_MILLIS: Int = 4_000

    /**
     * A DNS failure faster than this is the resolver's answer, not a flaky attempt.
     *
     * The 65-hour 1.7.1 report had 117 failures that ended in 10 ms or less with no status code, and 86
     * retries were spent on them. A resolver that says "no such host" in a couple of milliseconds answers the
     * same way 250 ms later - from its own cache at worst - so the second attempt cannot change the outcome.
     * 250 ms is far above a real lookup's floor and far below any timeout this app configures.
     */
    const val INSTANT_DNS_FAILURE_MILLIS: Long = 250L

    /** Host suffixes of the Iranian sources: Nobitex, Wallex, Bitpin (all `.ir`). */
    private val DOMESTIC_HOST_SUFFIXES = listOf(".ir")

    /**
     * Hosts the in-app updater talks to. Their timeouts are the updater's own (large APK downloads on slow
     * links) and must not be shortened here; the updater's security checks are untouched either way.
     */
    private val UPDATER_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    /**
     * Tracked market providers that live outside Iran: only the two mirrors of the daily USD cross rates used
     * to derive the fiats that have no Iranian source (owner exception 2026-12-06, see
     * [ForeignFxCrossRateService]). USD, gold, coins, Brent and crypto come from Iranian sources only
     * (Nobitex, Wallex, Bitpin). These providers keep every foreign rule: short timeouts, no retry when
     * unreachable, the two-strike cooldown; a failure falls back to the other mirror, then to the cached rates.
     */
    val FOREIGN_PROVIDER_IDS: Set<String> = setOf(
        ForeignFxCrossRateService.PROVIDER_PRIMARY,
        ForeignFxCrossRateService.PROVIDER_FALLBACK
    )

    /**
     * Whether [host] is one of the foreign hosts allowed to supply fiat cross rates: jsDelivr (primary) and
     * the Cloudflare Pages mirror (fallback). No other foreign host may supply a price.
     */
    fun isFiatCrossRateHost(host: String): Boolean {
        val h = host.trim().trimEnd('.').lowercase(Locale.US)
        if (h == ForeignFxCrossRateService.PRIMARY_HOST) return true
        val suffix = ForeignFxCrossRateService.FALLBACK_HOST_SUFFIX
        return h == suffix || h.endsWith(".$suffix")
    }

    fun isDomesticHost(host: String): Boolean {
        val h = host.trim().trimEnd('.').lowercase(Locale.US)
        if (h.isEmpty()) return false
        return DOMESTIC_HOST_SUFFIXES.any { suffix ->
            h == suffix.removePrefix(".") || h.endsWith(if (suffix.startsWith(".")) suffix else ".$suffix")
        }
    }

    fun isUpdaterHost(host: String): Boolean = host.trim().trimEnd('.').lowercase(Locale.US) in UPDATER_HOSTS

    /** A foreign host whose timeouts this policy shortens (everything but domestic and updater hosts). */
    fun isFastFailHost(host: String): Boolean = !isDomesticHost(host) && !isUpdaterHost(host)

    fun isForeignProvider(providerId: String?): Boolean = providerId != null && providerId in FOREIGN_PROVIDER_IDS

    /**
     * Whether a request that failed with [cause] after [elapsedMillis] may be retried within the same call.
     *
     * Two rules, both taken from the field rather than from taste:
     *
     * - **Nothing is retried after an instant DNS failure**, on any host. A resolver that answers "no such
     *   host" in a couple of milliseconds is not flaky; the retry 250 ms later gets the same answer from the
     *   resolver or its negative cache. This is where most of the wasted attempts in the report went.
     * - **A foreign host is not tried twice** when it was unreachable (DNS, refused/reset, TLS, connect
     *   timeout) *or* when it timed out (connect, read, TLS handshake, the call itself). On an Iranian IP a
     *   filtered foreign host does not refuse - it black-holes, which is what a timeout looks like - and the
     *   foreign window (3 s connect / 4 s read) is already spent by then, so the retry only triples the wait.
     *   The caller's fallback (the other mirror, then the cached rates) is the right next step, not a repeat.
     *
     * Everything else keeps the profile's retry: a domestic provider that timed out may simply have been slow,
     * and a 5xx or a 408 is a transient answer worth one more try.
     *
     * @param elapsedMillis how long the failed attempt took, when the caller measured it; `null` means "not
     * measured", and then the instant-DNS rule is skipped rather than guessed.
     */
    fun shouldRetryNetworkFailure(
        host: String,
        cause: Throwable,
        elapsedMillis: Long? = null
    ): Boolean {
        if (cause is UnknownHostException &&
            elapsedMillis != null &&
            elapsedMillis <= INSTANT_DNS_FAILURE_MILLIS
        ) {
            return false
        }
        if (!isFastFailHost(host)) return true
        val kind = ProviderCooldownPolicy.kindForThrowable(cause)
        return kind != ProviderFailureKind.UNREACHABLE && kind != ProviderFailureKind.TIMEOUT
    }

    /**
     * Application interceptor (installed on [NetworkConfig.sharedClient], so every profile client and every
     * service built on it inherits it) that only ever *shortens* a foreign host's connect/read timeouts.
     */
    val foreignTimeoutInterceptor: Interceptor = Interceptor { chain ->
        val host = chain.request().url.host
        if (!isFastFailHost(host)) return@Interceptor chain.proceed(chain.request())
        val connect = minOf(chain.connectTimeoutMillis().positiveOr(FOREIGN_CONNECT_TIMEOUT_MILLIS), FOREIGN_CONNECT_TIMEOUT_MILLIS)
        val read = minOf(chain.readTimeoutMillis().positiveOr(FOREIGN_READ_TIMEOUT_MILLIS), FOREIGN_READ_TIMEOUT_MILLIS)
        val adjusted: Interceptor.Chain = chain
            .withConnectTimeout(connect, TimeUnit.MILLISECONDS)
            .withReadTimeout(read, TimeUnit.MILLISECONDS)
        val response: Response = adjusted.proceed(chain.request())
        response
    }

    /** 0 means "no timeout" in OkHttp; treat it as the policy limit instead of as the smallest value. */
    private fun Int.positiveOr(fallback: Int): Int = if (this > 0) this else fallback
}

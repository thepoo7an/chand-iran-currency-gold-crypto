package ir.thepoo7an.chand.network

import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale
import java.util.concurrent.TimeUnit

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
 * - [shouldRetryNetworkFailure]: a foreign host that could not be reached at all is not retried within the
 *   same call - filtering is deterministic, so a second attempt only doubles the wait.
 * - [isForeignProvider]: the tracked foreign providers reach their unreachable cooldown after
 *   [ProviderCooldownPolicy.FOREIGN_UNREACHABLE_STRIKES_BEFORE_COOLDOWN] cycles instead of three.
 */
object IranFirstPolicy {

    /** TCP connect limit for a foreign host; a reachable one connects in well under a second. */
    const val FOREIGN_CONNECT_TIMEOUT_MILLIS: Int = 3_000

    /** Socket read (and TLS handshake) inactivity limit for a foreign host. */
    const val FOREIGN_READ_TIMEOUT_MILLIS: Int = 4_000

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
     * Whether a request that failed with [cause] before any HTTP answer may be retried within the same call.
     * Domestic hosts keep the profile's retry; a foreign host that was unreachable (DNS, refused/reset
     * connection, TLS failure, connect timeout) is not tried twice.
     */
    fun shouldRetryNetworkFailure(host: String, cause: Throwable): Boolean {
        if (!isFastFailHost(host)) return true
        return ProviderCooldownPolicy.kindForThrowable(cause) != ProviderFailureKind.UNREACHABLE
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

package ir.thepoo7an.chand.network

import kotlinx.serialization.Serializable
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * Why a provider failed to contribute a price in this cycle.
 *
 * This is bookkeeping only: a failure never produces a price, it explains why a source is absent so the
 * UI can say more than "unavailable" (see the source breakdown sheet) and so the aggregator can stop
 * hammering a provider that has explicitly refused us.
 */
@Serializable
enum class ProviderFailureKind {
    /** Connect/read/call timeout: the provider is slow or unreachable right now. */
    TIMEOUT,

    /** 5xx: the provider is broken on its side; the existing bounded retry already ran. */
    HTTP_5XX,

    /** 403 / 451: explicit refusal (geo-block, legal block). Retrying within the same cycle is pointless. */
    BLOCKED,

    /** The provider answered with something that is not a usable payload. */
    MALFORMED,

    /** The provider answered correctly but published no price for the requested symbol. */
    EMPTY,

    /** No usable network at all (DNS failure / connection refused). */
    OFFLINE,

    /** Anything else; kept so an unknown error is still visible instead of being lost. */
    UNKNOWN
}

/**
 * The last thing we know about one provider. Persisted, because a cooldown must survive the process:
 * the widget sync worker runs in a fresh process every 30 minutes and would otherwise forget that the
 * provider blocked us a minute ago.
 */
@Serializable
data class ProviderHealthRecord(
    val providerId: String = "",
    val lastSuccessAtMillis: Long = 0L,
    val lastFailureAtMillis: Long = 0L,
    val lastFailureKind: ProviderFailureKind? = null,
    val cooldownUntilMillis: Long = 0L
)

/**
 * Thrown (as a [NetworkOutcome.Failure] cause) when a request is skipped because the provider is cooling
 * down. It is not a network error: no request was made, so nothing is recorded again.
 */
class ProviderSuppressedException(
    val providerId: String,
    val cooldownUntilMillis: Long,
    val url: String
) : IOException("Provider '$providerId' is cooling down until $cooldownUntilMillis ($url)")

/** The single place that decides how long a provider is left alone. */
object ProviderCooldownPolicy {

    /**
     * Hard ceiling for any suppression. Long enough to cover the widget sync cycle (30 minutes) and to
     * survive a user tapping refresh, short enough that a provider is retried on the next natural cycle.
     */
    const val MAX_COOLDOWN_MILLIS: Long = 30L * 60L * 1000L

    /** Manual refreshes may bypass a cooldown, but not faster than this (anti "refresh spam" floor). */
    const val MANUAL_OVERRIDE_MIN_INTERVAL_MILLIS: Long = 60L * 1000L

    /** 403/451 are explicit refusals; everything else is not a reason to stop trying next cycle. */
    fun cooldownMillisFor(kind: ProviderFailureKind): Long = when (kind) {
        ProviderFailureKind.BLOCKED -> MAX_COOLDOWN_MILLIS
        else -> 0L
    }

    fun kindForHttpCode(code: Int): ProviderFailureKind = when {
        code == 403 || code == 451 -> ProviderFailureKind.BLOCKED
        code in 500..599 -> ProviderFailureKind.HTTP_5XX
        else -> ProviderFailureKind.UNKNOWN
    }

    fun kindForThrowable(cause: Throwable): ProviderFailureKind = when {
        cause is ProviderSuppressedException -> ProviderFailureKind.UNKNOWN
        cause is SocketTimeoutException -> ProviderFailureKind.TIMEOUT
        cause is UnknownHostException -> ProviderFailureKind.OFFLINE
        cause is IOException && cause.message?.contains("timeout", ignoreCase = true) == true ->
            ProviderFailureKind.TIMEOUT
        cause is IOException -> ProviderFailureKind.OFFLINE
        else -> ProviderFailureKind.UNKNOWN
    }
}

/**
 * In-memory health of every provider, with a clock injected so the cooldown windows are testable.
 *
 * Thread-safe: the live refresh runs on several dispatchers and the widget worker can overlap with it.
 */
class ProviderHealthRegistry(
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val records = ConcurrentHashMap<String, ProviderHealthRecord>()
    private val manualAttempts = ConcurrentHashMap<String, Int>()

    @Volatile
    private var lastManualGrantAtMillis: Long = Long.MIN_VALUE / 2

    fun record(providerId: String): ProviderHealthRecord =
        records[providerId] ?: ProviderHealthRecord(providerId = providerId)

    fun all(): Map<String, ProviderHealthRecord> = records.toMap()

    fun isCoolingDown(providerId: String, nowMillis: Long = clock()): Boolean =
        record(providerId).cooldownUntilMillis > nowMillis

    fun cooldownUntilMillis(providerId: String): Long = record(providerId).cooldownUntilMillis

    fun lastSuccessAtMillis(providerId: String): Long = record(providerId).lastSuccessAtMillis

    fun recordSuccess(providerId: String, nowMillis: Long = clock()) {
        records.compute(providerId) { _, previous ->
            val base = previous ?: ProviderHealthRecord(providerId = providerId)
            base.copy(
                lastSuccessAtMillis = nowMillis,
                // A success clears the cooldown: the provider is demonstrably reachable again.
                cooldownUntilMillis = 0L
            )
        }
    }

    /**
     * A provider answered but published nothing usable: an empty body is [ProviderFailureKind.EMPTY], a
     * body we could not turn into a quote is [ProviderFailureKind.MALFORMED]. No price is invented; the
     * reason is kept so the breakdown sheet can explain the missing source.
     */
    fun recordUnusablePayload(providerId: String, raw: String) {
        recordFailure(
            providerId = providerId,
            kind = if (raw.isBlank()) ProviderFailureKind.EMPTY else ProviderFailureKind.MALFORMED
        )
    }

    fun recordFailure(
        providerId: String,
        kind: ProviderFailureKind,
        nowMillis: Long = clock()
    ) {
        val cooldown = ProviderCooldownPolicy.cooldownMillisFor(kind)
        records.compute(providerId) { _, previous ->
            val base = previous ?: ProviderHealthRecord(providerId = providerId)
            base.copy(
                lastFailureAtMillis = nowMillis,
                lastFailureKind = kind,
                // A fresh refusal re-arms the window from now, so a failed manual override does not leave
                // a stale, almost-expired cooldown behind.
                cooldownUntilMillis = if (cooldown > 0L) {
                    (nowMillis + cooldown).coerceAtMost(nowMillis + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS)
                } else {
                    base.cooldownUntilMillis
                }
            )
        }
    }

    /**
     * Called when the user asks for a refresh. Every provider that is currently cooling down gets exactly
     * one bypass attempt. Returns false when the request came too soon after the previous grant, so
     * tapping refresh repeatedly cannot bomb a blocked provider.
     */
    fun grantManualAttempts(nowMillis: Long = clock()): Boolean {
        if (nowMillis - lastManualGrantAtMillis < ProviderCooldownPolicy.MANUAL_OVERRIDE_MIN_INTERVAL_MILLIS) {
            return false
        }
        lastManualGrantAtMillis = nowMillis
        records.values
            .filter { it.cooldownUntilMillis > nowMillis }
            .forEach { manualAttempts[it.providerId] = 1 }
        return true
    }

    /** Consumes the single bypass attempt for [providerId], if one was granted. */
    fun takeManualAttempt(providerId: String): Boolean {
        while (true) {
            val remaining = manualAttempts[providerId] ?: return false
            if (remaining <= 0) return false
            if (manualAttempts.replace(providerId, remaining, remaining - 1)) {
                return true
            }
        }
    }

    fun restore(records: Collection<ProviderHealthRecord>) {
        records.forEach { record ->
            if (record.providerId.isNotBlank()) {
                this.records[record.providerId] = record
            }
        }
    }

    fun snapshot(): List<ProviderHealthRecord> = records.values.sortedBy { it.providerId }

    fun reset() {
        records.clear()
        manualAttempts.clear()
        lastManualGrantAtMillis = Long.MIN_VALUE / 2
    }
}

/**
 * Process-wide registry. The public identifier strings are the ones the breakdown sheet already shows,
 * so a recorded failure lines up with the row a user sees.
 */
object ProviderHealth {
    const val TGJU = "TGJU"
    const val BINANCE = "Binance"
    const val WALLEX = "Wallex"
    const val BITPIN = "Bitpin"
    const val NOBITEX = "Nobitex"
    const val COINGECKO = "CoinGecko"
    const val OIL_YAHOO = "YahooFinance"
    const val OIL_CNBC = "CNBC"
    const val OIL_EIA = "EIA"

    /**
     * The registry owned by the app's refresh pipeline. Instrumented/injected pipelines (and tests that
     * build their own transport) pass a registry explicitly instead of sharing this one, so an unrelated
     * background refresh can never sideline a provider for somebody else's requests.
     */
    val registry = ProviderHealthRegistry()
}

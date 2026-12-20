package ir.thepoo7an.chand.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/**
 * Why a provider failed to contribute a price in this cycle.
 *
 * This is bookkeeping only: a failure never produces a price, it explains why a source is absent so the
 * UI can say more than "unavailable" (see the source breakdown sheet) and so the aggregator can stop
 * hammering a provider that has explicitly refused us.
 */
@Serializable(with = ProviderFailureKindSerializer::class)
enum class ProviderFailureKind {
    /** Connect/read/call timeout: the provider is slow or unreachable right now. */
    TIMEOUT,

    /** 5xx: the provider is broken on its side; the existing bounded retry already ran. */
    HTTP_5XX,

    /** 403 / 451: explicit refusal (geo-block, legal block). Retrying within the same cycle is pointless. */
    BLOCKED,

    /**
     * 429: the provider asked us to slow down. Not retried within the call; the provider is left alone for
     * the `Retry-After` it sent, clamped by [ProviderCooldownPolicy.rateLimitCooldownMillis].
     */
    RATE_LIMITED,

    /** The provider answered with something that is not a usable payload. */
    MALFORMED,

    /** The provider answered correctly but published no price for the requested symbol. */
    EMPTY,

    /**
     * The network could not deliver the request at all: TLS handshake failure, refused/reset connection, a
     * connect timeout or a DNS lookup failure. In Iran this is what filtering usually looks like, so it is
     * kept apart from a 403. Repeated UNREACHABLE cycles eventually cost a short window (see
     * [ProviderCooldownPolicy.UNREACHABLE_STRIKES_BEFORE_COOLDOWN]) instead of the full block.
     */
    UNREACHABLE,

    /**
     * The device itself has no usable connection. This is a **cycle-level** verdict, decided in
     * [ProviderHealthRegistry.finishCycle] from the platform's connectivity state (or from every provider
     * failing at DNS level with nothing succeeding), never guessed from one failed request - so a blocked
     * provider is not blamed on the user's connection, and a broken connection is not blamed on a provider.
     */
    OFFLINE,

    /** Anything else; kept so an unknown error is still visible instead of being lost. */
    UNKNOWN
}

/**
 * Persists a [ProviderFailureKind] by name, exactly like the default enum encoding, but never fails on a
 * name it does not know (a record written by a newer build, read after a downgrade): that kind decodes as
 * [ProviderFailureKind.UNKNOWN] instead of making the whole persisted health list undecodable, which would
 * silently drop every cooldown.
 */
object ProviderFailureKindSerializer : KSerializer<ProviderFailureKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ir.thepoo7an.chand.network.ProviderFailureKind", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ProviderFailureKind) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): ProviderFailureKind = fromName(decoder.decodeString())

    fun fromName(name: String): ProviderFailureKind =
        ProviderFailureKind.entries.firstOrNull { it.name == name } ?: ProviderFailureKind.UNKNOWN
}

/**
 * The last thing we know about one provider. Persisted, because a cooldown must survive the process:
 * the widget sync worker runs in a fresh process every 15 minutes and would otherwise forget that the
 * provider blocked us a minute ago.
 */
@Serializable
data class ProviderHealthRecord(
    val providerId: String = "",
    val lastSuccessAtMillis: Long = 0L,
    val lastFailureAtMillis: Long = 0L,
    val lastFailureKind: ProviderFailureKind? = null,
    val cooldownUntilMillis: Long = 0L,
    /** Consecutive cycles lost to [ProviderFailureKind.UNREACHABLE]; reset by any success. */
    val consecutiveUnreachable: Int = 0,
    /** Which failure opened [cooldownUntilMillis]; `null` when nothing is cooling down. */
    val cooldownReason: ProviderFailureKind? = null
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

/**
 * Thrown (as a [NetworkOutcome.Failure] cause) when a request is skipped because the **connection**, not the
 * provider, was already known to be down in this cycle.
 *
 * It is not a network error either: the request was never sent, so it must not cost the provider a strike, a
 * cooldown or a new `lastFailureAtMillis` (see [ProviderHealthRegistry.isNetworkDownThisCycle]).
 */
class NetworkDownException(
    val providerId: String,
    val url: String
) : IOException("Network appears to be down in this cycle; '$providerId' was not contacted ($url)")

/** The single place that decides how long a provider is left alone. */
object ProviderCooldownPolicy {

    /**
     * Hard ceiling for any suppression. Long enough to cover the widget sync cycle (15 minutes) and to
     * survive a user tapping refresh, short enough that a provider is retried on the next natural cycle.
     */
    const val MAX_COOLDOWN_MILLIS: Long = 30L * 60L * 1000L

    /** Manual refreshes may bypass a cooldown, but not faster than this (anti "refresh spam" floor). */
    const val MANUAL_OVERRIDE_MIN_INTERVAL_MILLIS: Long = 60L * 1000L

    /**
     * How many cycles in a row (cycles, not requests: see [ProviderHealthRegistry.recordFailure]) may be lost
     * to [ProviderFailureKind.UNREACHABLE] before the provider is left
     * alone for a while. Filtering is deterministic, so hammering it every cycle is pointless; but a single
     * reset or a bad cell hand-off must not sideline a source.
     */
    const val UNREACHABLE_STRIKES_BEFORE_COOLDOWN: Int = 3

    /**
     * The same threshold for a provider outside Iran ([IranFirstPolicy.isForeignProvider]). On an Iranian IP
     * such a host is usually filtered, so it is set aside after two lost cycles instead of three; a single
     * bad cell hand-off still never sidelines it.
     */
    const val FOREIGN_UNREACHABLE_STRIKES_BEFORE_COOLDOWN: Int = 2

    fun unreachableStrikesBeforeCooldown(providerId: String): Int =
        if (IranFirstPolicy.isForeignProvider(providerId)) {
            FOREIGN_UNREACHABLE_STRIKES_BEFORE_COOLDOWN
        } else {
            UNREACHABLE_STRIKES_BEFORE_COOLDOWN
        }

    /** Deliberately far shorter than [MAX_COOLDOWN_MILLIS]: unreachability is often the network, not a block. */
    const val UNREACHABLE_COOLDOWN_MILLIS: Long = 10L * 60L * 1000L

    /** Shortest pause after a 429, whatever `Retry-After` says (a "retry in 1 s" must not mean every cycle). */
    const val RATE_LIMIT_MIN_COOLDOWN_MILLIS: Long = 60L * 1000L

    /** Longest pause after a 429: never longer than any other window. */
    const val RATE_LIMIT_MAX_COOLDOWN_MILLIS: Long = MAX_COOLDOWN_MILLIS

    /** Pause after a 429 that carried no usable `Retry-After`. */
    const val RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS: Long = 5L * 60L * 1000L

    /**
     * 403/451 are explicit refusals and 429 an explicit "slow down" (its default window; the real one comes
     * from `Retry-After`, see [rateLimitCooldownMillis]); everything else is not a reason to stop trying next
     * cycle.
     */
    fun cooldownMillisFor(kind: ProviderFailureKind): Long = when (kind) {
        ProviderFailureKind.BLOCKED -> MAX_COOLDOWN_MILLIS
        ProviderFailureKind.RATE_LIMITED -> RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS
        else -> 0L
    }

    fun kindForHttpCode(code: Int): ProviderFailureKind = when {
        code == 403 || code == 451 -> ProviderFailureKind.BLOCKED
        code == 429 -> ProviderFailureKind.RATE_LIMITED
        code in 500..599 -> ProviderFailureKind.HTTP_5XX
        // The transport only reports a 2xx as an error when its body was empty or blank.
        code in 200..299 -> ProviderFailureKind.EMPTY
        else -> ProviderFailureKind.UNKNOWN
    }

    /**
     * How long to leave a provider alone after a 429: its `Retry-After` (delta-seconds or an HTTP-date),
     * clamped to [[RATE_LIMIT_MIN_COOLDOWN_MILLIS], [RATE_LIMIT_MAX_COOLDOWN_MILLIS]], or
     * [RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS] when the header is absent or unparseable.
     */
    fun rateLimitCooldownMillis(retryAfter: String?, nowMillis: Long): Long {
        val requested = parseRetryAfterMillis(retryAfter, nowMillis) ?: return RATE_LIMIT_DEFAULT_COOLDOWN_MILLIS
        return requested.coerceIn(RATE_LIMIT_MIN_COOLDOWN_MILLIS, RATE_LIMIT_MAX_COOLDOWN_MILLIS)
    }

    /**
     * The delay a `Retry-After` header asks for, in milliseconds from [nowMillis] (may be zero or negative
     * for a date in the past), or `null` when the header is absent or is neither delta-seconds nor an
     * HTTP-date (RFC 9110: IMF-fixdate, plus the obsolete RFC 850 and asctime forms).
     */
    fun parseRetryAfterMillis(retryAfter: String?, nowMillis: Long): Long? {
        val value = retryAfter?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.all { it in '0'..'9' }) {
            // An absurdly long all-digit value is still "a very long time", not garbage.
            val seconds = value.toLongOrNull() ?: return Long.MAX_VALUE
            return if (seconds > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else seconds * 1000L
        }
        val dateMillis = parseHttpDateMillis(value) ?: return null
        return dateMillis - nowMillis
    }

    private val HTTP_DATE_PATTERNS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy"
    )

    private fun parseHttpDateMillis(value: String): Long? {
        for (pattern in HTTP_DATE_PATTERNS) {
            val format = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val position = ParsePosition(0)
            val parsed = runCatching { format.parse(value, position) }.getOrNull()
            if (parsed != null && position.index == value.length) return parsed.time
        }
        return null
    }

    fun kindForThrowable(cause: Throwable): ProviderFailureKind = when {
        cause is ProviderSuppressedException -> ProviderFailureKind.UNKNOWN
        // Skipped because the connection was down, not the provider: no verdict about this provider at all.
        cause is NetworkDownException -> ProviderFailureKind.UNKNOWN
        // A connect timeout means nothing answered at the TCP/TLS layer - the shape of filtering, not of a
        // slow provider. A read timeout is a provider that accepted the connection and then stalled.
        cause is SocketTimeoutException ->
            if (isConnectTimeout(cause)) ProviderFailureKind.UNREACHABLE else ProviderFailureKind.TIMEOUT
        cause is SSLException -> ProviderFailureKind.UNREACHABLE
        cause is ConnectException -> ProviderFailureKind.UNREACHABLE
        cause is UnknownHostException -> ProviderFailureKind.UNREACHABLE
        cause is SocketException -> ProviderFailureKind.UNREACHABLE
        cause is IOException && cause.message?.contains("timeout", ignoreCase = true) == true ->
            ProviderFailureKind.TIMEOUT
        // Anything else that is still an IO failure never reached a usable provider: it is not OFFLINE,
        // because the device may well be online; the cycle decides whether the connection is to blame.
        cause is IOException -> ProviderFailureKind.UNREACHABLE
        else -> ProviderFailureKind.UNKNOWN
    }

    private fun isConnectTimeout(cause: SocketTimeoutException): Boolean {
        val message = cause.message?.lowercase().orEmpty()
        return message.contains("connect") || message.contains("failed to connect")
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

    // Per-cycle bookkeeping, so "the network is down" is decided once per cycle from the whole picture
    // instead of being guessed from a single failed request.
    private val unreachableThisCycle = ConcurrentHashMap.newKeySet<String>()
    /**
     * Providers that failed at the **connection** level in this cycle: no resolver answer, a refused or reset
     * socket, or a TLS handshake that could not be negotiated (see [isConnectionLevelFailure]).
     *
     * The name says connection, not DNS, on purpose. The 1.7.1 report that introduced the verdict had 117
     * instant failures and all of them happened to be DNS, so the first version of this set only counted
     * `UnknownHostException` - which meant a network that answers DNS and then resets every connection (a
     * captive portal, a broken VPN, an operator-side block that RSTs instead of dropping) could fail every
     * provider in a cycle and still be reported as "the exchanges did not answer".
     */
    private val connectionFailuresThisCycle = ConcurrentHashMap.newKeySet<String>()
    private val successesThisCycle = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastManualGrantAtMillis: Long = Long.MIN_VALUE / 2

    /**
     * Whether this cycle already looks like a dead connection rather than a provider outage: at least
     * [NETWORK_DOWN_CONNECTION_FAILURES] *different* providers failed at the connection level and nothing has
     * succeeded since.
     *
     * Why in-cycle and not a timer: the app already starts and ends a cycle around every refresh
     * ([beginCycle]/[finishCycle]), so a manual refresh clears the verdict by construction and no window has to
     * be tuned or persisted. Three distinct providers is the point where the report's bad minutes all sat
     * (four of the six affected minutes hit all three exchanges at once); the whole point is to spend the rest
     * of *that* cycle on the cache instead of on attempt ladders that cannot succeed.
     */
    fun isNetworkDownThisCycle(): Boolean =
        successesThisCycle.isEmpty() && connectionFailuresThisCycle.size >= NETWORK_DOWN_CONNECTION_FAILURES

    fun record(providerId: String): ProviderHealthRecord =
        records[providerId] ?: ProviderHealthRecord(providerId = providerId)

    fun all(): Map<String, ProviderHealthRecord> = records.toMap()

    fun isCoolingDown(providerId: String, nowMillis: Long = clock()): Boolean =
        record(providerId).cooldownUntilMillis > nowMillis

    fun cooldownUntilMillis(providerId: String): Long = record(providerId).cooldownUntilMillis

    fun lastSuccessAtMillis(providerId: String): Long = record(providerId).lastSuccessAtMillis

    /**
     * Marks the provider as usable. This is the **only** thing that clears a cooldown and moves
     * [ProviderHealthRecord.lastSuccessAtMillis] forward, and callers invoke it once they have parsed a
     * usable value out of the payload - never because the HTTP status was 200.
     */
    fun recordSuccess(providerId: String, nowMillis: Long = clock()) {
        records.compute(providerId) { _, previous ->
            val base = previous ?: ProviderHealthRecord(providerId = providerId)
            base.copy(
                lastSuccessAtMillis = nowMillis,
                // A success clears the cooldown: the provider is demonstrably reachable again.
                cooldownUntilMillis = 0L,
                cooldownReason = null,
                consecutiveUnreachable = 0
            )
        }
        successesThisCycle.add(providerId)
    }

    /**
     * Notes that [providerId] failed at the **connection** level in this cycle (see
     * [isConnectionLevelFailure]): the resolver had no answer, the socket was refused or reset, or TLS could not
     * be negotiated. When every unreachable provider of a cycle failed that way and nothing succeeded, the
     * connection is broken rather than the providers.
     *
     * A timeout is deliberately not recorded here: a provider that is merely slow (or a filtered foreign host
     * that black-holes) must never be able to declare the whole network dead.
     */
    fun recordConnectionFailure(providerId: String) {
        connectionFailuresThisCycle.add(providerId)
    }

    /**
     * Starts a refresh cycle. Called by the refresh pipeline before it touches any provider.
     *
     * The bookkeeping is per process, not per caller: if an in-app refresh and a widget sync overlap, the
     * worst case is that the OFFLINE verdict is not reached and the failures stay UNREACHABLE - which is
     * exactly the conservative answer, never a wrongly sidelined provider.
     */
    fun beginCycle() {
        unreachableThisCycle.clear()
        connectionFailuresThisCycle.clear()
        successesThisCycle.clear()
    }

    /**
     * Ends a refresh cycle and decides whether its failures belong to the providers or to the connection.
     *
     * @param deviceOnline result of the platform connectivity check. When it is false - or when every
     * provider that failed in this cycle failed at the connection level (DNS, refused or reset socket, TLS) and
     * nothing succeeded - those failures are relabelled [ProviderFailureKind.OFFLINE], their strike counter is
     * reset and a short window opened by those strikes is dropped: a broken connection is neither the provider's
     * fault nor a reason to keep it sidelined. A [ProviderFailureKind.BLOCKED] window is never touched here.
     */
    fun finishCycle(deviceOnline: Boolean) {
        val connectionOnly = unreachableThisCycle.isNotEmpty() &&
            successesThisCycle.isEmpty() &&
            unreachableThisCycle.all { it in connectionFailuresThisCycle }
        if (!deviceOnline || connectionOnly) {
            unreachableThisCycle.forEach { providerId ->
                records.computeIfPresent(providerId) { _, previous ->
                    if (previous.lastFailureKind != ProviderFailureKind.UNREACHABLE) {
                        previous
                    } else {
                        val strikeWindow = previous.cooldownReason == ProviderFailureKind.UNREACHABLE
                        previous.copy(
                            lastFailureKind = ProviderFailureKind.OFFLINE,
                            consecutiveUnreachable = 0,
                            cooldownUntilMillis = if (strikeWindow) 0L else previous.cooldownUntilMillis,
                            cooldownReason = if (strikeWindow) null else previous.cooldownReason
                        )
                    }
                }
            }
        }
        beginCycle()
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

    /**
     * Records the verdict for a payload that has already been parsed. A 200 that carries a block page, an
     * empty body or a payload without a single usable point is *not* a success: it keeps its reason and
     * must not look like "we last received something a second ago".
     */
    fun recordParsedPayload(providerId: String, raw: String, usable: Boolean) {
        if (usable) {
            recordSuccess(providerId)
        } else {
            recordUnusablePayload(providerId, raw)
        }
    }

    /**
     * A 429. The provider is left alone for the window its `Retry-After` asked for (see
     * [ProviderCooldownPolicy.rateLimitCooldownMillis]); like a block, a manual refresh may spend one bypass
     * attempt per [ProviderCooldownPolicy.MANUAL_OVERRIDE_MIN_INTERVAL_MILLIS].
     */
    fun recordRateLimited(providerId: String, retryAfter: String?, nowMillis: Long = clock()) {
        recordFailure(
            providerId = providerId,
            kind = ProviderFailureKind.RATE_LIMITED,
            nowMillis = nowMillis,
            cooldownMillis = ProviderCooldownPolicy.rateLimitCooldownMillis(retryAfter, nowMillis)
        )
    }

    /**
     * @param cooldownMillis window to open instead of [ProviderCooldownPolicy.cooldownMillisFor] for [kind]
     * (used for a 429's `Retry-After`); still capped at [ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS].
     */
    fun recordFailure(
        providerId: String,
        kind: ProviderFailureKind,
        nowMillis: Long = clock(),
        cooldownMillis: Long? = null
    ) {
        val blockWindow = cooldownMillis ?: ProviderCooldownPolicy.cooldownMillisFor(kind)
        // A strike is a *cycle* lost to unreachability, not a request: one cycle sends several requests to the
        // same provider (quotes, history, one order book per symbol), and counting each of them would open the
        // window inside a single cycle. Only the first UNREACHABLE of a provider in a cycle adds a strike.
        val firstUnreachableThisCycle =
            kind == ProviderFailureKind.UNREACHABLE && unreachableThisCycle.add(providerId)
        records.compute(providerId) { _, previous ->
            val base = previous ?: ProviderHealthRecord(providerId = providerId)
            val strikes = when {
                kind != ProviderFailureKind.UNREACHABLE -> 0
                firstUnreachableThisCycle -> base.consecutiveUnreachable + 1
                else -> base.consecutiveUnreachable
            }
            val strikeWindow = kind == ProviderFailureKind.UNREACHABLE &&
                strikes >= ProviderCooldownPolicy.unreachableStrikesBeforeCooldown(providerId)
            val windowMillis = when {
                blockWindow > 0L -> blockWindow
                strikeWindow -> ProviderCooldownPolicy.UNREACHABLE_COOLDOWN_MILLIS
                else -> 0L
            }
            base.copy(
                lastFailureAtMillis = nowMillis,
                lastFailureKind = kind,
                consecutiveUnreachable = strikes,
                // A fresh refusal re-arms the window from now, so a failed manual override does not leave
                // a stale, almost-expired cooldown behind.
                cooldownUntilMillis = if (windowMillis > 0L) {
                    (nowMillis + windowMillis).coerceAtMost(nowMillis + ProviderCooldownPolicy.MAX_COOLDOWN_MILLIS)
                } else {
                    base.cooldownUntilMillis
                },
                cooldownReason = if (windowMillis > 0L) kind else base.cooldownReason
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

    /**
     * Merges persisted records into memory instead of overwriting them.
     *
     * More than one writer shares this registry: the in-app refresh persists a snapshot, the widget sync
     * restores in the same process, and history fetches record health without persisting at all. Installing
     * the stored copy blindly would resurrect a cooldown that a newer success has already cleared and
     * sideline a source that is demonstrably fine. The record whose latest event is newer wins, and no
     * success timestamp is ever dropped.
     */
    fun restore(stored: Collection<ProviderHealthRecord>) {
        stored.forEach { incoming ->
            if (incoming.providerId.isBlank()) return@forEach
            records.compute(incoming.providerId) { _, existing ->
                if (existing == null) incoming else merge(existing, incoming)
            }
        }
    }

    private fun merge(a: ProviderHealthRecord, b: ProviderHealthRecord): ProviderHealthRecord {
        val aEvent = maxOf(a.lastSuccessAtMillis, a.lastFailureAtMillis)
        val bEvent = maxOf(b.lastSuccessAtMillis, b.lastFailureAtMillis)
        val newer = if (bEvent > aEvent) b else a
        val older = if (newer === b) a else b
        val successAt = maxOf(a.lastSuccessAtMillis, b.lastSuccessAtMillis)
        val failureAt = maxOf(a.lastFailureAtMillis, b.lastFailureAtMillis)
        val stillCooling = successAt < failureAt
        return newer.copy(
            lastSuccessAtMillis = successAt,
            lastFailureAtMillis = failureAt,
            lastFailureKind = newer.lastFailureKind ?: older.lastFailureKind,
            // A window only survives while the refusal that opened it is still the most recent event.
            cooldownUntilMillis = if (stillCooling) newer.cooldownUntilMillis else 0L,
            cooldownReason = if (stillCooling) newer.cooldownReason else null,
            consecutiveUnreachable = if (stillCooling) newer.consecutiveUnreachable else 0
        )
    }

    /**
     * Drops bypass grants this cycle did not spend. A grant belongs to the tap that created it: an unspent
     * one must never be silently spent by a later background cycle.
     */
    fun clearManualAttempts() {
        manualAttempts.clear()
    }

    fun snapshot(): List<ProviderHealthRecord> = records.values.sortedBy { it.providerId }

    fun reset() {
        records.clear()
        manualAttempts.clear()
        lastManualGrantAtMillis = Long.MIN_VALUE / 2
        beginCycle()
    }

    companion object {
        /**
         * How many *different* providers must fail at DNS in one cycle, with nothing succeeding, before the
         * cycle is treated as "the connection is down" rather than "these providers are down".
         *
         * Three, not one: a single DNS failure is a provider (or one bad lookup), and the app must never stop
         * asking the others because of it. The 65-hour report's bad minutes have exactly this shape - four of
         * the six minutes with instant failures hit all three exchanges at once, and in four of them nothing
         * succeeded at all.
         */
        const val NETWORK_DOWN_CONNECTION_FAILURES: Int = 3

        /**
         * True when [cause] is evidence about the **connection**, not about the provider: the resolver had no
         * answer, the socket was refused or reset, or TLS could not be negotiated.
         *
         * Deliberately excluded:
         * - `SocketTimeoutException` (and any other `InterruptedIOException`): a slow provider and a filtered
         *   foreign host both look like this, so it says nothing about the device's own connection.
         * - a bare `IOException`: unknown origin, so it must not accuse the network.
         *
         * `ConnectException` is a `SocketException`, so it is named first to keep the intent visible rather than
         * relying on the parent branch.
         */
        fun isConnectionLevelFailure(cause: Throwable): Boolean = when (cause) {
            is SocketTimeoutException -> false
            is UnknownHostException, is ConnectException, is SSLException, is SocketException -> true
            else -> false
        }
    }
}

/**
 * Process-wide registry. The public identifier strings are the ones the breakdown sheet already shows,
 * so a recorded failure lines up with the row a user sees.
 */
object ProviderHealth {
    const val WALLEX = "Wallex"
    const val BITPIN = "Bitpin"
    const val NOBITEX = "Nobitex"

    /**
     * TGJU — the Iranian aggregate reference used for the **CBI gold coins** (not listed on any exchange) and for
     * **Brent** (not quoted by any exchange). Both come from one board request. Tracked exactly like the
     * exchanges so a block puts it into the same cooldown instead of costing a request every cycle.
     */
    const val TGJU = "TGJU"

    /**
     * The registry owned by the app's refresh pipeline. Instrumented/injected pipelines (and tests that
     * build their own transport) pass a registry explicitly instead of sharing this one, so an unrelated
     * background refresh can never sideline a provider for somebody else's requests.
     */
    val registry = ProviderHealthRegistry()
}

package ir.thepoo7an.chand.network.traffic

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Who asked for the traffic.
 *
 * An origin answers "why did this request happen", which the URL cannot: the same market endpoint is
 * fetched by the screen, by a home-screen widget and by the alert worker. It is attached at the entry point
 * that knows the answer and travels with the coroutine, so every call underneath it - the providers, the
 * cross-rate mirrors, the live config - carries the right origin without passing a parameter down five
 * layers.
 */
enum class TrafficOrigin {
    /** The on-screen list's own timer. */
    FOREGROUND_REFRESH,

    /** A home-screen widget repaint or the widget worker. */
    WIDGET_SYNC,

    /** The 15-minute alert worker. */
    ALERT_CHECK,

    /** A chart opening, a range change or a retry of one. */
    CHART_HISTORY,

    /** Fetching the signed live config. */
    LIVE_CONFIG,

    /** The "is there a newer build" lookup. */
    UPDATE_CHECK,

    /** The APK transfer itself. */
    UPDATE_DOWNLOAD,

    /** The user asked: pull-to-refresh, a retry tap, an explicit chart load. */
    USER_MANUAL,

    /**
     * A **debug-only** provider probe: one request per provider, fired on purpose from a debug build.
     *
     * It exists so a field test can sample every provider in conditions the app would otherwise never reach:
     * the second and third links of a fallback chain (Bitpin candles, Nobitex history) are only called after
     * Wallex already failed, which is why a 65-hour report saw them 100 % failed and still could not say
     * whether they work when the network is fine. A release build never produces this value.
     */
    PROVIDER_PROBE
}

/**
 * The logical work an operation measures.
 *
 * One operation is one *thing the app decided to do* - a market cycle, a chart load - and it may make zero,
 * one or a dozen HTTP calls, each of which may itself follow redirects. Counting operations, calls and
 * redirect hops separately is the whole point: an operation that made 12 calls that each followed 1 redirect
 * is 1 operation, 12 calls and 12 hops, not 13 of anything.
 */
enum class TrafficOperationKind {
    /** One full market refresh cycle (all providers, extras, widget repaint). */
    MARKET_REFRESH,

    /** One chart series load (includes the cross-rate calls a fiat series needs). */
    HISTORY_LOAD,

    /** One attempt to fetch and apply the signed live config. */
    LIVE_CONFIG_SYNC,

    /** One update check (the release lookup, possibly the release list). */
    UPDATE_CHECK,

    /** One APK transfer. */
    UPDATE_DOWNLOAD,

    /** One widget sync cycle that reached the network. */
    WIDGET_SYNC,

    /** One debug-only provider probe run (see [TrafficOrigin.PROVIDER_PROBE]); never in a release build. */
    PROVIDER_PROBE
}

enum class TrafficOperationOutcome { COMPLETED, FAILED, CANCELLED }

/**
 * One logical operation, as measured.
 *
 * [callCount] and [redirectHops] are the calls that carried this operation's id. A call that was made
 * outside our own request building (the Retrofit release lookup) is attributed by origin only and is not
 * linked here, so [callCount] is "linked calls", never an estimate.
 */
data class TrafficOperationSample(
    val id: Long,
    val kind: TrafficOperationKind,
    val origin: TrafficOrigin?,
    val outcome: TrafficOperationOutcome,
    val durationMillis: Long,
    val callCount: Int,
    val redirectHops: Int,
    val encodedBodyBytes: Long,
    val decodedBodyBytes: Long,
    val startedAtEpochMillis: Long
)

/**
 * A logical operation in flight (see [TrafficContext.withOperation]).
 *
 * It aggregates the calls that carry its id and emits exactly one [TrafficOperationSample] when it ends.
 * All methods are best-effort: with no sink installed nothing is registered and [finish] does nothing.
 */
class TrafficOperation internal constructor(
    val id: Long,
    val kind: TrafficOperationKind,
    val origin: TrafficOrigin?
) {
    private val startedAtEpochMillis = System.currentTimeMillis()
    private val startedNanos = System.nanoTime()
    private val calls = AtomicLong(0L)
    private val hops = AtomicLong(0L)
    private val encoded = AtomicLong(0L)
    private val decoded = AtomicLong(0L)
    private val finished = AtomicBoolean(false)

    internal fun addCall(sample: NetworkTrafficSample) {
        if (finished.get()) return
        calls.incrementAndGet()
        hops.addAndGet(sample.redirectHops.toLong())
        encoded.addAndGet(sample.encodedBodyBytes)
        decoded.addAndGet(sample.decodedBodyBytes)
    }

    internal fun toSample(outcome: TrafficOperationOutcome) = TrafficOperationSample(
        id = id,
        kind = kind,
        origin = origin,
        outcome = outcome,
        durationMillis = (System.nanoTime() - startedNanos) / 1_000_000L,
        callCount = calls.get().toInt(),
        redirectHops = hops.get().toInt(),
        encodedBodyBytes = encoded.get(),
        decodedBodyBytes = decoded.get(),
        startedAtEpochMillis = startedAtEpochMillis
    )

    /** Ends the operation and emits its one record. Calling it twice is a no-op. */
    fun finish(outcome: TrafficOperationOutcome = TrafficOperationOutcome.COMPLETED) {
        if (!finished.compareAndSet(false, true)) return
        TrafficOperations.finish(this, outcome)
    }
}

/**
 * The live operations, keyed by id.
 *
 * An id (not the origin) links a call to its operation: two widget syncs, two chart loads and a manual
 * refresh can be in flight at once, and byte counts must not be mixed between them.
 */
internal object TrafficOperations {

    private val nextId = AtomicLong(1L)
    private val active = ConcurrentHashMap<Long, TrafficOperation>()

    fun begin(kind: TrafficOperationKind, origin: TrafficOrigin?): TrafficOperation {
        val operation = TrafficOperation(nextId.getAndIncrement(), kind, origin)
        // With measurement off, nothing is registered and the handle costs one allocation per operation.
        if (NetworkTrafficRecorder.isEnabled) active[operation.id] = operation
        return operation
    }

    /** Feeds one finished call into its operation, if that operation is still open. */
    fun onCall(sample: NetworkTrafficSample) {
        val id = sample.operationId ?: return
        active[id]?.addCall(sample)
    }

    fun finish(operation: TrafficOperation, outcome: TrafficOperationOutcome) {
        active.remove(operation.id, operation)
        if (!NetworkTrafficRecorder.isEnabled) return
        NetworkTrafficRecorder.recordOperation(operation.toSample(outcome))
    }
}

/** Carries [TrafficOrigin] through suspend calls, Workers and deduplicated blocks. */
internal class TrafficOriginElement(val origin: TrafficOrigin) :
    AbstractCoroutineContextElement(TrafficOriginElement) {
    companion object Key : CoroutineContext.Key<TrafficOriginElement>
}

/** Carries the in-flight [TrafficOperation] so the transport can stamp its id on every call. */
internal class TrafficOperationElement(val operation: TrafficOperation) :
    AbstractCoroutineContextElement(TrafficOperationElement) {
    companion object Key : CoroutineContext.Key<TrafficOperationElement>
}

/**
 * Attaches an origin or an operation to a coroutine.
 *
 * Never wraps anything else: no timing, no scheduling, no retry, no behaviour. The transport reads the
 * elements when it builds a request, so a value that is not in scope is simply absent from the sample
 * instead of being guessed.
 */
object TrafficContext {

    /** The origin in scope, or `null` when the caller did not declare one. */
    suspend fun origin(): TrafficOrigin? = currentCoroutineContext()[TrafficOriginElement]?.origin

    /** The id of the operation in scope, or `null`. */
    suspend fun operationId(): Long? = currentCoroutineContext()[TrafficOperationElement]?.operation?.id

    /** Runs [block] with [origin] in scope. */
    suspend fun <T> withOrigin(origin: TrafficOrigin, block: suspend () -> T): T =
        withContext(TrafficOriginElement(origin)) { block() }

    /**
     * Runs [block] as one logical operation: it is timed, the calls it makes are attributed to it, and it
     * produces exactly one record. [origin] is also put in scope, so the calls inherit it.
     */
    suspend fun <T> withOperation(
        kind: TrafficOperationKind,
        origin: TrafficOrigin?,
        block: suspend (TrafficOperation) -> T
    ): T {
        val operation = TrafficOperations.begin(kind, origin)
        val element: CoroutineContext = if (origin != null) {
            TrafficOriginElement(origin) + TrafficOperationElement(operation)
        } else {
            TrafficOperationElement(operation)
        }
        val outcome: TrafficOperationOutcome
        try {
            val result = withContext(element) { block(operation) }
            outcome = TrafficOperationOutcome.COMPLETED
            operation.finish(outcome)
            return result
        } catch (ce: CancellationException) {
            operation.finish(TrafficOperationOutcome.CANCELLED)
            throw ce
        } catch (t: Throwable) {
            operation.finish(TrafficOperationOutcome.FAILED)
            throw t
        }
    }
}

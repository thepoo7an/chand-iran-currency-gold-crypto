package ir.thepoo7an.chand.network.traffic

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Call

/** The default: measuring is off, not "on with nowhere to write". */
object NoopTrafficEventSink : TrafficEventSink {
    override fun onEvent(event: TrafficEvent) = Unit
}

/**
 * The switch and the entry point of network measurement.
 *
 * **Off unless something installs a sink.** While no sink is installed [isEnabled] is `false`, the
 * counting interceptor does not wrap any response body, no operation is registered, the event listener
 * keeps only its own fields, and a counter is one volatile read. The app installs
 * [ir.thepoo7an.chand.network.traffic.ledger.TrafficLedger] from `ChandApplication.onCreate`, so this is
 * the state of a process whose ledger failed to start - and of every unit test that does not install a
 * sink. This object itself never writes anything to disk.
 *
 * **Strictly best-effort.** [record], [recordOperation] and [count] swallow every failure: a broken or slow
 * sink must never change a response, fail a price refresh or add latency to a call. They are called after
 * the fact (a call has ended, an operation has returned, a decision has been taken), so even a throwing sink
 * cannot corrupt the payload the caller is about to read or the price the user is about to see.
 */
object NetworkTrafficRecorder {

    private val noop: TrafficEventSink = NoopTrafficEventSink

    @Volatile
    private var sink: TrafficEventSink = noop

    /** `true` only while a real sink is installed (the transport then does the extra bookkeeping). */
    val isEnabled: Boolean get() = sink !== noop

    /** Installs [next] as the destination of every measured fact. */
    fun install(next: TrafficEventSink) {
        sink = next
    }

    /** Back to the shipped state: no bookkeeping, no sink. */
    fun uninstall() {
        sink = noop
    }

    /**
     * Records one app-level decision (a cache hit, a skipped sync, a single-flight leader…) for [origin].
     *
     * [origin] is passed explicitly rather than read from a coroutine context because half of these
     * decisions happen where the origin is a constant (the widget sync is always [TrafficOrigin.WIDGET_SYNC]).
     */
    fun count(counter: TrafficCounter, origin: TrafficOrigin?) {
        val target = sink
        if (target === noop) return
        try {
            target.onEvent(TrafficEvent.Counter(counter, origin))
        } catch (_: Throwable) {
            // Best-effort by contract.
        }
    }

    internal fun record(sample: NetworkTrafficSample) {
        val target = sink
        if (target === noop) return
        try {
            TrafficOperations.onCall(sample)
            target.onEvent(TrafficEvent.Call(sample))
        } catch (_: Throwable) {
            // Best-effort by contract: measurement may fail, the network call already succeeded or failed
            // on its own terms and must not be affected by it.
        }
    }

    internal fun recordOperation(record: TrafficOperationSample) {
        val target = sink
        if (target === noop) return
        try {
            target.onEvent(TrafficEvent.Operation(record))
        } catch (_: Throwable) {
            // Best-effort by contract.
        }
    }
}

/**
 * One call, shared by the two halves of the measurement.
 *
 * The encoded bytes, the status and the call's end come from the [okhttp3.EventListener]; the decoded
 * bytes come from the interceptor's body wrapper, which lives further up the chain. They cannot report
 * independently without either double-counting the call or reporting it before its body was read, so this
 * object joins them:
 *
 * - the listener hands in the finished call as a sample whose decoded count is still zero
 *   ([onCallFinished]);
 * - the wrapper marks the body as wrapped ([onBodyWrapped]) or absent ([onBodyAbsent]) and, once the body
 *   is closed or read to its end, as finished ([onBodyFinished]) - that is the moment the decoded count and
 *   the [BodyReadState] are final;
 * - whichever half arrives second emits the single sample.
 *
 * This ordering matters and is not an accident of timing: OkHttp fires `callEnd` *inside* the read that
 * completes the body (the exchange completes the response source, which notifies the listener before the
 * bytes are handed back up to us), so a listener that reported on its own would always be one read behind.
 * A call whose body is never closed emits nothing - which is also a call that leaks its connection.
 */
internal class CallTrafficState {

    private val decoded = AtomicLong(0L)
    private val reported = AtomicBoolean(false)

    @Volatile
    private var finishedCall: NetworkTrafficSample? = null

    @Volatile
    private var sawResponse = false

    @Volatile
    private var bodyAbsent = false

    @Volatile
    private var bodyWrapped = false

    @Volatile
    private var bodyExpectedEmpty = false

    @Volatile
    private var bodyFinished = false

    @Volatile
    private var sawEndOfStream = false

    val decodedBodyBytes: Long get() = decoded.get()

    fun addDecodedBytes(count: Long) {
        if (count > 0L) decoded.addAndGet(count)
    }

    /** Response headers arrived; a body (or the absence of one) is now knowable. */
    fun onResponseArrived() {
        sawResponse = true
    }

    /** The body stream ended: a body that ended without a byte is empty, not unread. */
    fun onBodyEndOfStream() {
        sawEndOfStream = true
    }

    /** The response carried no body object at all. */
    fun onBodyAbsent() {
        bodyAbsent = true
    }

    /** The interceptor wrapped this call's response body, so its end is still to come. */
    fun onBodyWrapped(contentLength: Long) {
        bodyWrapped = true
        bodyExpectedEmpty = contentLength == 0L
    }

    /** The body was closed or read to its end: from here on the decoded count is final. */
    fun onBodyFinished() {
        bodyFinished = true
        flush()
    }

    /** The call itself ended. [sample] carries everything except the decoded count and the body state. */
    fun onCallFinished(sample: NetworkTrafficSample) {
        finishedCall = sample
        flush()
    }

    private fun flush() {
        val sample = finishedCall ?: return
        if (bodyWrapped && !bodyFinished) return
        if (!reported.compareAndSet(false, true)) return
        val decodedBytes = decoded.get()
        NetworkTrafficRecorder.record(
            sample.copy(
                decodedBodyBytes = decodedBytes,
                bodyState = bodyState(decodedBytes)
            )
        )
    }

    private fun bodyState(decodedBytes: Long): BodyReadState = when {
        !sawResponse || bodyAbsent -> BodyReadState.ABSENT
        decodedBytes > 0L -> BodyReadState.READ
        sawEndOfStream || bodyExpectedEmpty -> BodyReadState.EMPTY
        bodyWrapped -> BodyReadState.UNREAD
        else -> BodyReadState.UNKNOWN
    }
}

/**
 * Looks a call up while it is in flight.
 *
 * Entries are removed when the call ends; [MAX_TRACKED_CALLS] is a belt-and-braces cap so a call whose
 * terminal event never fires cannot grow the map forever.
 */
internal object TrafficCallRegistry {

    private const val MAX_TRACKED_CALLS = 128

    private val states = ConcurrentHashMap<Call, CallTrafficState>()

    /** Attaches [state] to [call] unless another half already did. */
    fun register(call: Call, state: CallTrafficState) {
        if (!NetworkTrafficRecorder.isEnabled) return
        if (states.size >= MAX_TRACKED_CALLS) states.clear()
        states.putIfAbsent(call, state)
    }

    /**
     * The state for [call], creating one when the listener has not registered it yet.
     *
     * The interceptor and the listener run on different threads and OkHttp does not promise which of them
     * reaches the call first, so neither may assume the other went first: the first one to arrive wins and
     * the second attaches to the same object.
     */
    fun stateFor(call: Call): CallTrafficState? {
        if (!NetworkTrafficRecorder.isEnabled) return null
        states[call]?.let { return it }
        val created = CallTrafficState()
        return states.putIfAbsent(call, created) ?: created
    }

    fun unregister(call: Call) {
        states.remove(call)
    }
}

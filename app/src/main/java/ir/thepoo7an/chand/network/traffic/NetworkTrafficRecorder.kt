package ir.thepoo7an.chand.network.traffic

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Call

/** Where measured calls go. Implementations must be fast and must never throw. */
fun interface NetworkTrafficSink {
    fun onSample(sample: NetworkTrafficSample)
}

/** The default: measuring is off, not "on with nowhere to write". */
object NoopNetworkTrafficSink : NetworkTrafficSink {
    override fun onSample(sample: NetworkTrafficSample) = Unit
}

/**
 * The switch and the entry point of network measurement.
 *
 * **Off unless something installs a sink.** While no sink is installed [isEnabled] is `false`, the
 * counting interceptor does not wrap any response body, the event listener keeps no per-call state, and
 * the cost is one volatile read per call. That is the state the app ships in until a later stage wires a
 * real sink; nothing is written to disk here.
 *
 * **Strictly best-effort.** [record] swallows every failure: a broken or slow sink must never change a
 * response, fail a price refresh or add latency to a call. It is called after the call and its body ended,
 * so even a throwing sink cannot corrupt the payload the caller is about to read.
 */
object NetworkTrafficRecorder {

    private val noop: NetworkTrafficSink = NoopNetworkTrafficSink

    @Volatile
    private var sink: NetworkTrafficSink = noop

    /** `true` only while a real sink is installed (the transport then does the extra bookkeeping). */
    val isEnabled: Boolean get() = sink !== noop

    /** Installs [next] as the destination of every measured call. */
    fun install(next: NetworkTrafficSink) {
        sink = next
    }

    /** Back to the shipped state: no bookkeeping, no sink. */
    fun uninstall() {
        sink = noop
    }

    internal fun record(sample: NetworkTrafficSample) {
        val target = sink
        if (target === noop) return
        try {
            target.onSample(sample)
        } catch (_: Throwable) {
            // Best-effort by contract: measurement may fail, the network call already succeeded or failed
            // on its own terms and must not be affected by it.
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
 * - the wrapper marks the body as wrapped ([onBodyWrapped]) and, once the body is closed or read to its
 *   end, as finished ([onBodyFinished]) - that is the moment the decoded count is final;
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
    private var bodyWrapped = false

    @Volatile
    private var bodyFinished = false

    val decodedBodyBytes: Long get() = decoded.get()

    fun addDecodedBytes(count: Long) {
        if (count > 0L) decoded.addAndGet(count)
    }

    /** The interceptor wrapped this call's response body, so its end is still to come. */
    fun onBodyWrapped() {
        bodyWrapped = true
    }

    /** The body was closed or read to its end: from here on the decoded count is final. */
    fun onBodyFinished() {
        bodyFinished = true
        flush()
    }

    /** The call itself ended. [sample] carries everything except the decoded count. */
    fun onCallFinished(sample: NetworkTrafficSample) {
        finishedCall = sample
        flush()
    }

    private fun flush() {
        val sample = finishedCall ?: return
        if (bodyWrapped && !bodyFinished) return
        if (!reported.compareAndSet(false, true)) return
        NetworkTrafficRecorder.record(sample.copy(decodedBodyBytes = decoded.get()))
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

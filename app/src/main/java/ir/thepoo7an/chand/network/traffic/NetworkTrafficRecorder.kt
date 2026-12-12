package ir.thepoo7an.chand.network.traffic

import java.util.concurrent.ConcurrentHashMap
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
 * response, fail a price refresh or add latency to a call. It is called from OkHttp's threads *after* the
 * call ended, so even a throwing sink cannot corrupt the payload the caller is about to read.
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
 * The decoded bytes one in-flight call has produced so far.
 *
 * The encoded count lives in the call's [okhttp3.EventListener]; the decoded count can only be observed
 * where the application reads the body, i.e. in an interceptor. Both are joined into one
 * [NetworkTrafficSample] by the listener when the call ends, so one call is always exactly one sample.
 */
internal class CallTrafficState {
    private val decoded = AtomicLong(0L)

    fun addDecodedBytes(count: Long) {
        if (count > 0L) decoded.addAndGet(count)
    }

    val decodedBodyBytes: Long get() = decoded.get()
}

/**
 * Looks a call up while it is in flight.
 *
 * Entries are created by the event listener and removed when the call ends; [MAX_TRACKED_CALLS] is a
 * belt-and-braces cap so a call whose terminal event never fires (a badly behaved sink, a cancelled
 * process) cannot grow the map forever.
 */
internal object TrafficCallRegistry {

    private const val MAX_TRACKED_CALLS = 128

    private val states = ConcurrentHashMap<Call, CallTrafficState>()

    fun register(call: Call, state: CallTrafficState) {
        if (!NetworkTrafficRecorder.isEnabled) return
        if (states.size >= MAX_TRACKED_CALLS) states.clear()
        // Never replace a state another half already attached: both halves must end up with the same object.
        states.putIfAbsent(call, state)
    }

    /**
     * The state for [call], creating one when the listener has not registered it yet.
     *
     * The interceptor and the listener run on different threads and OkHttp does not promise which of them
     * reaches the call first, so neither may assume the other went first: the first one to arrive wins and
     * the second one attaches to the same object.
     */
    fun stateFor(call: Call): CallTrafficState? {
        if (!NetworkTrafficRecorder.isEnabled) return null
        states[call]?.let { return it }
        val created = CallTrafficState()
        return states.putIfAbsent(call, created) ?: created
    }

    fun stateOf(call: Call): CallTrafficState? = states[call]

    fun unregister(call: Call) {
        states.remove(call)
    }

    internal val debugSize: Int get() = states.size
}

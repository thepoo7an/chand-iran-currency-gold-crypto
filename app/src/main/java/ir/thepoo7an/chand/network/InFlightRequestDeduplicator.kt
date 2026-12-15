package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import ir.thepoo7an.chand.network.traffic.TrafficOperationElement
import ir.thepoo7an.chand.network.traffic.TrafficOriginElement
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single-flight coordinator that coalesces concurrent identical in-flight async operations
 * under [key] into a single underlying execution.
 *
 * - Concurrent callers await the same shared [Deferred].
 * - Cancelling one waiter does not cancel the work for other active waiters; the underlying
 *   [Deferred] is cancelled only if all waiters cancel before completion.
 * - Entries are removed immediately upon completion so subsequent requests are never stale-cached.
 * - The block runs in a shared scope, which would silently drop the caller's coroutine context. The traffic
 *   origin and the logical operation are therefore carried over explicitly: the requests a joined cycle
 *   makes belong to the caller that started it, and its bytes must not be attributed to whoever joined.
 */
class InFlightRequestDeduplicator<K : Any, V> {

    private class Entry<V>(
        val deferred: Deferred<V>,
        val waiters: AtomicInteger = AtomicInteger(0)
    )

    private val lock = Any()
    private val inFlight = ConcurrentHashMap<K, Entry<V>>()
    private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun execute(
        key: K,
        block: suspend () -> V
    ): V {
        val callerContext = currentCoroutineContext()
        val trafficContext = (callerContext[TrafficOriginElement] ?: EmptyCoroutineContext) +
            (callerContext[TrafficOperationElement] ?: EmptyCoroutineContext)
        val trafficOrigin = callerContext[TrafficOriginElement]?.origin
        val entry = synchronized(lock) {
            val existing = inFlight[key]?.takeIf { !it.deferred.isCompleted && !it.deferred.isCancelled }
            if (existing != null) {
                existing.waiters.incrementAndGet()
                NetworkTrafficRecorder.count(TrafficCounter.DEDUPE_WAITER, trafficOrigin)
                existing
            } else {
                // Count the leader *before* the work starts. The block runs on Dispatchers.IO and can record its
                // own counters (a fetch, a skip) before this line is reached, which made the ledger order - and
                // the tests that pin it - depend on thread timing.
                NetworkTrafficRecorder.count(TrafficCounter.DEDUPE_LEADER, trafficOrigin)
                lateinit var created: Entry<V>
                val deferred = sharedScope.async(trafficContext) {
                    try {
                        block()
                    } finally {
                        synchronized(lock) {
                            inFlight.remove(key, created)
                        }
                    }
                }
                created = Entry(deferred = deferred, waiters = AtomicInteger(1))
                inFlight[key] = created
                created
            }
        }

        return try {
            entry.deferred.await()
        } finally {
            synchronized(lock) {
                val remaining = entry.waiters.decrementAndGet()
                if (remaining <= 0 && !entry.deferred.isCompleted) {
                    inFlight.remove(key, entry)
                    entry.deferred.cancel()
                }
            }
        }
    }

    internal fun activeCount(): Int = inFlight.size
}

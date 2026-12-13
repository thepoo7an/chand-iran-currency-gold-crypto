package ir.thepoo7an.chand.network.traffic.ledger

import ir.thepoo7an.chand.network.traffic.TrafficEvent
import ir.thepoo7an.chand.network.traffic.TrafficEventSink
import ir.thepoo7an.chand.util.AppLog
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The bridge between the measurement (which runs on OkHttp's threads and on every refresh coroutine) and the
 * ledger on disk: a bounded queue, one writer, and a batch per flush.
 *
 * **The sink never touches the disk.** [sink] is called inside the network stack's own callbacks; doing IO
 * there would add latency to a price refresh and could stall an OkHttp dispatcher thread. It only builds a
 * record, stamps it with `(sessionId, seq)`, and offers it to the queue. If the queue is full the record is
 * dropped and counted - a measurement must never slow down or fail the thing it measures.
 *
 * **One writer, batches.** A single coroutine drains the queue (up to
 * [TrafficLedgerPolicy.MAX_BATCH_RECORDS] records, or after [TrafficLedgerPolicy.FLUSH_INTERVAL_MS]) and
 * appends it with one `write` + `fsync` per shard. That is the difference between a few IO operations a
 * second and one per HTTP call.
 *
 * **Failure is a reported fact.** [stats] distinguishes "written" from "could not write" from "chose not to
 * keep" (queue full, size cap), and only [TrafficLedgerStats.writtenRecords] means "on disk".
 */
class TrafficLedgerRecorder(
    private val store: TrafficLedgerStore,
    private val scope: CoroutineScope,
    /** Identifies this process run; with [seq] it makes a record unique across restarts. */
    private val sessionId: Long = System.currentTimeMillis(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    private val queue = Channel<Queued>(capacity = TrafficLedgerPolicy.QUEUE_CAPACITY)
    private val nextSeq = AtomicLong(1L)

    /**
     * Serialises "assign a sequence number and enqueue", and nothing else.
     *
     * Several network threads can report at the same moment. Without this lock a record with a lower sequence
     * could be enqueued after a higher one, and the shard would no longer be chronological even though every
     * record in it is. The lock covers one record build and a non-blocking `trySend`; it never waits for IO,
     * so it cannot delay a call.
     */
    private val ordering = Any()
    private val writeLock = Mutex()
    private val state = MutableStateFlow(TrafficLedgerStats())

    @Volatile
    private var writer: Job? = null

    @Volatile
    private var lastPrunedDay: String? = null

    /** What has actually happened to the measurements so far. */
    val stats: StateFlow<TrafficLedgerStats> = state.asStateFlow()

    /** The sink to hand to `NetworkTrafficRecorder.install`. Never blocks, never throws. */
    val sink: TrafficEventSink = TrafficEventSink { event -> offer(event) }

    /** Starts the writer and the first retention pass. Calling it twice is a no-op. */
    fun start() {
        if (writer != null) return
        writer = scope.launch {
            runCatching { pruneIfDayChanged() }
                .onFailure { AppLog.w("Traffic ledger retention pass failed", it) }
            drainLoop()
        }
    }

    /**
     * Builds the record for [event] and offers it to the writer.
     *
     * The sequence number is assigned here, before the queue, so a record's identity is decided at the moment
     * the event happens. `nowMillis` stamps a counter event (it has no payload of its own to carry a time).
     */
    internal fun offer(event: TrafficEvent) {
        try {
            val accepted = synchronized(ordering) {
                val record = TrafficLedgerRecords.from(
                    event = event,
                    sessionId = sessionId,
                    seq = nextSeq.getAndIncrement(),
                    nowMillis = clock()
                )
                queue.trySend(Queued.Record(record)).isSuccess
            }
            if (!accepted) recordDropped()
        } catch (t: Throwable) {
            // Best effort by contract: a measurement that cannot be turned into a record is not a network error.
            AppLog.w("Could not queue a traffic ledger record", t)
        }
    }

    /**
     * Returns once everything offered before this call is on disk (or has failed and been counted).
     *
     * The request is a barrier pushed through the *same* queue as the records, so it cannot overtake them and
     * cannot return while the writer still holds a batch it took but has not written yet - the race a plain
     * "drain the queue myself" flush has. If the writer is not running, or does not answer in time, the call
     * gives up instead of hanging; the records stay queued for the writer.
     */
    suspend fun flush() {
        if (writer == null) return
        val done = CompletableDeferred<Unit>()
        val enqueued = withTimeoutOrNull(TrafficLedgerPolicy.FLUSH_TIMEOUT_MS) {
            queue.send(Queued.Barrier(done))
            true
        } ?: false
        if (!enqueued) {
            AppLog.w("Traffic ledger: no room for a flush barrier", null)
            return
        }
        withTimeoutOrNull(TrafficLedgerPolicy.FLUSH_TIMEOUT_MS) { done.await() }
    }

    /**
     * Stops recording and waits until everything queued is on disk.
     *
     * Used by tests and by a deliberate shutdown. Cancelling the scope instead (see `TrafficLedger.stop`)
     * abandons whatever is still queued, which is acceptable only when measurement is being switched off.
     */
    suspend fun close() {
        queue.close()
        writer?.join()
        writer = null
    }

    private suspend fun drainLoop() {
        val batch = ArrayList<TrafficLedgerRecord>(TrafficLedgerPolicy.MAX_BATCH_RECORDS)
        var barrier: Queued.Barrier? = null
        while (true) {
            val received = withTimeoutOrNull(TrafficLedgerPolicy.FLUSH_INTERVAL_MS) { queue.receiveCatching() }
            if (received == null) continue // nothing queued within the window: stay idle instead of spinning
            var next: Queued? = received.getOrNull() ?: break // null: closed and drained
            // Fill one batch, but never step over a barrier: it means "everything offered before me is safe".
            while (next != null) {
                val item = next
                if (item is Queued.Barrier) {
                    barrier = item
                    next = null
                } else if (item is Queued.Record) {
                    batch += item.record
                    // Only pull another item when this one fits, so nothing is taken and then dropped.
                    next = if (batch.size < TrafficLedgerPolicy.MAX_BATCH_RECORDS) {
                        queue.tryReceive().getOrNull()
                    } else {
                        null
                    }
                }
            }
            writeLock.withLock { guarded("append") { persist(batch) } }
            batch.clear()
            barrier?.done?.complete(Unit)
            barrier = null
            pruneIfDayChanged()
        }
        // A closed queue cannot deliver new work, but a barrier already taken must still be answered.
        barrier?.done?.complete(Unit)
    }

    /**
     * Runs [block], logging a failure instead of letting it kill the writer.
     *
     * Without this a single unexpected throwable would end the only coroutine that writes anything, and the
     * ledger would go quiet for the rest of the process while still looking installed - the exact kind of
     * silent failure this feature must not have. Cancellation is rethrown, because that is a shutdown.
     */
    private suspend fun guarded(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w("Traffic ledger: $what failed", t)
            state.update { it.copy(failedWrites = it.failedWrites + 1) }
        }
    }

    /** Appends [batch] and folds the outcome into [stats]. Must be called under [writeLock]. */
    private suspend fun persist(batch: List<TrafficLedgerRecord>) {
        if (batch.isEmpty()) return
        val result = store.append(batch)
        if (result.rejectedAsDuplicate > 0) {
            state.update { it.copy(rejectedDuplicates = it.rejectedDuplicates + result.rejectedAsDuplicate) }
        }
        val failed = if (result.isFailure) {
            (batch.size - result.written - result.rejectedAsDuplicate - result.rejectedOverSizeCap).coerceAtLeast(0)
        } else {
            0
        }
        state.update {
            it.copy(
                writtenRecords = it.writtenRecords + result.written,
                failedWrites = it.failedWrites + failed,
                droppedSizeCap = it.droppedSizeCap + result.rejectedOverSizeCap,
                lastSuccessfulWriteAtMillis = if (result.written > 0) clock() else it.lastSuccessfulWriteAtMillis
            )
        }
    }

    private fun recordDropped() {
        state.update { it.copy(droppedQueueFull = it.droppedQueueFull + 1) }
    }

    /**
     * Retention, at most once per UTC day.
     *
     * The check is a string comparison against the day of [clock], so the cost on 99.99% of flushes is one
     * `shardName` call and one comparison.
     */
    private suspend fun pruneIfDayChanged() {
        val today = TrafficLedgerPolicy.shardName(clock())
        if (today == lastPrunedDay) return
        lastPrunedDay = today
        runCatching {
            val result = store.prune(clock())
            if (result.deletedShards.isNotEmpty()) {
                state.update { it.copy(prunedShards = it.prunedShards + result.deletedShards.size) }
            }
        }.onFailure { AppLog.w("Traffic ledger retention pass failed", it) }
    }

    /** What travels through [queue]: a record to write, or a request to report when writes are done. */
    private sealed interface Queued {
        class Record(val record: TrafficLedgerRecord) : Queued

        class Barrier(val done: CompletableDeferred<Unit>) : Queued
    }
}

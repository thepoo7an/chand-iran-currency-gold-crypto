package ir.thepoo7an.chand

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Waiting helpers for tests whose subject really does finish on another thread (DataStore's own IO scope,
 * `Dispatchers.IO` inside the repository, OkHttp's dispatcher threads).
 *
 * None of them waits for a fixed amount of time. A wait ends the moment its condition holds, and a
 * condition that never holds fails the test with a message instead of letting it carry on as if the
 * wait had succeeded - the old fixed-sleep loops returned silently at their deadline, so a test could
 * pass or fail on the assertion *after* the wait without ever saying the wait itself had timed out.
 */
internal object TestWaits {

    /** Generous on purpose: the deadline only matters when something is broken, never on a passing run. */
    const val DEFAULT_TIMEOUT_MILLIS: Long = 10_000L

    private const val FIRST_POLL_NANOS: Long = 1_000_000L // 1 ms
    private const val MAX_POLL_NANOS: Long = 16_000_000L // 16 ms

    /**
     * Bounded polling (the awaitility pattern) for state that has no callback to wait on.
     *
     * [pump] runs before every check; the ViewModel tests pass `testDispatcher.scheduler::runCurrent` so the
     * coroutines that resumed from a background thread get to run. Between checks the thread parks for a
     * short, growing interval (1 ms up to 16 ms) so the background work it waits for gets the CPU.
     */
    fun awaitUntil(
        description: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
        pump: () -> Unit = {},
        condition: () -> Boolean
    ) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var pollNanos = FIRST_POLL_NANOS
        while (true) {
            pump()
            if (condition()) return
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) break
            LockSupport.parkNanos(minOf(pollNanos, remaining))
            pollNanos = minOf(pollNanos * 2, MAX_POLL_NANOS)
        }
        pump()
        if (condition()) return
        throw AssertionError("Timed out after $timeoutMillis ms waiting for: $description")
    }
}

/**
 * A thread-safe list that wakes its waiters on every [add], for events delivered on another thread
 * (the traffic recorder's sink is called on OkHttp's threads). Waiting is signal-driven: no polling.
 */
internal class AwaitableList<T> {

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val items = mutableListOf<T>()

    fun add(item: T) {
        lock.withLock {
            items.add(item)
            changed.signalAll()
        }
    }

    fun clear() {
        lock.withLock { items.clear() }
    }

    fun snapshot(): List<T> = lock.withLock { items.toList() }

    val size: Int get() = lock.withLock { items.size }

    fun isEmpty(): Boolean = lock.withLock { items.isEmpty() }

    /**
     * Blocks until [condition] holds for the current contents and returns that snapshot, or returns the last
     * snapshot once [timeoutMillis] has passed. The caller asserts on what it got back, so a timeout reads as
     * the ordinary assertion failure with the events that did arrive.
     */
    fun awaitSnapshot(
        timeoutMillis: Long = TestWaits.DEFAULT_TIMEOUT_MILLIS,
        condition: (List<T>) -> Boolean
    ): List<T> = lock.withLock {
        var remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (!condition(items) && remaining > 0L) {
            remaining = changed.awaitNanos(remaining)
        }
        items.toList()
    }
}

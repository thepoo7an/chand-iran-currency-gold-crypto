package ir.thepoo7an.chand

import ir.thepoo7an.chand.data.SnapshotPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two brakes that stand between a widget broadcast burst and a full multi-provider refresh: the gap
 * since the last *successful* sync, and the age of the persisted snapshot.
 *
 * The platform fires `APPWIDGET_UPDATE` once per provider, so the five registered providers produce up to
 * five broadcasts within the same second, and a screen-on or a capability change can arrive right after a
 * sync that already refreshed everything. Every one of those used to start a network cycle.
 */
class WidgetSyncThrottleTest {

    private val nowMillis = 1_700_000_000_000L
    private val nowElapsed = 5_000_000L
    private val minGap = 60_000L

    private fun shouldSync(
        force: Boolean = false,
        lastSyncElapsed: Long = 0L,
        snapshotUpdatedAt: Long? = null
    ): Boolean = SnapshotPolicy.shouldRunWidgetSync(
        force = force,
        lastSyncElapsedMillis = lastSyncElapsed,
        nowElapsedMillis = nowElapsed,
        minGapMillis = minGap,
        snapshotUpdatedAtMillis = snapshotUpdatedAt,
        nowMillis = nowMillis
    )

    @Test
    fun `a user action is never throttled`() {
        assertTrue(
            shouldSync(
                force = true,
                lastSyncElapsed = nowElapsed - 100L,
                snapshotUpdatedAt = nowMillis - 1_000L
            )
        )
    }

    @Test
    fun `a second broadcast inside the gap does not reach the network`() {
        assertFalse(
            shouldSync(
                lastSyncElapsed = nowElapsed - 500L,
                snapshotUpdatedAt = nowMillis - 10 * 60_000L
            )
        )
    }

    @Test
    fun `a snapshot younger than the soft TTL is not revalidated even after the gap`() {
        assertFalse(
            shouldSync(
                lastSyncElapsed = nowElapsed - 5 * 60_000L,
                snapshotUpdatedAt = nowMillis - 5_000L
            )
        )
    }

    @Test
    fun `an old snapshot past the gap is refreshed`() {
        assertTrue(
            shouldSync(
                lastSyncElapsed = nowElapsed - 5 * 60_000L,
                snapshotUpdatedAt = nowMillis - 10 * 60_000L
            )
        )
    }

    @Test
    fun `a process that has not synced yet always gets through`() {
        assertTrue(shouldSync(lastSyncElapsed = 0L, snapshotUpdatedAt = null))
        assertTrue(shouldSync(lastSyncElapsed = 0L, snapshotUpdatedAt = nowMillis - 3_600_000L))
        // …but a snapshot younger than the soft TTL still stops it.
        assertFalse(shouldSync(lastSyncElapsed = 0L, snapshotUpdatedAt = nowMillis - 1_000L))
    }

    @Test
    fun `a reboot that reset elapsedRealtime is read as no gap instead of a negative one`() {
        assertTrue(
            SnapshotPolicy.shouldRunWidgetSync(
                force = false,
                lastSyncElapsedMillis = 9_000_000L,
                nowElapsedMillis = 1_000L,
                minGapMillis = minGap,
                snapshotUpdatedAtMillis = nowMillis - 3_600_000L,
                nowMillis = nowMillis
            )
        )
    }

    @Test
    fun `the periodic worker path is not blocked by a gap that has already elapsed`() {
        assertTrue(
            shouldSync(
                lastSyncElapsed = nowElapsed - 30 * 60_000L,
                snapshotUpdatedAt = nowMillis - 30 * 60_000L
            )
        )
    }
}

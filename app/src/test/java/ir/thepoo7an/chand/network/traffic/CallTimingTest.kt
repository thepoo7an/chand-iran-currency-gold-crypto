package ir.thepoo7an.chand.network.traffic

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The clock behind [NetworkTrafficSample.durationMillis], pinned with a fake one.
 *
 * The rule this class exists to protect: the ledger's duration is **time on the network**, not the time a call
 * spent waiting in a queue. A 65-hour field report contained durations larger than the profile's call timeout,
 * which is only possible when queue time is folded in; these tests are what keeps that from coming back, and
 * they are cheap because the clock is injected.
 *
 * Note what is *not* the start: OkHttp 4.10 fires `callStart` inside `RealCall.enqueue`, before the dispatcher
 * queue, so `markNetworkStart` is driven by the first network-phase event instead (see [CallTiming]).
 */
class CallTimingTest {

    /** A manually advanced clock, in nanoseconds, so every assertion is deterministic. */
    private class FakeClock {
        var nanos = 1_000_000_000L
        fun now(): Long = nanos
        fun advanceMillis(millis: Long) {
            nanos += millis * 1_000_000L
        }
    }

    @Test
    fun `a call that never reached the network reports zero, not the time since it was created`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)
        clock.advanceMillis(5_000L)

        assertEquals("no network event, no network time", 0L, timing.durationMillis())
    }

    @Test
    fun `duration is measured from the first network event, not from construction`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)
        // Eight seconds of queue time: the old implementation counted exactly this.
        clock.advanceMillis(8_000L)

        timing.markNetworkStart()
        clock.advanceMillis(250L)
        timing.onFinished()

        assertEquals(250L, timing.durationMillis())
    }

    @Test
    fun `three network events arm the clock once`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)

        // e.g. proxySelectStart, dnsStart, connectStart: only the first one is the start.
        timing.markNetworkStart()
        clock.advanceMillis(120L)
        timing.markNetworkStart()
        clock.advanceMillis(30L)
        timing.markNetworkStart()
        clock.advanceMillis(50L)
        timing.onFinished()

        assertEquals(200L, timing.durationMillis())
    }

    @Test
    fun `a call still running reports the time elapsed so far`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)

        timing.markNetworkStart()
        clock.advanceMillis(1_500L)

        assertEquals(1_500L, timing.durationMillis())
    }

    @Test
    fun `the first start and the first finish win, whatever order the threads arrive in`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)

        timing.markNetworkStart()
        clock.advanceMillis(400L)
        // A later network event can only be a duplicate start: it must not reset the clock.
        timing.markNetworkStart()
        timing.onFinished()
        clock.advanceMillis(10_000L)
        // So can a second finish: it must not extend the measurement.
        timing.onFinished()

        assertEquals(400L, timing.durationMillis())
    }

    @Test
    fun `a clock that goes backwards never produces a negative duration`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)

        timing.markNetworkStart()
        clock.nanos -= 3_000_000_000L
        timing.onFinished()

        assertEquals(0L, timing.durationMillis())
    }

    @Test
    fun `sub-millisecond calls report zero rather than rounding up`() {
        val clock = FakeClock()
        val timing = CallTiming(clock::now)

        timing.markNetworkStart()
        clock.nanos += 999_999L
        timing.onFinished()

        assertEquals(0L, timing.durationMillis())
    }
}

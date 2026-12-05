package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Test

class MonotonicClockGuardTest {

    @Test
    fun sameBootDurationTimersTrackOnlyElapsedRealtimeDelta() {
        val dayMs = 86_400_000L
        val fifteenMinMs = 15L * 60L * 1000L
        val startElapsed = 500_000L

        assertEquals(
            dayMs - 60_000L,
            MonotonicClockGuard.computeSameBootRemainingMs(dayMs, 0L, startElapsed, startElapsed + 60_000L)
        )
        assertEquals(
            fifteenMinMs - 120_000L,
            MonotonicClockGuard.computeSameBootRemainingMs(fifteenMinMs, 0L, startElapsed, startElapsed + 120_000L)
        )
        assertEquals(
            0L,
            MonotonicClockGuard.computeSameBootRemainingMs(fifteenMinMs, 10L * 60L * 1000L, startElapsed, startElapsed + 6L * 60L * 1000L)
        )
    }
}

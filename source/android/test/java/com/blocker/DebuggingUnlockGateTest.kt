package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebuggingUnlockGateTest {

    @Test
    fun nonDeviceOwner_unlocksFiveMinutesDirectlyWithoutTypingChallenge() {
        val decision = DebuggingUnlockGate.evaluateBranch(
            isDeviceOwner = false,
            activeMode = DebuggingUnlockMode.NONE
        )
        assertFalse(decision.requiresTypingChallenge)
        assertEquals(5L * 60L * 1000L, decision.unlockDurationMs)
        assertEquals(DebuggingUnlockMode.PRE_DO_SETUP_5M, decision.unlockMode)
        assertFalse(decision.shouldCloseActiveSetupWindowOnDeviceOwner)

        assertTrue(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = false,
                activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M,
                remainingMs = 5L * 60L * 1000L
            )
        )
        assertEquals(
            60_000L,
            MonotonicClockGuard.computeSameBootRemainingMs(
                durationMs = DebuggingUnlockGate.SETUP_DURATION_5M_MS,
                accumulatedBeforeRebootMs = 0L,
                startedElapsedRealtimeMs = 10_000L,
                nowElapsedRealtimeMs = 250_000L
            )
        )
        assertEquals("04:59", DebuggingUnlockGate.formatCountdownMmSs(299_000L))
    }

    @Test
    fun deviceOwnerEnabled_closesSetupWindowAndRequiresTypingChallengeFor15Min() {
        val transitionDecision = DebuggingUnlockGate.evaluateBranch(
            isDeviceOwner = true,
            activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M
        )
        assertTrue(transitionDecision.requiresTypingChallenge)
        assertEquals(15L * 60L * 1000L, transitionDecision.unlockDurationMs)
        assertEquals(DebuggingUnlockMode.DO_CHALLENGE_15M, transitionDecision.unlockMode)
        assertTrue(transitionDecision.shouldCloseActiveSetupWindowOnDeviceOwner)

        // Enabling Device Owner immediately invalidates any active 5-min pre-DO setup window
        assertFalse(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M,
                remainingMs = 240_000L
            )
        )

        // Passing typing challenge activates valid 15-min monotonic unlock window under Device Owner
        assertTrue(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.DO_CHALLENGE_15M,
                remainingMs = 15L * 60L * 1000L
            )
        )
        assertFalse(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.DO_CHALLENGE_15M,
                remainingMs = 0L
            )
        )
        assertEquals(
            12L * 60L * 1000L,
            MonotonicClockGuard.computeSameBootRemainingMs(
                durationMs = DebuggingUnlockGate.CHALLENGE_DURATION_15M_MS,
                accumulatedBeforeRebootMs = 0L,
                startedElapsedRealtimeMs = 100_000L,
                nowElapsedRealtimeMs = 280_000L
            )
        )
        assertEquals("15:00", DebuggingUnlockGate.formatCountdownMmSs(15L * 60L * 1000L))
    }
}

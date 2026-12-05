package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebuggingUnlockGateTest {

    @Test
    fun protectionActive_alwaysRequiresTypingChallenge_forBothStandardAndDeviceOwner() {
        // Non-Device-Owner while Protection Mode active -> MUST require typing challenge (5-min unlock)
        val stdDecision = DebuggingUnlockGate.evaluateBranch(
            isProtectionActive = true,
            isDeviceOwner = false,
            activeMode = DebuggingUnlockMode.NONE
        )
        assertTrue(stdDecision.requiresTypingChallenge)
        assertEquals(5L * 60L * 1000L, stdDecision.unlockDurationMs)
        assertEquals(DebuggingUnlockMode.PRE_DO_SETUP_5M, stdDecision.unlockMode)
        assertFalse(stdDecision.shouldCloseActiveSetupWindowOnDeviceOwner)

        // Before confirming Protection Mode -> initial setup remains unblocked
        val setupOffDecision = DebuggingUnlockGate.evaluateBranch(
            isProtectionActive = false,
            isDeviceOwner = false,
            activeMode = DebuggingUnlockMode.NONE
        )
        assertFalse(setupOffDecision.requiresTypingChallenge)
        assertEquals(DebuggingUnlockMode.NONE, setupOffDecision.unlockMode)

        assertTrue(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = false,
                activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M,
                remainingMs = 5L * 60L * 1000L
            )
        )
        assertEquals("04:59", DebuggingUnlockGate.formatCountdownMmSs(299_000L))
    }

    @Test
    fun deviceOwnerEnabled_closesSetupWindow_requiresChallenge15Min_andRelocksBothRestrictionsOnExpiry() {
        val transitionDecision = DebuggingUnlockGate.evaluateBranch(
            isProtectionActive = true,
            isDeviceOwner = true,
            activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M
        )
        assertTrue(transitionDecision.requiresTypingChallenge)
        assertEquals(15L * 60L * 1000L, transitionDecision.unlockDurationMs)
        assertEquals(DebuggingUnlockMode.DO_CHALLENGE_15M, transitionDecision.unlockMode)
        assertTrue(transitionDecision.shouldCloseActiveSetupWindowOnDeviceOwner)

        // Transition to Device Owner immediately invalidates any active 5-min standard window
        assertFalse(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.PRE_DO_SETUP_5M,
                remainingMs = 240_000L
            )
        )

        // While 15-min DO window is active -> temporary allowance for debugging + self-update sideloading
        assertTrue(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.DO_CHALLENGE_15M,
                remainingMs = 15L * 60L * 1000L
            )
        )
        assertTrue(
            DeviceOwnerController.shouldLiftUnknownSourcesRestrictionForWindow(
                isDebugBuild = false,
                isDeviceOwner = true,
                isDo15MinWindowActive = true
            )
        )
        assertFalse(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = false,
                isDeviceOwner = true,
                isProtectionActive = true,
                isDo15MinWindowActive = true
            )
        )

        // Upon monotonic expiry (remainingMs == 0) -> window invalid; DISALLOW_DEBUGGING_FEATURES +
        // DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY re-applied immediately
        assertFalse(
            DebuggingUnlockGate.isWindowValidForDeviceOwnerState(
                isDeviceOwner = true,
                activeMode = DebuggingUnlockMode.DO_CHALLENGE_15M,
                remainingMs = 0L
            )
        )
        assertFalse(
            DeviceOwnerController.shouldLiftUnknownSourcesRestrictionForWindow(
                isDebugBuild = false,
                isDeviceOwner = true,
                isDo15MinWindowActive = false
            )
        )
        assertTrue(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = false,
                isDeviceOwner = true,
                isProtectionActive = true,
                isDo15MinWindowActive = false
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

    @Test
    fun standardModeExpiryWithDebuggingStillOn_engagesAutoDisableOrGateUntilFlagsReturnToZero() {
        // Screen unlocked & Accessibility active -> engages automated toggle-off
        assertEquals(
            StandardEnforcementAction.AUTO_DISABLE_ACCESSIBILITY,
            DebuggingEnforcementController.evaluateStandardModeEnforcement(
                isDebugBuild = false,
                isDebuggingLockActive = true,
                isAnyDebuggingOn = true,
                isScreenInteractive = true,
                hasAccessibilityService = true,
                autoDisableTimedOutOrFailed = false,
                isManualDevOptionsAllowed = false
            )
        )

        // Screen locked or 10s auto-toggle timed out while adb_enabled / adb_wifi_enabled == 1 -> unbypassable gate
        assertEquals(
            StandardEnforcementAction.SHOW_ENFORCEMENT_GATE,
            DebuggingEnforcementController.evaluateStandardModeEnforcement(
                isDebugBuild = false,
                isDebuggingLockActive = true,
                isAnyDebuggingOn = true,
                isScreenInteractive = false,
                hasAccessibilityService = true,
                autoDisableTimedOutOrFailed = false,
                isManualDevOptionsAllowed = false
            )
        )
        assertEquals(
            StandardEnforcementAction.SHOW_ENFORCEMENT_GATE,
            DebuggingEnforcementController.evaluateStandardModeEnforcement(
                isDebugBuild = false,
                isDebuggingLockActive = true,
                isAnyDebuggingOn = true,
                isScreenInteractive = true,
                hasAccessibilityService = true,
                autoDisableTimedOutOrFailed = true,
                isManualDevOptionsAllowed = false
            )
        )

        // User taps "Open Developer Options" -> allows Developer Options ONLY while debugging is still ON
        assertEquals(
            StandardEnforcementAction.ALLOW_DEV_OPTIONS_FOR_MANUAL_SHUTOFF,
            DebuggingEnforcementController.evaluateStandardModeEnforcement(
                isDebugBuild = false,
                isDebuggingLockActive = true,
                isAnyDebuggingOn = true,
                isScreenInteractive = true,
                hasAccessibilityService = true,
                autoDisableTimedOutOrFailed = true,
                isManualDevOptionsAllowed = true
            )
        )

        // Exact instant BOTH adb_enabled == 0 and adb_wifi_enabled == 0 -> clears gate and re-locks Developer Options
        assertEquals(
            StandardEnforcementAction.CLEAR_GATE_AND_LOCK_DEV_OPTIONS,
            DebuggingEnforcementController.evaluateStandardModeEnforcement(
                isDebugBuild = false,
                isDebuggingLockActive = true,
                isAnyDebuggingOn = false,
                isScreenInteractive = true,
                hasAccessibilityService = true,
                autoDisableTimedOutOrFailed = true,
                isManualDevOptionsAllowed = true
            )
        )
    }
}

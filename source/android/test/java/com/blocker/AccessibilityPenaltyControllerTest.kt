package com.blocker

import com.blocker.AccessibilityPenaltyController.Engine
import com.blocker.AccessibilityPenaltyController.InMemoryStateStore
import com.blocker.AccessibilityPenaltyController.PENALTY_FOCUS_DURATION_MS
import com.blocker.AccessibilityPenaltyController.PenaltyOutcome
import com.blocker.AccessibilityPenaltyController.SETTINGS_LOCK_DURATION_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityPenaltyControllerTest {

    @Test
    fun fullEscalationSequence_initialLockThenCooldownThen3WarningsThen1hFocusAndCleanReset() {
        val store = InMemoryStateStore()
        val engine = Engine(store)
        var clockMs = 100_000L

        // Attempt 1 -> INITIAL_LOCK_15M + 15-min Settings lock + warningCount == 0
        val res1 = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.INITIAL_LOCK_15M, res1)
        assertTrue(engine.isSettingsLockActive(clockMs))
        assertFalse(engine.isStrictPenaltyFocusActive(clockMs))
        assertEquals(SETTINGS_LOCK_DURATION_MS, engine.getSettingsLockRemainingMs(clockMs))
        assertEquals(0, engine.getStateSnapshot(clockMs).warningCount)
        assertTrue(engine.getStateSnapshot(clockMs).hasServedInitialLock)

        // Rapid event inside 15-min lock -> SETTINGS_ALREADY_LOCKED (does NOT increment warningCount)
        clockMs += 2_000L
        val lockedAgain = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertTrue(lockedAgain is PenaltyOutcome.SETTINGS_ALREADY_LOCKED)
        assertEquals(0, engine.getStateSnapshot(clockMs).warningCount)

        // Advance past 15m lock -> Attempt 2 -> WARNING_1_OF_3
        clockMs += SETTINGS_LOCK_DURATION_MS
        engine.markLeftTamperTarget()
        val res2 = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_1_OF_3, res2)
        assertEquals(1, engine.getStateSnapshot(clockMs).warningCount)
        assertTrue(engine.isSettingsLockActive(clockMs))

        // Clear simulated Settings lock manually in store to verify 15-second strike debounce directly
        val snapBeforeDebounce = store.load()
        store.save(snapBeforeDebounce.copy(settingsLockEndElapsedMs = 0L))
        engine.markLeftTamperTarget()
        val debounced = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs + 4_000L)
        assertEquals(PenaltyOutcome.DEBOUNCED, debounced)
        assertEquals(1, engine.getStateSnapshot(clockMs + 4_000L).warningCount)
        // Restore Settings lock end to advance naturally past 15m
        store.save(snapBeforeDebounce)

        // Advance past 15m -> Attempt 3 -> WARNING_2_OF_3
        clockMs += SETTINGS_LOCK_DURATION_MS + 1_000L
        engine.markLeftTamperTarget()
        val res3 = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_2_OF_3, res3)
        assertEquals(2, engine.getStateSnapshot(clockMs).warningCount)
        assertTrue(engine.isSettingsLockActive(clockMs))

        // Advance past 15m -> Attempt 4 -> WARNING_3_OF_3
        clockMs += SETTINGS_LOCK_DURATION_MS + 1_000L
        engine.markLeftTamperTarget()
        val res4 = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_3_OF_3, res4)
        assertEquals(3, engine.getStateSnapshot(clockMs).warningCount)
        assertTrue(engine.isSettingsLockActive(clockMs))

        // Advance past 15m -> Attempt 5 -> ACTIVATE_STRICT_FOCUS_1H (60-min Focus + 15-min Settings lock)
        clockMs += SETTINGS_LOCK_DURATION_MS + 1_000L
        engine.markLeftTamperTarget()
        val res5 = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H, res5)
        assertTrue(engine.isSettingsLockActive(clockMs))
        assertTrue(engine.isStrictPenaltyFocusActive(clockMs))
        assertEquals(PENALTY_FOCUS_DURATION_MS, engine.getPenaltyFocusRemainingMs(clockMs))

        // Advance past 60m -> Strict Penalty Focus expires cleanly and resets warningCount == 0 and hasServedInitialLock == false
        clockMs += PENALTY_FOCUS_DURATION_MS + 1_000L
        assertFalse(engine.isStrictPenaltyFocusActive(clockMs))
        assertFalse(engine.isSettingsLockActive(clockMs))
        val cleanSnap = engine.getStateSnapshot(clockMs)
        assertEquals(0, cleanSnap.warningCount)
        assertFalse(cleanSnap.hasServedInitialLock)

        // Next offense after clean slate starts back at INITIAL_LOCK_15M
        engine.markLeftTamperTarget()
        val restarted = engine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = clockMs + 10_000L)
        assertEquals(PenaltyOutcome.INITIAL_LOCK_15M, restarted)
    }

    @Test
    fun strictPenaltyFocusMode_blocksEvenSavedFocusAppsWhileExemptingSystemAndEmergencyPackages() {
        val savedFocusApps = mutableSetOf("com.whatsapp", "com.android.chrome")
        val savedSnapshot = savedFocusApps.toSet()

        // Normal user apps (even when in saved focus_apps) are BLOCKED during 1h Strict Penalty Focus
        for (userApp in listOf("com.whatsapp", "com.android.chrome", "com.google.android.youtube", "com.instagram.android")) {
            val exempt = SystemExemptions.isCoreSystemExemptPackage(userApp)
            assertFalse("$userApp should not be system-exempt", exempt)
            assertFalse(
                "$userApp must be blocked under strict penalty focus even if in focus_apps",
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = userApp,
                    isStrictPenaltyFocusActive = true,
                    isNormalFocusActive = false,
                    allowedUserPackages = savedFocusApps,
                    isSystemExempt = exempt
                )
            )
        }

        // Core Stage 4 system plumbing stays ALLOWED cleanly; non-call normal dialer is blocked unless active call
        for (safePkg in listOf(
            "com.blocker",
            "com.transsion.XOSLauncher",
            "com.android.systemui",
            "android",
            "com.android.incallui",
            "com.android.emergency",
            "com.android.server.telecom"
        )) {
            val exempt = SystemExemptions.isCoreSystemExemptPackage(safePkg)
            assertTrue("$safePkg must be system-exempt", exempt)
            assertTrue(
                "$safePkg must remain allowed during strict penalty focus",
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = safePkg,
                    isStrictPenaltyFocusActive = true,
                    isNormalFocusActive = false,
                    allowedUserPackages = savedFocusApps,
                    isSystemExempt = exempt
                )
            )
        }

        // Saved focus_apps allowlist remains 100% preserved once strict penalty ends
        assertEquals(savedSnapshot, savedFocusApps)
        assertTrue(
            FocusEnforcer.isPackageAllowedUnderFocus(
                pkg = "com.whatsapp",
                isStrictPenaltyFocusActive = false,
                isNormalFocusActive = true,
                allowedUserPackages = savedFocusApps,
                isSystemExempt = false
            )
        )
    }

    @Test
    fun debugBuildEnforces1MinuteTimers_whileProtectionOffRemainsInert() {
        val engine = Engine(InMemoryStateStore())
        val debugRes = engine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = 50_000L)
        assertEquals(PenaltyOutcome.INITIAL_LOCK_15M, debugRes)
        assertTrue(engine.isSettingsLockActive(50_000L))
        assertEquals(BuildPolicyConfig.DEBUG_SETTINGS_LOCK_DURATION_MS, engine.getSettingsLockRemainingMs(50_000L))
        assertFalse(engine.isPhoneLockoutActive(50_000L))
        assertFalse(engine.isStrictPenaltyFocusActive(50_000L))

        val offEngine = Engine(InMemoryStateStore())
        val offRes = offEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = false, nowElapsedMs = 50_000L)
        assertEquals(PenaltyOutcome.INERT, offRes)
        assertFalse(offEngine.isSettingsLockActive(50_000L))
        assertFalse(offEngine.isPhoneLockoutActive(50_000L))
        assertFalse(offEngine.isStrictPenaltyFocusActive(50_000L))
    }
}

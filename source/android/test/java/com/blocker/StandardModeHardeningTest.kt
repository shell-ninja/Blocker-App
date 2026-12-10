package com.blocker

import com.blocker.ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED
import com.blocker.ScopedTamperGuard.EVENT_WINDOW_STATE_CHANGED
import com.blocker.ScopedTamperGuard.TamperDecision
import com.blocker.ScopedTamperGuard.TamperEvalInput
import com.blocker.ScopedTamperGuard.TamperRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StandardModeHardeningTest {

    @Before
    fun resetPanicCooldown() {
        StandardModePanicLock.resetCooldownForTesting()
    }

    @Test
    fun panicLock_enforces4SecondCooldown_andTriggersOnlyInReleaseStandardModeWithProtectionOn() {
        assertEquals(4_000L, StandardModePanicLock.PANIC_LOCK_COOLDOWN_MS)

        var lockCalls = 0

        // Full strictness is active in Debug builds when Protection & Standard Admin are active
        assertTrue(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = true,
                isProtectionActive = true,
                isDeviceOwner = false,
                isAdminActive = true,
                nowElapsedMs = 5_000L,
                performLockNow = { lockCalls++; true }
            )
        )
        assertEquals(1, lockCalls)
        StandardModePanicLock.resetCooldownForTesting()
        lockCalls = 0

        // Inert when Protection Mode is OFF
        assertFalse(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = false,
                isProtectionActive = false,
                isDeviceOwner = false,
                isAdminActive = true,
                nowElapsedMs = 10_000L,
                performLockNow = { lockCalls++; true }
            )
        )

        // Inert in Device Owner mode
        assertFalse(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isAdminActive = true,
                nowElapsedMs = 10_000L,
                performLockNow = { lockCalls++; true }
            )
        )
        assertEquals(0, lockCalls)

        // Fires cleanly in Release Standard Mode with Protection & Admin active
        assertTrue(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = false,
                isAdminActive = true,
                nowElapsedMs = 10_000L,
                performLockNow = { lockCalls++; true }
            )
        )
        assertEquals(1, lockCalls)

        // Blocked inside 4-second monotonic cooldown (< 4000 ms)
        assertFalse(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = false,
                isAdminActive = true,
                nowElapsedMs = 13_999L,
                performLockNow = { lockCalls++; true }
            )
        )
        assertEquals(1, lockCalls)

        // Allowed again once >= 4000 ms elapses
        assertTrue(
            StandardModePanicLock.tryTriggerWithAction(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = false,
                isAdminActive = true,
                nowElapsedMs = 14_000L,
                performLockNow = { lockCalls++; true }
            )
        )
        assertEquals(2, lockCalls)
    }

    @Test
    fun resetAppPreferencesDialogIsBlocked_whileUpdateDialogRemainsAllowed() {
        val resetDialog = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = false,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "androidx.appcompat.app.AlertDialog",
                windowTitle = "Reset app preferences?",
                nodeText = "This will reset all preferences for: Disabled apps Notification settings Default applications Cancel Reset apps"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), resetDialog)
        assertTrue(ScopedTamperGuard.isResetAppPreferencesConfirmation("reset app preferences? this will reset all preferences cancel reset apps"))

        val updateDialog = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = false,
                eventPackage = "com.google.android.packageinstaller",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                nodeText = "Blocker Do you want to update this app? Cancel Update"
            )
        )
        assertEquals(TamperDecision.Allow, updateDialog)

        val thirdPartyUninstall = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = false,
                eventPackage = "com.alphainventor.filemanager",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "android.app.AlertDialog",
                nodeText = "Uninstall Blocker? Do you want to uninstall this app? Cancel OK"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_B_UNINSTALL), thirdPartyUninstall)
    }
}

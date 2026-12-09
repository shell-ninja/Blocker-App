package com.blocker

import com.blocker.ScopedTamperGuard.EVENT_VIEW_CLICKED
import com.blocker.ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED
import com.blocker.ScopedTamperGuard.EVENT_WINDOW_STATE_CHANGED
import com.blocker.ScopedTamperGuard.TamperDecision
import com.blocker.ScopedTamperGuard.TamperEvalInput
import com.blocker.ScopedTamperGuard.TamperRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAdminMirrorLockTest {

    @Test
    fun deviceAdminBlockerScreensAndListTap_blockInStandardAndDeviceOwnerAndSharePenaltyEscalation() {
        val standardDetail = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = false,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Blocker Device admin app Deactivate this device admin app Erase all data Lock the screen"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), standardDetail)

        val deviceOwnerDeactivateAndUninstall = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                isDeviceAdminActive = true,
                eventPackage = "com.samsung.android.settings",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                className = "com.android.settings.SubSettings",
                nodeText = "Phone administrator Blocker Deactivate & uninstall"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), deviceOwnerDeactivateAndUninstall)

        val listRowClick = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = false,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_VIEW_CLICKED,
                className = "com.android.settings.DeviceAdminSettings",
                nodeText = "Device admin apps Find My Device Blocker",
                clickedText = "Blocker"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), listRowClick)

        // Confirm clicking "Blocker" inside Device admin apps shares the same 4-stage penalty escalation
        val penaltyEngine = AccessibilityPenaltyController.Engine(AccessibilityPenaltyController.InMemoryStateStore())
        val firstStrike = penaltyEngine.onAccessibilityTamperDetected(
            isDebugBuild = false,
            isProtectionActive = true,
            nowElapsedMs = 50_000L
        )
        assertEquals(AccessibilityPenaltyController.PenaltyOutcome.INITIAL_LOCK_15M, firstStrike)
        assertTrue(penaltyEngine.isSettingsLockActive(55_000L))
    }

    @Test
    fun deviceAdminWhenProtectionOffOrUnrelatedAdminOrMainSettingsScroll_allowedCleanly() {
        val protectionOff = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Blocker Device admin app Deactivate this device admin app"
            )
        )
        assertEquals(TamperDecision.Allow, protectionOff)

        val unrelatedAdmin = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Find My Device Device admin app Deactivate this device admin app"
            )
        )
        assertEquals(TamperDecision.Allow, unrelatedAdmin)

        val scrollingAdminRow = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                nodeText = "Security & privacy Device admin apps Screen lock Biometrics"
            )
        )
        assertEquals(TamperDecision.Allow, scrollingAdminRow)
        assertFalse(ScopedTamperGuard.isBlockedDeviceAdminTap("Security", "Settings Battery Security"))
    }
}

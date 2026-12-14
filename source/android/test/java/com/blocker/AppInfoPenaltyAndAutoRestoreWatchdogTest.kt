package com.blocker

import com.blocker.AccessibilityAutoRestoreWatchdog.AccessibilityHealth
import com.blocker.ScopedTamperGuard.TamperDecision
import com.blocker.ScopedTamperGuard.TamperEvalInput
import com.blocker.ScopedTamperGuard.TamperRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppInfoPenaltyAndAutoRestoreWatchdogTest {

    @Test
    fun appInfoSubPagesDialogsAndPreLaunchTapsBlockedWithoutFalsePositives() {
        val blockedCases = listOf(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.InstalledAppDetails",
                nodeText = "App info Blocker Force stop Uninstall Storage & cache"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                eventPackage = "com.samsung.android.settings",
                className = "com.android.settings.SubSettings",
                nodeText = "Blocker Storage & cache Clear storage Clear data"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.transsion.settings",
                nodeText = "Force stop? If you force stop an app, it may misbehave. Blocker Cancel Force stop"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.google.android.packageinstaller",
                nodeText = "Blocker Do you want to uninstall this app? Cancel OK"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = ScopedTamperGuard.EVENT_VIEW_CLICKED,
                className = "com.android.settings.applications.manageapplications.ManageApplications",
                windowTitle = "App management",
                clickedText = "Blocker",
                nodeText = "All apps Search apps Blocker Chrome YouTube"
            )
        )
        for ((idx, input) in blockedCases.withIndex()) {
            val res = ScopedTamperGuard.evaluate(input)
            assertTrue("Expected block for case $idx ($res)", res.isBlocked)
        }

        // Allowed: scrolling past "Blocker" in "App management", or opening App Info for another app, or Protection OFF
        val allowedCases = listOf(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED,
                className = "com.android.settings.applications.manageapplications.ManageApplications",
                windowTitle = "App management",
                nodeText = "App management Search apps Blocker Chrome WhatsApp YouTube"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.InstalledAppDetails",
                nodeText = "App info Chrome Force stop Disable Storage & cache"
            ),
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.InstalledAppDetails",
                nodeText = "App info Blocker Force stop Uninstall Storage & cache"
            )
        )
        for ((idx, input) in allowedCases.withIndex()) {
            val res = ScopedTamperGuard.evaluate(input)
            assertFalse("Expected allow for case $idx ($res)", res.isBlocked)
        }
    }

    @Test
    fun launcherPopupGuard_blocksOnlyBlockerShortcutPopupNotOtherApps() {
        assertTrue(
            ScopedTamperGuard.isLauncherPopupTargetingSelf(
                popupTexts = listOf("Blocker", "App info", "Pause app", "Widgets"),
                clickedTextLower = "app info"
            )
        )
        assertTrue(
            ScopedTamperGuard.isLauncherPopupTargetingSelf(
                popupTexts = listOf("Blocker", "Uninstall", "Remove"),
                clickedTextLower = ""
            )
        )
        assertFalse(
            ScopedTamperGuard.isLauncherPopupTargetingSelf(
                popupTexts = listOf("Chrome", "New tab", "App info", "Uninstall"),
                clickedTextLower = "app info"
            )
        )
    }

    @Test
    fun accessibilityAutoRestoreWatchdog_mergesRemovesAndEnforcesCooldownCleanly() {
        val targetFlat = "com.blocker/com.blocker.BlockerAccessibilityService"
        val targetShort = "com.blocker/.BlockerAccessibilityService"
        val talkBack = "com.google.android.marvin.talkback/.TalkBackService"
        val bitwarden = "com.x8bit.bitwarden/.AccessibilityService"

        // Merge preserves third-party services with zero duplicates
        assertEquals(
            "$talkBack:$bitwarden:$targetFlat",
            AccessibilityAutoRestoreWatchdog.mergeAccessibilityService(
                existingRaw = "$talkBack:$bitwarden",
                targetFlat = targetFlat,
                targetShort = targetShort
            )
        )
        assertEquals(
            "$talkBack:$targetShort",
            AccessibilityAutoRestoreWatchdog.mergeAccessibilityService(
                existingRaw = "$talkBack:$targetShort:$targetShort",
                targetFlat = targetFlat,
                targetShort = targetShort
            )
        )

        // Remove strips ONLY Blocker (flat or short) while preserving third-party services
        assertEquals(
            "$talkBack:$bitwarden",
            AccessibilityAutoRestoreWatchdog.removeAccessibilityService(
                existingRaw = "$talkBack:$targetFlat:$bitwarden",
                targetFlat = targetFlat,
                targetShort = targetShort
            )
        )

        // Health evaluation + 15s grace window + 30s cooldown + Protection OFF no-op
        val bootElapsed = 1_000L
        assertEquals(
            AccessibilityHealth.DISABLED_BY_OS,
            AccessibilityAutoRestoreWatchdog.evaluateHealthState(
                enabledServicesRaw = talkBack,
                accessibilityEnabled = 1,
                targetFlat = targetFlat,
                targetShort = targetShort,
                isServiceConnected = false,
                isInManagerEnabledList = false,
                nowElapsedMs = 5_000L,
                startupElapsedMs = bootElapsed
            )
        )
        assertEquals(
            AccessibilityHealth.HEALTHY,
            AccessibilityAutoRestoreWatchdog.evaluateHealthState(
                enabledServicesRaw = "$talkBack:$targetFlat",
                accessibilityEnabled = 1,
                targetFlat = targetFlat,
                targetShort = targetShort,
                isServiceConnected = false,
                isInManagerEnabledList = false,
                nowElapsedMs = bootElapsed + 10_000L, // Inside 15s startup grace
                startupElapsedMs = bootElapsed
            )
        )
        assertEquals(
            AccessibilityHealth.ZOMBIE_UNBOUND,
            AccessibilityAutoRestoreWatchdog.evaluateHealthState(
                enabledServicesRaw = "$talkBack:$targetFlat",
                accessibilityEnabled = 1,
                targetFlat = targetFlat,
                targetShort = targetShort,
                isServiceConnected = false,
                isInManagerEnabledList = false,
                nowElapsedMs = bootElapsed + 20_000L, // Past 15s grace
                startupElapsedMs = bootElapsed
            )
        )

        // Cooldown: 30 seconds enforced; Protection Mode OFF -> never heals
        assertFalse(
            AccessibilityAutoRestoreWatchdog.shouldAttemptHeal(
                isProtectionActive = false,
                health = AccessibilityHealth.DISABLED_BY_OS,
                nowElapsedMs = 100_000L,
                lastHealElapsedMs = 0L
            )
        )
        assertFalse(
            AccessibilityAutoRestoreWatchdog.shouldAttemptHeal(
                isProtectionActive = true,
                health = AccessibilityHealth.ZOMBIE_UNBOUND,
                nowElapsedMs = 129_999L,
                lastHealElapsedMs = 100_000L
            )
        )
        assertTrue(
            AccessibilityAutoRestoreWatchdog.shouldAttemptHeal(
                isProtectionActive = true,
                health = AccessibilityHealth.ZOMBIE_UNBOUND,
                nowElapsedMs = 130_000L,
                lastHealElapsedMs = 100_000L
            )
        )
    }
}

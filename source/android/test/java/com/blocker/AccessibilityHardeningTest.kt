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

class AccessibilityHardeningTest {

    @Test
    fun tappingAccessibilityInSettingsPreemptsAt0ms_whileScrollingMainSettingsRootIsAllowed() {
        val dashboardText = "Network & internet Wi-Fi Battery Display Storage Accessibility My Phone"

        // Viewing or scrolling past "Accessibility" on the main Settings root dashboard -> ALLOWED
        val dashboardScroll = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                className = "com.android.settings.homepage.SettingsHomepageActivity",
                windowTitle = "Settings",
                nodeText = dashboardText
            )
        )
        assertEquals(TamperDecision.Allow, dashboardScroll)

        // Tapping the "Accessibility" row (TYPE_VIEW_CLICKED) on main Settings -> 0 ms BLOCK
        val tapA11yRow = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_VIEW_CLICKED,
                className = "com.android.settings.homepage.SettingsHomepageActivity",
                windowTitle = "Settings",
                nodeText = dashboardText,
                clickedText = "Accessibility"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), tapA11yRow)

        // Tapping localized Accessibility row or "Downloaded apps" -> 0 ms BLOCK
        assertTrue(ScopedTamperGuard.isBlockedAccessibilityTap("অ্যাক্সেসিবিলিটি"))
        assertTrue(ScopedTamperGuard.isBlockedAccessibilityTap("Downloaded apps"))
        assertTrue(ScopedTamperGuard.isBlockedAccessibilityTap("Installed services"))
        assertFalse(ScopedTamperGuard.isBlockedAccessibilityTap("Battery"))
        assertFalse(ScopedTamperGuard.isBlockedAccessibilityTap("Display"))
    }

    @Test
    fun stopBlockerDialogBypassesKickCooldownImmediately_andRunsCurtainCancelBackHome() {
        val log = mutableListOf<String>()

        // Initial kick sets lastKickElapsedMs = 10_000L
        val firstTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
            isStopDialog = false,
            isSubPage = false,
            settingsPkg = "com.transsion.settings",
            ownPackage = "com.blocker",
            nowElapsedMs = 10_000L,
            lastKickElapsedMs = 0L,
            showCurtain = { log.add("curtain_1") },
            clickStopDialogCancel = { log.add("cancel_1") },
            performBack = { log.add("back_1") },
            performHome = { log.add("home_1") },
            scheduleBackgroundKill = { _, _ -> log.add("kill_1") }
        )
        assertEquals(10_000L, firstTs)
        assertEquals(listOf("curtain_1", "home_1", "kill_1"), log)

        // 20 ms later (< 250 ms cooldown): "Stop Blocker" dialog arrives -> MUST bypass cooldown immediately!
        log.clear()
        var killDelay = -1L
        val bypassTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
            isStopDialog = true,
            isSubPage = true,
            settingsPkg = "com.transsion.settings",
            ownPackage = "com.blocker",
            nowElapsedMs = 10_020L,
            lastKickElapsedMs = firstTs,
            showCurtain = { log.add("curtain") },
            clickStopDialogCancel = { log.add("cancel") },
            performBack = { log.add("back") },
            performHome = { log.add("home") },
            scheduleBackgroundKill = { delayMs, _ ->
                killDelay = delayMs
                log.add("kill")
            }
        )
        assertEquals(10_020L, bypassTs)
        assertEquals(180L, killDelay)
        assertEquals(listOf("curtain", "cancel", "back", "home", "kill"), log)
    }

    @Test
    fun kickCurtainEnforcesSingleInstance_autoDismissesAt450ms_andDismissesOnScreenOffOrUnbind() {
        var attachCalls = 0
        var detachCalls = 0
        var cancelCalls = 0
        var scheduledDelay = -1L
        var scheduledAction: (() -> Unit)? = null

        val controller = AccessibilityKickCurtain.CurtainController(
            attachView = {
                attachCalls++
                true
            },
            detachViewImmediate = {
                detachCalls++
            },
            cancelScheduledDismiss = {
                cancelCalls++
                scheduledAction = null
            },
            scheduleDismiss = { delayMs, action ->
                scheduledDelay = delayMs
                scheduledAction = action
            }
        )

        // Rapid triple show -> attaches ONCE only, never stacks duplicates, schedules 450 ms dismiss
        controller.showAndAutoDismiss(AccessibilityKickCurtain.DEFAULT_DURATION_MS)
        controller.showAndAutoDismiss(AccessibilityKickCurtain.DEFAULT_DURATION_MS)
        controller.showAndAutoDismiss(AccessibilityKickCurtain.DEFAULT_DURATION_MS)

        assertTrue(controller.isAttached)
        assertEquals(1, attachCalls)
        assertEquals(1, controller.attachedViewCount)
        assertEquals(450L, scheduledDelay)
        assertEquals(0, detachCalls)

        // Fire the 450 ms timer -> auto-dismisses immediately (zero stick)
        scheduledAction?.invoke()
        assertFalse(controller.isAttached)
        assertEquals(0, controller.attachedViewCount)
        assertEquals(1, detachCalls)

        // Re-show and simulate immediate ACTION_SCREEN_OFF / onUnbind / self-foreground
        controller.showAndAutoDismiss(AccessibilityKickCurtain.DEFAULT_DURATION_MS)
        assertTrue(controller.isAttached)
        assertEquals(2, attachCalls)
        controller.dismissImmediately()
        assertFalse(controller.isAttached)
        assertEquals(0, controller.attachedViewCount)
        assertEquals(2, detachCalls)
    }

    @Test
    fun protectionModeOff_allowsAllAccessibilitySettingsClicksAndScreens() {
        val clickAccessibility = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                eventPackage = "com.android.settings",
                eventType = EVENT_VIEW_CLICKED,
                className = "com.android.settings.homepage.SettingsHomepageActivity",
                windowTitle = "Settings",
                nodeText = "Network & internet Battery Display Accessibility",
                clickedText = "Accessibility"
            )
        )
        assertEquals(TamperDecision.Allow, clickAccessibility)

        val detailScreen = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                className = "com.android.settings.accessibility.ToggleAccessibilityServicePreferenceFragment",
                windowTitle = "Blocker",
                nodeText = "Use Blocker Stop Blocker Cancel"
            )
        )
        assertEquals(TamperDecision.Allow, detailScreen)
    }
}

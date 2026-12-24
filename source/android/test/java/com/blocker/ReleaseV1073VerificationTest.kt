package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseV1073VerificationTest {

    @Test
    fun originOs5SystemUiAndSlidersNeverTriggerTamper() {
        assertTrue(
            ScopedTamperGuard.isIgnoredTamperEventPure(
                eventType = ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED,
                eventPkg = "com.android.systemui",
                rootPkg = "com.android.systemui"
            )
        )
        assertTrue(
            ScopedTamperGuard.isIgnoredTamperEventPure(
                eventType = ScopedTamperGuard.EVENT_WINDOW_STATE_CHANGED,
                eventPkg = "com.vivo.upslide",
                rootPkg = "com.vivo.upslide"
            )
        )
        assertTrue(
            ScopedTamperGuard.isIgnoredTamperEventPure(
                eventType = ScopedTamperGuard.EVENT_WINDOW_STATE_CHANGED,
                eventPkg = "com.vivo.gamecube",
                rootPkg = "com.vivo.gamecube"
            )
        )
        assertTrue(
            ScopedTamperGuard.isIgnoredTamperEventPure(
                eventType = ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED,
                eventPkg = "com.android.settings",
                rootPkg = "com.android.settings",
                className = "android.widget.SeekBar"
            )
        )
        assertFalse(
            ScopedTamperGuard.isExplicitSystemTamperHost(
                eventPkg = "com.android.systemui",
                rootPkg = "com.android.systemui",
                className = "android.app.Dialog",
                textLower = "uninstall blocker"
            )
        )
        // Post-boot tamper engine stays armed immediately (no 20s post-boot loophole) once setup is complete
        assertTrue(
            ScopedTamperGuard.isTamperEngineArmedPure(
                isSetupComplete = true,
                isProtectionActive = true,
                hasExitedSettingsSinceConnect = true,
                elapsedSinceConnectMs = 25_000L,
                elapsedRealtimeMs = 5_000L
            )
        )
    }

    @Test
    fun singleInteractionBurstCannotEscalateWithin15SecondsOrSameSession() {
        val store = AccessibilityPenaltyController.InMemoryStateStore()
        val engine = AccessibilityPenaltyController.Engine(store)

        val first = engine.onAccessibilityTamperDetected(
            isDebugBuild = true,
            isProtectionActive = true,
            nowElapsedMs = 30_000L
        )
        assertEquals(AccessibilityPenaltyController.PenaltyOutcome.INITIAL_LOCK_15M, first)

        // Even after lock expires (60s in debug + 5s), without leaving tamper target it stays debounced
        val sameSession = engine.onAccessibilityTamperDetected(
            isDebugBuild = true,
            isProtectionActive = true,
            nowElapsedMs = 100_000L
        )
        assertEquals(AccessibilityPenaltyController.PenaltyOutcome.DEBOUNCED, sameSession)

        // After leaving tamper target, next distinct incident increments to warning 1
        engine.markLeftTamperTarget()
        val second = engine.onAccessibilityTamperDetected(
            isDebugBuild = true,
            isProtectionActive = true,
            nowElapsedMs = 105_000L
        )
        assertEquals(AccessibilityPenaltyController.PenaltyOutcome.WARNING_1_OF_3, second)

        // Within 15s cooldown (e.g. +10s), even if left target, debounced if lock expired
        engine.markLeftTamperTarget()
        val within15s = engine.onAccessibilityTamperDetected(
            isDebugBuild = true,
            isProtectionActive = true,
            nowElapsedMs = 115_000L
        )
        assertTrue(
            within15s is AccessibilityPenaltyController.PenaltyOutcome.SETTINGS_ALREADY_LOCKED ||
                within15s == AccessibilityPenaltyController.PenaltyOutcome.DEBOUNCED
        )
    }

    @Test
    fun emergencyAndCommsAllowlistWorksInStage4TotalFocus() {
        val allowlisted = listOf(
            "com.android.contacts",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.google.android.contacts",
            "com.android.incallui",
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.emergency",
            "com.vivo.sos"
        )
        for (pkg in allowlisted) {
            assertTrue(
                "Expected $pkg to be exempt in Stage 4 Total Focus",
                OemPackageResolver.isStage4FocusExemptPackagePure(pkg)
            )
            assertFalse(
                "Expected $pkg not to be blocked by Focus",
                FocusEnforcer.isPackageBlockedByFocusPure(
                    pkg = pkg,
                    isStrictPenaltyFocusActive = true,
                    isNormalFocusActive = true,
                    allowedUserPackages = emptySet()
                )
            )
        }
    }

    @Test
    fun blockedOverlayPolicySupportsDynamicDuration() {
        var dismissed = false
        val controller = BlockedFullPageOverlay.OverlayPolicyController(
            attachWindow = { true },
            updateWindow = {},
            detachWindowImmediate = { dismissed = true },
            cancelTimers = {},
            scheduleAutoDismiss = { _, _ -> },
            scheduleCountdownTick = { _, _ -> }
        )

        val shown = controller.showOrUpdate(
            headline = "Access Blocked",
            subtitle = "Stay focused!",
            nowElapsedMs = 10_000L,
            canDisplay = true,
            durationMs = 10_000L
        )
        assertTrue(shown)
        assertEquals(10_000L, controller.lastAppliedDurationMs)
        assertEquals(10, controller.remainingSeconds(10_000L))
        assertEquals(1.0f, controller.progressFraction(10_000L), 0.001f)
        assertEquals(4, controller.remainingSeconds(16_100L))
        assertEquals(0.39f, controller.progressFraction(16_100L), 0.001f)
        assertEquals(0, controller.remainingSeconds(20_000L))
        assertEquals(0.0f, controller.progressFraction(20_000L), 0.001f)
        assertFalse(dismissed)
    }

    @Test
    fun focusModeUnconditionallyBlocksSettingsEvenIfWhitelisted() {
        val allowedWithSettings = setOf("com.android.settings", "com.vivo.settings", "com.iqoo.secure", "com.whatsapp")
        for (settingsPkg in listOf("com.android.settings", "com.vivo.settings", "com.vivo.permissionmanager", "com.iqoo.secure")) {
            assertTrue(
                "$settingsPkg must be Focus-locked",
                FocusEnforcer.isPackageBlockedByFocusPure(
                    pkg = settingsPkg,
                    isStrictPenaltyFocusActive = false,
                    isNormalFocusActive = true,
                    allowedUserPackages = allowedWithSettings
                )
            )
        }
        assertFalse(
            "com.whatsapp should still be allowed in normal Focus Mode",
            FocusEnforcer.isPackageBlockedByFocusPure(
                pkg = "com.whatsapp",
                isStrictPenaltyFocusActive = false,
                isNormalFocusActive = true,
                allowedUserPackages = allowedWithSettings
            )
        )
    }

    @Test
    fun halfwayToastTriggersOnceAtHalfLimitAndNotAtFullLimit() {
        val oneMin = SiteUsageLimit(
            pattern = "wikipedia.org",
            dailyLimitMinutes = 1,
            usedSecondsToday = 29L,
            halfwayNotifiedToday = false
        )
        assertFalse(BlockerStore.shouldTriggerHalfwayToast(oneMin, 29L))
        assertTrue(BlockerStore.shouldTriggerHalfwayToast(oneMin, 30L))
        assertFalse(BlockerStore.shouldTriggerHalfwayToast(oneMin, 60L))
        assertFalse(BlockerStore.shouldTriggerHalfwayToast(oneMin.copy(halfwayNotifiedToday = true), 35L))
        assertEquals("30s", BlockerStore.formatHalfwayRemainingTime(30L))
        assertEquals("15m", BlockerStore.formatHalfwayRemainingTime(900L))
        assertEquals("1h 30m", BlockerStore.formatHalfwayRemainingTime(5400L))
    }
}

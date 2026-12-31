package com.prachir

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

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

    @Test
    fun urlThresholdWarningsFireAt50And75WithoutOverlap() {
        val oneMin = SiteUsageLimit(
            pattern = "news.ycombinator.com",
            dailyLimitMinutes = 1,
            usedSecondsToday = 0L,
            halfwayNotifiedToday = false,
            seventyFiveNotifiedToday = false
        )
        assertEquals(
            SiteLimitThresholdWarning.NONE,
            BlockerStore.evaluateSiteLimitThresholdWarning(oneMin, 29L)
        )
        assertEquals(
            SiteLimitThresholdWarning.HALFWAY_50,
            BlockerStore.evaluateSiteLimitThresholdWarning(oneMin, 30L)
        )
        val after50 = oneMin.copy(halfwayNotifiedToday = true)
        assertEquals(
            SiteLimitThresholdWarning.NONE,
            BlockerStore.evaluateSiteLimitThresholdWarning(after50, 44L)
        )
        assertEquals(
            SiteLimitThresholdWarning.WARNING_75,
            BlockerStore.evaluateSiteLimitThresholdWarning(after50, 45L)
        )
        // Skipping directly past 75% on a fresh rule fires 75% instead of 50%
        assertEquals(
            SiteLimitThresholdWarning.WARNING_75,
            BlockerStore.evaluateSiteLimitThresholdWarning(oneMin, 46L)
        )
        val after75 = oneMin.copy(halfwayNotifiedToday = true, seventyFiveNotifiedToday = true)
        assertEquals(
            SiteLimitThresholdWarning.NONE,
            BlockerStore.evaluateSiteLimitThresholdWarning(after75, 55L)
        )
        // Reaching 100% does not stack a warning
        assertEquals(
            SiteLimitThresholdWarning.NONE,
            BlockerStore.evaluateSiteLimitThresholdWarning(oneMin, 60L)
        )
    }

    @Test
    fun weeklyInsightsPrunesOldDaysComputesStreakPeakAndTopSites() {
        val today = LocalDate.of(2026, 12, 24)
        val records = listOf(
            // Older than 7 days -> must be pruned from totals
            WeeklyInsightsStore.DayRecord(
                date = today.minusDays(8).toString(),
                blocksPrevented = 99,
                siteLimitHits = mapOf("old.com" to 10),
                focusSessionCompleted = true,
                lateNight = 99
            ),
            WeeklyInsightsStore.DayRecord(
                date = today.minusDays(2).toString(),
                blocksPrevented = 4,
                siteLimitHits = mapOf("reddit.com" to 2, "x.com" to 1),
                focusSessionCompleted = false,
                morning = 1,
                evening = 3
            ),
            WeeklyInsightsStore.DayRecord(
                date = today.minusDays(1).toString(),
                blocksPrevented = 7,
                siteLimitHits = mapOf("reddit.com" to 3, "youtube.com" to 4, "news.com" to 1, "extra.com" to 1),
                focusSessionCompleted = true,
                afternoon = 2,
                lateNight = 5
            ),
            WeeklyInsightsStore.DayRecord(
                date = today.toString(),
                blocksPrevented = 6,
                siteLimitHits = mapOf("youtube.com" to 2, "x.com" to 3),
                focusSessionCompleted = true,
                lateNight = 6
            )
        )

        val summary = WeeklyInsightsStore.computeSummary(records, today)
        assertEquals(17, summary.totalBlocks7d)
        assertEquals(2, summary.focusStreakDays)
        assertEquals("Late Night", summary.peakRiskTime)
        assertEquals(1, summary.morningTotal)
        assertEquals(2, summary.afternoonTotal)
        assertEquals(3, summary.eveningTotal)
        assertEquals(11, summary.lateNightTotal)
        assertEquals(3, summary.topLimitedSites.size)
        assertEquals("youtube.com" to 6, summary.topLimitedSites[0])
        assertEquals("reddit.com" to 5, summary.topLimitedSites[1])
        assertEquals("x.com" to 4, summary.topLimitedSites[2])
    }
}

package com.blocker

import com.blocker.AccessibilityPenaltyController.Engine
import com.blocker.AccessibilityPenaltyController.InMemoryStateStore
import com.blocker.AccessibilityPenaltyController.PenaltyOutcome
import com.blocker.AccessibilityPenaltyController.Stage4RelockCoordinator
import com.blocker.AccessibilityPenaltyController.Stage4RelockDecision
import com.blocker.ScopedTamperGuard.EVENT_WINDOW_CONTENT_CHANGED
import com.blocker.ScopedTamperGuard.EVENT_WINDOW_STATE_CHANGED
import com.blocker.ScopedTamperGuard.TamperDecision
import com.blocker.ScopedTamperGuard.TamperEvalInput
import com.blocker.ScopedTamperGuard.TamperRule
import com.blocker.TamperKickDispatcher.EVENT_VIEW_CLICKED
import com.blocker.TamperKickDispatcher.HOME_KICK_COOLDOWN_MS
import com.blocker.TamperKickDispatcher.KickCoordinator
import com.blocker.TamperKickDispatcher.TopEventLockGateAction
import com.blocker.TamperKickDispatcher.TopEventLockGateInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalOemAndStage4PolicyTest {

    @Test
    fun crossOemResolution_launchersAndSettingsResolvedAcrossAllBrandsAndThirdParty() {
        val dynamicLaunchers = setOf("com.custom.novalauncher")
        for (launcherPkg in listOf(
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "net.oneplus.launcher",
            "com.bbk.launcher2",
            "com.google.android.apps.nexuslauncher",
            "com.transsion.XOSLauncher",
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher",
            "com.nothing.launcher",
            "com.motorola.launcher3",
            "com.custom.novalauncher"
        )) {
            assertTrue(
                "$launcherPkg should be resolved as launcher",
                OemPackageResolver.isLauncherPackagePure(launcherPkg, dynamicLaunchers)
            )
            assertTrue(
                "$launcherPkg must be skipped by TamperKickDispatcher",
                TamperKickDispatcher.shouldSkipKickForPackage(
                    currentForegroundPkg = launcherPkg,
                    extraLaunchersLower = dynamicLaunchers
                )
            )
        }

        // All OEM Settings & Security Manager packages blocked during active Settings lock
        val oemSettings = listOf(
            "com.android.settings",
            "com.samsung.android.settings",
            "com.miui.settings",
            "com.miui.securitycenter",
            "com.coloros.settings",
            "com.oplus.settings",
            "com.coloros.safecenter",
            "com.vivo.settings",
            "com.transsion.settings",
            "com.transsion.phonemaster"
        )
        val kickCoord = KickCoordinator()
        var clockMs = 50_000L
        for (settingsPkg in oemSettings) {
            clockMs += HOME_KICK_COOLDOWN_MS + 50L
            val kicked = mutableListOf<String>()
            val bgKilled = mutableListOf<String>()
            var lockNowCount = 0

            val action = TamperKickDispatcher.evaluateTopSettingsLockEvent(
                input = TopEventLockGateInput(
                    isDebugBuild = true,
                    isProtectionActive = true,
                    isDeviceOwner = false,
                    isFilteringPaused = true,
                    isShieldEnabled = true,
                    isScreenInteractive = true,
                    isKeyguardLocked = false,
                    eventType = EVENT_WINDOW_STATE_CHANGED,
                    eventPackage = settingsPkg,
                    staleTrackedPackage = "com.transsion.XOSLauncher",
                    isSettingsLockActive = true,
                    extraLaunchersLower = dynamicLaunchers
                ),
                coordinator = kickCoord,
                nowElapsedMs = clockMs,
                onPerformHome = { livePkg ->
                    kicked.add(livePkg)
                    true
                },
                onScheduleBgKill = { pkgs -> bgKilled.addAll(pkgs) },
                onLockNow = { lockNowCount++ }
            )

            assertEquals(TopEventLockGateAction.KICK_SETTINGS_LOCK_ACTIVE, action)
            assertEquals(listOf(settingsPkg), kicked)
            assertTrue(bgKilled.contains(settingsPkg))
            assertTrue(bgKilled.contains("com.android.settings"))
            assertEquals(0, lockNowCount)
        }

        // Cross-OEM Accessibility sub-pages blocked while OEM root Settings dashboards stay allowed when not Settings-locked
        val samsungOneUiA11y = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = true,
                isProtectionActive = true,
                eventPackage = "com.samsung.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                windowTitle = "Installed apps",
                nodeText = "Accessibility Installed apps Blocker TalkBack"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), samsungOneUiA11y)

        val xiaomiRootDashboard = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                windowTitle = "Settings",
                nodeText = "About phone Connections Display Sound & vibration Additional settings"
            )
        )
        assertEquals(TamperDecision.Allow, xiaomiRootDashboard)
    }

    @Test
    fun buildPolicyConfig_matchesExactReleaseAndDebugStrictnessAndDurations() {
        assertTrue(BuildPolicyConfig.isFullStrictnessEnabled())

        // Debug mode values
        assertEquals(5_000L, BuildPolicyConfig.unlockCooldownMs(isDebug = true))
        assertEquals(10, BuildPolicyConfig.typingChallengeWordCount(isDebug = true))
        assertEquals(60_000L, BuildPolicyConfig.settingsLockDurationMs(isDebug = true))
        assertEquals(60_000L, BuildPolicyConfig.stage4PhoneLockDurationMs(isDebug = true))
        assertEquals(60_000L, BuildPolicyConfig.stage4TotalFocusDurationMs(isDebug = true))
        assertEquals(120_000L, BuildPolicyConfig.stage4TotalFocusSpanFromStartMs(isDebug = true))

        // Release mode values
        assertEquals(24L * 60L * 60_000L, BuildPolicyConfig.unlockCooldownMs(isDebug = false))
        assertEquals(40, BuildPolicyConfig.typingChallengeWordCount(isDebug = false))
        assertEquals(15L * 60_000L, BuildPolicyConfig.settingsLockDurationMs(isDebug = false))
        assertEquals(15L * 60_000L, BuildPolicyConfig.stage4PhoneLockDurationMs(isDebug = false))
        assertEquals(60L * 60_000L, BuildPolicyConfig.stage4TotalFocusDurationMs(isDebug = false))
        assertEquals(60L * 60_000L, BuildPolicyConfig.stage4TotalFocusSpanFromStartMs(isDebug = false))
    }

    @Test
    fun stage4EscalationAndPhoneLockout_enforcesSequentialDebugPhasesAndSafeRelockBehavior() {
        val store = InMemoryStateStore()
        val debugEngine = Engine(store)
        val savedFocusApps = mutableSetOf("com.whatsapp", "com.android.chrome")
        val savedSnapshot = savedFocusApps.toSet()

        var clockMs = 10_000L

        // Stages 0 -> 1 -> 2 -> 3 keep isPhoneLockoutActive == false
        val stage0 = debugEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.INITIAL_LOCK_15M, stage0)
        assertFalse(debugEngine.isPhoneLockoutActive(clockMs))

        clockMs += BuildPolicyConfig.DEBUG_SETTINGS_LOCK_DURATION_MS + 100L
        debugEngine.markLeftTamperTarget()
        val stage1 = debugEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_1_OF_3, stage1)
        assertFalse(debugEngine.isPhoneLockoutActive(clockMs))

        clockMs += BuildPolicyConfig.DEBUG_SETTINGS_LOCK_DURATION_MS + 100L
        debugEngine.markLeftTamperTarget()
        val stage2 = debugEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_2_OF_3, stage2)
        assertFalse(debugEngine.isPhoneLockoutActive(clockMs))

        clockMs += BuildPolicyConfig.DEBUG_SETTINGS_LOCK_DURATION_MS + 100L
        debugEngine.markLeftTamperTarget()
        val stage3 = debugEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.WARNING_3_OF_3, stage3)
        assertFalse(debugEngine.isPhoneLockoutActive(clockMs))

        // Stage 4: activates BOTH 1m phone lockout AND 2m Focus end (1m lockout followed by 1m testable Total Focus)
        clockMs += BuildPolicyConfig.DEBUG_SETTINGS_LOCK_DURATION_MS + 100L
        debugEngine.markLeftTamperTarget()
        val stage4 = debugEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H, stage4)
        assertTrue(debugEngine.isPhoneLockoutActive(clockMs))
        assertTrue(debugEngine.isStrictPenaltyFocusActive(clockMs))
        assertEquals(60_000L, debugEngine.getPhoneLockRemainingMs(clockMs))
        assertEquals(120_000L, debugEngine.getPenaltyFocusRemainingMs(clockMs))

        // Relock coordinator behavior during phone lockout
        val relockCoord = Stage4RelockCoordinator()
        var homeKicks = 0
        var lockNowCalls = 0
        var notifUpdates = 0
        var notifCancels = 0

        // Keyguard locked -> suppresses lockNow() completely
        assertEquals(
            Stage4RelockDecision.SUPPRESS_KEYGUARD_LOCKED,
            relockCoord.evaluateRelock(
                isScreenInteractive = true,
                isKeyguardLocked = true,
                isPhoneLockoutActive = true,
                isCallOrEmergencyInProgress = false,
                isHomeOrSystemUiPkg = false,
                isAdminActive = true,
                nowElapsedMs = clockMs + 500L,
                performHomeKick = { homeKicks++ },
                performLockNow = { lockNowCalls++; true }
            )
        )
        assertEquals(0, lockNowCalls)

        // Emergency or incoming call in progress -> allowed untouched
        assertEquals(
            Stage4RelockDecision.ALLOW_EMERGENCY_OR_CALL,
            relockCoord.evaluateRelock(
                isScreenInteractive = true,
                isKeyguardLocked = false,
                isPhoneLockoutActive = true,
                isCallOrEmergencyInProgress = true,
                isHomeOrSystemUiPkg = false,
                isAdminActive = true,
                nowElapsedMs = clockMs + 1_000L,
                performHomeKick = { homeKicks++ },
                performLockNow = { lockNowCalls++; true }
            )
        )
        assertEquals(0, lockNowCalls)

        // ACTION_USER_PRESENT while unlocked and no call -> kicks Home + re-locks immediately
        assertEquals(
            Stage4RelockDecision.RELOCK_NOW,
            relockCoord.evaluateRelock(
                isScreenInteractive = true,
                isKeyguardLocked = false,
                isPhoneLockoutActive = debugEngine.isPhoneLockoutActive(clockMs + 2_000L),
                isCallOrEmergencyInProgress = false,
                isHomeOrSystemUiPkg = false,
                isAdminActive = true,
                nowElapsedMs = clockMs + 2_000L,
                performHomeKick = { homeKicks++ },
                performLockNow = { lockNowCalls++; true },
                updateLockNotification = { notifUpdates++ }
            )
        )
        assertEquals(1, homeKicks)
        assertEquals(1, lockNowCalls)
        assertEquals(1, notifUpdates)

        // Debounced < 1500ms -> kicks non-home app if any, does NOT flood lockNow()
        assertEquals(
            Stage4RelockDecision.DEBOUNCED_KICK_ONLY,
            relockCoord.evaluateRelock(
                isScreenInteractive = true,
                isKeyguardLocked = false,
                isPhoneLockoutActive = debugEngine.isPhoneLockoutActive(clockMs + 2_500L),
                isCallOrEmergencyInProgress = false,
                isHomeOrSystemUiPkg = false,
                isAdminActive = true,
                nowElapsedMs = clockMs + 2_500L,
                performHomeKick = { homeKicks++ },
                performLockNow = { lockNowCalls++; true }
            )
        )
        assertEquals(1, lockNowCalls)

        // After 1 minute in Debug: phone lockout expires (unlocking allowed!), Total Focus continues for 1 more minute
        val phase2Clock = clockMs + 60_500L
        assertFalse(debugEngine.isPhoneLockoutActive(phase2Clock))
        assertTrue(debugEngine.isStrictPenaltyFocusActive(phase2Clock))
        assertEquals(59_500L, debugEngine.getPenaltyFocusRemainingMs(phase2Clock))

        assertEquals(
            Stage4RelockDecision.NONE_EXPIRED,
            relockCoord.evaluateRelock(
                isScreenInteractive = true,
                isKeyguardLocked = false,
                isPhoneLockoutActive = debugEngine.isPhoneLockoutActive(phase2Clock),
                isCallOrEmergencyInProgress = false,
                isHomeOrSystemUiPkg = false,
                isAdminActive = true,
                nowElapsedMs = phase2Clock,
                performLockNow = { lockNowCalls++; true },
                cancelLockNotification = { notifCancels++ }
            )
        )
        assertEquals(1, lockNowCalls)
        assertEquals(1, notifCancels)

        // After 2 minutes in Debug: Stage 4 completes and cleanly resets warningCount & hasServedInitialLock without altering focus_apps
        val finishedClock = clockMs + 120_500L
        assertFalse(debugEngine.isPhoneLockoutActive(finishedClock))
        assertFalse(debugEngine.isStrictPenaltyFocusActive(finishedClock))
        val cleanSnap = debugEngine.getStateSnapshot(finishedClock)
        assertEquals(0, cleanSnap.warningCount)
        assertFalse(cleanSnap.hasServedInitialLock)
        assertEquals(savedSnapshot, savedFocusApps)
    }

    @Test
    fun stage4TotalFocusMode_blocksUserAndSystemAppsAcrossAllOems_keepsOnlyMinimalPlumbingExempt() {
        val savedFocusApps = setOf("com.whatsapp", "com.bKash.customerapp", "com.sec.android.app.camera")

        val blockedInStage4 = listOf(
            "com.android.settings",
            "com.samsung.android.settings",
            "com.miui.securitycenter",
            "com.sec.android.app.camera",
            "com.google.android.apps.photos",
            "com.android.calculator2",
            "com.android.documentsui",
            "com.google.android.apps.messaging",
            "com.bKash.customerapp",
            "com.whatsapp"
        )
        for (pkg in blockedInStage4) {
            val exempt = OemPackageResolver.isStage4FocusExemptPackagePure(
                rawPkg = pkg,
                ownPackage = "com.blocker",
                isVoiceCallInProgress = false
            )
            assertFalse("$pkg must NOT be exempt during Stage 4 Total Focus", exempt)
            assertFalse(
                "$pkg must be blocked during Stage 4 Total Focus",
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = pkg,
                    isStrictPenaltyFocusActive = true,
                    isNormalFocusActive = false,
                    allowedUserPackages = savedFocusApps,
                    isSystemExempt = exempt
                )
            )
        }

        // Minimal non-crash & emergency plumbing MUST stay exempt
        val exemptInStage4 = listOf(
            "com.blocker",
            "com.google.android.dialer",
            "com.android.contacts",
            "com.transsion.XOSLauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.google.android.apps.nexuslauncher",
            "com.android.systemui",
            "android",
            "com.android.emergency",
            "com.samsung.android.incallui",
            "com.android.server.telecom",
            "com.oem.custom.emergencydialer"
        )
        for (pkg in exemptInStage4) {
            val exempt = OemPackageResolver.isStage4FocusExemptPackagePure(
                rawPkg = pkg,
                ownPackage = "com.blocker",
                dynamicEmergencyLower = setOf("com.oem.custom.emergencydialer"),
                isVoiceCallInProgress = false
            )
            assertTrue("$pkg must remain exempt during Stage 4 Total Focus", exempt)
            assertTrue(
                "$pkg must remain allowed during Stage 4 Total Focus",
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = pkg,
                    isStrictPenaltyFocusActive = true,
                    isNormalFocusActive = false,
                    allowedUserPackages = savedFocusApps,
                    isSystemExempt = exempt
                )
            )
        }

        // Active voice call also keeps dialer UI accessible
        assertTrue(
            OemPackageResolver.isStage4FocusExemptPackagePure(
                rawPkg = "com.google.android.dialer",
                ownPackage = "com.blocker",
                isVoiceCallInProgress = true
            )
        )
    }
}

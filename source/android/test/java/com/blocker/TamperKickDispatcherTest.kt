package com.blocker

import com.blocker.TamperKickDispatcher.EVENT_VIEW_CLICKED
import com.blocker.TamperKickDispatcher.EVENT_VIEW_FOCUSED
import com.blocker.TamperKickDispatcher.EVENT_VIEW_SCROLLED
import com.blocker.TamperKickDispatcher.EVENT_WINDOW_CONTENT_CHANGED
import com.blocker.TamperKickDispatcher.EVENT_WINDOW_STATE_CHANGED
import com.blocker.TamperKickDispatcher.HOME_KICK_COOLDOWN_MS
import com.blocker.TamperKickDispatcher.KickCoordinator
import com.blocker.TamperKickDispatcher.TopEventLockGateAction
import com.blocker.TamperKickDispatcher.TopEventLockGateInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TamperKickDispatcherTest {

    @Test
    fun settingsLockActive_kicksOutOfAndroidAndTranssionSettingsInStandardAndDeviceOwnerAndPausedFiltering_neverCallsLockNow() {
        val penaltyEngine = AccessibilityPenaltyController.Engine(AccessibilityPenaltyController.InMemoryStateStore())
        val strikeTimeMs = 50_000L
        penaltyEngine.onAccessibilityTamperDetected(isDebugBuild = false, isProtectionActive = true, nowElapsedMs = strikeTimeMs)
        assertTrue(penaltyEngine.isSettingsLockActive(strikeTimeMs + 1_000L))

        val cases = listOf(
            // Standard Mode, Settings pkg = com.android.settings, filtering active
            Triple("com.android.settings", false, false) to EVENT_WINDOW_STATE_CHANGED,
            // Device Owner Mode, Settings pkg = com.transsion.settings, 10-min filtering pause active, shield disabled, scrolled event
            Triple("com.transsion.settings", true, true) to EVENT_VIEW_SCROLLED,
            // Standard Mode, filtering pause active, focused event on com.android.settings
            Triple("com.android.settings", false, true) to EVENT_VIEW_FOCUSED,
            // Device Owner Mode, clicked event on com.transsion.settings
            Triple("com.transsion.settings", true, false) to EVENT_VIEW_CLICKED,
            // Window content changed while Settings resumed
            Triple("com.android.settings", false, true) to EVENT_WINDOW_CONTENT_CHANGED
        )

        var clockMs = 100_000L
        val coordinator = KickCoordinator()

        for ((modeTriple, evType) in cases) {
            val (liveSettingsPkg, isDeviceOwner, isFilteringPaused) = modeTriple
            clockMs += HOME_KICK_COOLDOWN_MS + 50L

            val kickedPackages = mutableListOf<String>()
            var curtainShown = 0
            var bannerShown = 0
            var lockNowCalls = 0
            var scheduledKillPkgs: List<String> = emptyList()

            val action = TamperKickDispatcher.evaluateTopSettingsLockEvent(
                input = TopEventLockGateInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwner = isDeviceOwner,
                    isFilteringPaused = isFilteringPaused,
                    isShieldEnabled = false,
                    isScreenInteractive = true,
                    isKeyguardLocked = false,
                    eventType = evType,
                    eventPackage = liveSettingsPkg,
                    // Intentionally stale foreground package must NEVER override live eventPackage
                    staleTrackedPackage = "com.transsion.XOSLauncher",
                    isSettingsLockActive = penaltyEngine.isSettingsLockActive(strikeTimeMs + 1_000L)
                ),
                coordinator = coordinator,
                nowElapsedMs = clockMs,
                onShowCurtain = { curtainShown++ },
                onPerformHome = { pkg ->
                    kickedPackages.add(pkg)
                    true
                },
                onScheduleBgKill = { pkgs -> scheduledKillPkgs = pkgs },
                onShowRemainingBanner = { bannerShown++ },
                onLockNow = { lockNowCalls++ }
            )

            assertEquals(TopEventLockGateAction.KICK_SETTINGS_LOCK_ACTIVE, action)
            assertEquals(listOf(liveSettingsPkg), kickedPackages)
            assertEquals(1, curtainShown)
            assertEquals(1, bannerShown)
            assertEquals(0, lockNowCalls)
            assertTrue(scheduledKillPkgs.contains(liveSettingsPkg))
            assertTrue(scheduledKillPkgs.contains("com.android.settings"))
            assertTrue(scheduledKillPkgs.contains("com.transsion.settings"))
        }

        // Launchers, SystemUI, IME keyboards, and self package are always skipped by dispatchKick
        assertTrue(TamperKickDispatcher.shouldSkipKickForPackage("com.transsion.XOSLauncher"))
        assertTrue(TamperKickDispatcher.shouldSkipKickForPackage("com.android.systemui"))
        assertTrue(TamperKickDispatcher.shouldSkipKickForPackage("com.google.android.inputmethod.latin"))
        assertTrue(TamperKickDispatcher.shouldSkipKickForPackage("com.blocker"))
        assertFalse(TamperKickDispatcher.shouldSkipKickForPackage("com.android.settings"))
        assertFalse(TamperKickDispatcher.shouldSkipKickForPackage("com.transsion.settings"))

        // 300ms monotonic cooldown prevents XOS Launcher flooding
        val throttled = coordinator.dispatchKick(
            currentForegroundPkg = "com.android.settings",
            isConfirmationDialog = false,
            isKeyguardLocked = false,
            nowElapsedMs = clockMs + 100L,
            performHomeAction = { true }
        )
        assertFalse(throttled)
    }

    @Test
    fun keyguardLocked_suppressesAllKicksCurtainsAndLockNowSoPhoneUnlockIsAlwaysAllowed() {
        val coordinator = KickCoordinator()
        var curtainShown = 0
        var homeCalls = 0
        var bannerShown = 0
        var lockNowCalls = 0

        val action = TamperKickDispatcher.evaluateTopSettingsLockEvent(
            input = TopEventLockGateInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = false,
                isFilteringPaused = false,
                isShieldEnabled = true,
                isScreenInteractive = true,
                isKeyguardLocked = true,
                eventType = EVENT_WINDOW_STATE_CHANGED,
                eventPackage = "com.android.settings",
                isSettingsLockActive = true
            ),
            coordinator = coordinator,
            nowElapsedMs = 200_000L,
            onShowCurtain = { curtainShown++ },
            onPerformHome = {
                homeCalls++
                true
            },
            onShowRemainingBanner = { bannerShown++ },
            onLockNow = { lockNowCalls++ }
        )

        assertEquals(TopEventLockGateAction.SUPPRESS_INACTIVE_OR_KEYGUARD, action)
        assertEquals(0, curtainShown)
        assertEquals(0, homeCalls)
        assertEquals(0, bannerShown)
        assertEquals(0, lockNowCalls)

        // Direct dispatchKick & delayed fresh-strike lock helper are also suppressed while Keyguard is locked
        assertFalse(
            coordinator.dispatchKick(
                currentForegroundPkg = "com.transsion.settings",
                isKeyguardLocked = true,
                nowElapsedMs = 200_000L,
                performHomeAction = {
                    homeCalls++
                    true
                }
            )
        )
        assertEquals(0, homeCalls)
        assertFalse(TamperKickDispatcher.shouldExecuteDelayedStrikeLock(isScreenInteractive = true, isKeyguardLocked = true))
        assertFalse(TamperKickDispatcher.shouldExecuteDelayedStrikeLock(isScreenInteractive = false, isKeyguardLocked = false))
        assertTrue(TamperKickDispatcher.shouldExecuteDelayedStrikeLock(isScreenInteractive = true, isKeyguardLocked = false))
    }

    @Test
    fun actionUserPresent_neverCallsLockNow_andOnlyDispatchesHomeIfSettingsRemainedForegroundDuringActive15mLock() {
        val coordinator = KickCoordinator()
        var homeCalls = 0
        val kickedPkgs = mutableListOf<String>()
        var lockNowCalls = 0

        // 1. Settings remained resumed underneath lock screen while 15m Settings lock is active -> kicks HOME only, NEVER locks
        val kickedOnUnlock = TamperKickDispatcher.evaluateUserPresentUnlock(
            isScreenInteractive = true,
            isKeyguardLocked = false,
            isSettingsLockActive = true,
            resumedRootPkg = "com.transsion.settings",
            coordinator = coordinator,
            nowElapsedMs = 300_000L,
            onPerformHome = { pkg ->
                homeCalls++
                kickedPkgs.add(pkg)
                true
            },
            onLockNow = { lockNowCalls++ }
        )

        assertTrue(kickedOnUnlock)
        assertEquals(1, homeCalls)
        assertEquals(listOf("com.transsion.settings"), kickedPkgs)
        assertEquals(0, lockNowCalls)

        // 2. Launcher resumed underneath lock screen -> zero HOME calls, zero lockNow calls
        homeCalls = 0
        kickedPkgs.clear()
        val launcherOnUnlock = TamperKickDispatcher.evaluateUserPresentUnlock(
            isScreenInteractive = true,
            isKeyguardLocked = false,
            isSettingsLockActive = true,
            resumedRootPkg = "com.transsion.XOSLauncher",
            coordinator = coordinator,
            nowElapsedMs = 301_000L,
            onPerformHome = { pkg ->
                homeCalls++
                kickedPkgs.add(pkg)
                true
            },
            onLockNow = { lockNowCalls++ }
        )

        assertFalse(launcherOnUnlock)
        assertEquals(0, homeCalls)
        assertEquals(0, lockNowCalls)
    }
}

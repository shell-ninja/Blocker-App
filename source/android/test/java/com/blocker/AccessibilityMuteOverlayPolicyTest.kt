package com.blocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityMuteOverlayPolicyTest {

    @Test
    fun accessibilityDetailInSettings_keepsOverlayVisible_andIgnoresSelfEventWhileSettingsIsRoot() {
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = true,
                activeRootPackage = "com.android.settings",
                rootTextLower = "accessibility blocker use blocker shortcut",
                isToggleVisibleOnScreen = true
            )
        )
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.blocker",
                activeRootPackage = "com.android.settings",
                appPackage = "com.blocker"
            )
        )
    }

    @Test
    fun transitioningToLauncherHome_triggersImmediateDismissal() {
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.transsion.hilauncher",
                activeRootPackage = "com.transsion.hilauncher"
            )
        )
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.google.android.apps.nexuslauncher",
                activeRootPackage = null
            )
        )
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = true,
                activeRootPackage = "com.transsion.hilauncher",
                rootTextLower = "home launcher",
                isToggleVisibleOnScreen = true
            )
        )
    }

    @Test
    fun transitioningToRecentsOrOtherApps_triggersImmediateDismissal() {
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.android.systemui",
                activeRootPackage = "com.android.systemui"
            )
        )
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.blocker",
                activeRootPackage = "com.blocker",
                appPackage = "com.blocker"
            )
        )
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = "com.android.chrome",
                activeRootPackage = "com.android.chrome"
            )
        )
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = true,
                activeRootPackage = "com.android.systemui",
                rootTextLower = "recents clear all",
                isToggleVisibleOnScreen = true
            )
        )
    }

    @Test
    fun navigatingBackToAccessibilityListOrNullRootOrOffscreenToggle_dismissesImmediately() {
        // Back to main Accessibility list
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = true,
                activeRootPackage = "com.android.settings",
                rootTextLower = "accessibility downloaded apps talkback select to speak blocker",
                isToggleVisibleOnScreen = true
            )
        )

        // Null root window
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = true,
                eventPackage = null,
                activeRootPackage = null
            )
        )
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = false,
                activeRootPackage = null,
                rootTextLower = "",
                isToggleVisibleOnScreen = false
            )
        )

        // Scrolled toggle off-screen or screen turned off
        assertFalse(
            AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwner = true,
                isScreenInteractive = true,
                hasActiveRoot = true,
                activeRootPackage = "com.android.settings",
                rootTextLower = "accessibility blocker use blocker",
                isToggleVisibleOnScreen = false
            )
        )
        assertTrue(
            AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                isScreenInteractive = false,
                eventPackage = "com.android.settings",
                activeRootPackage = "com.android.settings"
            )
        )
    }
}

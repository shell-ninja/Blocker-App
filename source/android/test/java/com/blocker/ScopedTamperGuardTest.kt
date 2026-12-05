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

class ScopedTamperGuardTest {

    @Test
    fun scenario01_protectionOff_appInfoAndSettingsAllowed() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                eventPackage = "com.android.settings",
                windowTitle = "Blocker",
                nodeText = "App info Uninstall Force stop Clear storage"
            )
        )
        assertFalse(res.isBlocked)
    }

    @Test
    fun scenario02_debugBuild_appInfoAndSettingsAllowed() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = true,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                windowTitle = "Blocker",
                nodeText = "App info Uninstall Force stop Clear storage"
            )
        )
        assertFalse(res.isBlocked)
    }

    @Test
    fun scenario03_releaseAndProtectionOn_blockerAppInfoBlocked() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.InstalledAppDetails",
                windowTitle = "Blocker",
                nodeText = "Uninstall Force stop Storage & cache"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), res)
    }

    @Test
    fun scenario04_releaseAndProtectionOn_packageInstallerUninstallBlocked() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.google.android.packageinstaller",
                nodeText = "Blocker Do you want to uninstall this app? Cancel OK"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_B_UNINSTALL), res)
    }

    @Test
    fun scenario05_releaseAndProtectionOn_packageInstallerUpdateAllowed() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.google.android.packageinstaller",
                nodeText = "Blocker Do you want to update this app? Cancel Update"
            )
        )
        assertFalse(res.isBlocked)
    }

    @Test
    fun scenario06_releaseAndProtectionOn_accessibilityDisableBlocked() {
        val detailRes = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Use Blocker Blocker shortcut"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), detailRes)

        val rowClickRes = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_VIEW_CLICKED,
                nodeText = "Accessibility Downloaded apps TalkBack Blocker",
                clickedText = "Blocker"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), rowClickRes)
    }

    @Test
    fun scenario07_releaseAndProtectionOn_deviceAdminActive_deactivateBlocked() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Blocker Device admin app Deactivate this device admin app"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), res)
    }

    @Test
    fun scenario08_releaseAndProtectionOn_deviceAdminInactive_activateAllowed() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = false,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Activate device admin app? Blocker Activate"
            )
        )
        assertFalse(res.isBlocked)
    }

    @Test
    fun scenario09_releaseAndProtectionOn_parentSystemAllowed_innerDateTimeBlocked() {
        val parentSystem = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_CONTENT_CHANGED,
                nodeText = "System Languages Date & time Backup System update Developer options"
            )
        )
        assertFalse(parentSystem.isBlocked)

        val innerDateTime = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                eventType = EVENT_WINDOW_STATE_CHANGED,
                nodeText = "Date & time Set time automatically Set time zone automatically"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_E_DATE_TIME), innerDateTime)
    }

    @Test
    fun scenario10_releaseAndProtectionOn_filteringPauseActive_tamperStillBlocked() {
        val appInfo = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isFilteringPaused = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Force stop Uninstall Storage & cache"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), appInfo)

        val uninstall = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isFilteringPaused = true,
                eventPackage = "com.google.android.packageinstaller",
                nodeText = "Blocker Do you want to uninstall this app?"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_B_UNINSTALL), uninstall)

        val a11y = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isFilteringPaused = true,
                eventPackage = "com.android.settings",
                nodeText = "Turning off Blocker Stop"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), a11y)
    }

    @Test
    fun scenario11_releaseAndProtectionOn_adbWindowActive_debuggingAllowed_appInfoAndUninstallBlocked() {
        val debugging = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.development.DevelopmentSettingsDashboardActivity",
                nodeText = "Developer options USB debugging Wireless debugging"
            )
        )
        assertFalse(debugging.isBlocked)

        val appInfo = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Uninstall Force stop"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), appInfo)

        val uninstall = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.packageinstaller",
                nodeText = "Do you want to uninstall Blocker?"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_B_UNINSTALL), uninstall)

        val dateTime = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                nodeText = "Date & time Set time automatically Set time zone automatically"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_E_DATE_TIME), dateTime)

        val a11y = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Use Blocker Blocker shortcut"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), a11y)

        val adminDeactivate = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = true,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Blocker Device admin app Deactivate this device admin app"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), adminDeactivate)

        val adminReactivate = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceAdminActive = false,
                isAdbSetupWindowActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Activate device admin app? Blocker Activate"
            )
        )
        assertFalse(adminReactivate.isBlocked)
    }

    @Test
    fun scenario12_releaseAndProtectionOn_messagingAppsNeverBlocked() {
        val whatsapp = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.whatsapp",
                nodeText = "Try Blocker Uninstall Date & time"
            )
        )
        assertFalse(whatsapp.isBlocked)

        val messenger = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.facebook.orca",
                nodeText = "Blocker Uninstall Date & time"
            )
        )
        assertFalse(messenger.isBlocked)
    }

    @Test
    fun scenario13_deviceOwnerAndProtectionOn_allowsSettingsWithoutHomeKicks() {
        val appInfo = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.InstalledAppDetails",
                nodeText = "Blocker Uninstall Force stop Storage & cache"
            )
        )
        assertFalse(appInfo.isBlocked)

        val deviceAdmin = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                isDeviceAdminActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.applications.DeviceAdminAdd",
                nodeText = "Blocker Device admin app Deactivate this device admin app"
            )
        )
        assertFalse(deviceAdmin.isBlocked)

        val accessibility = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Use Blocker Blocker shortcut"
            )
        )
        assertFalse(accessibility.isBlocked)
    }
}

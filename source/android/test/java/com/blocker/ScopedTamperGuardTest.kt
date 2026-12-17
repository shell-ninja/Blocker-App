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
    fun scenario02_debugBuild_appInfoAndSettingsEnforcedIdenticallyToRelease() {
        val res = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = true,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                windowTitle = "Blocker",
                nodeText = "App info Uninstall Force stop Clear storage"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), res)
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
    fun scenario13_deviceOwnerAndProtectionOn_enforcesAppInfoAdminAndAccessibility() {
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
        assertEquals(TamperDecision.Block(TamperRule.RULE_A_APP_INFO), appInfo)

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
        assertEquals(TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN), deviceAdmin)

        val accessibility = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                isDeviceOwnerLocked = true,
                eventPackage = "com.android.settings",
                nodeText = "Blocker Use Blocker Blocker shortcut"
            )
        )
        assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), accessibility)
    }

    @Test
    fun scenario14_accessibilitySettingsFullPageBlock_excludesMainSettingsDashboardAndRespectsProtectionOff() {
        // 1. Main Android & XOS Settings home dashboard (listing Accessibility alongside Battery/Display/Storage/Wi-Fi) -> NOT blocked
        val stockDashboard = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.android.settings",
                className = "com.android.settings.homepage.SettingsHomepageActivity",
                windowTitle = "Settings",
                nodeText = "Search settings Network & internet Wi-Fi Connected devices Battery Display Storage Sound & vibration Accessibility About phone"
            )
        )
        assertFalse(stockDashboard.isBlocked)

        val xosDashboard = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.transsion.settings",
                className = "com.android.settings.SubSettings",
                windowTitle = "Settings",
                nodeText = "My Phone Wi-Fi SIM & network Display Storage Battery Sound & vibration Accessibility"
            )
        )
        assertFalse(xosDashboard.isBlocked)

        // 2. Top-level Accessibility, Downloaded/Installed Services, Search jump, Blocker detail & Stop dialog -> BLOCKED in Standard & DO & filtering pause
        for (doLocked in listOf(false, true)) {
            val topLevelA11y = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    eventPackage = "com.android.settings",
                    className = "com.android.settings.accessibility.AccessibilitySettings",
                    windowTitle = "Accessibility",
                    nodeText = "Downloaded apps Screen readers Color and motion Interaction controls"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), topLevelA11y)

            val downloadedServices = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    eventPackage = "com.android.settings",
                    className = "com.android.settings.SubSettings",
                    windowTitle = "Downloaded apps",
                    nodeText = "TalkBack Select to Speak Accessibility services Blocker"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), downloadedServices)

            val installedServices = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    eventPackage = "com.transsion.settings",
                    className = "com.android.settings.SubSettings",
                    windowTitle = "Installed services",
                    nodeText = "Accessibility services Blocker"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), installedServices)

            val searchJump = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    isFilteringPaused = true,
                    eventPackage = "com.google.android.settings.intelligence",
                    className = "com.android.settings.SubSettings",
                    windowTitle = "Accessibility",
                    nodeText = "Downloaded apps TalkBack Screen readers"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), searchJump)

            val blockerDetail = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    eventPackage = "com.android.settings",
                    className = "com.android.settings.accessibility.ToggleAccessibilityServicePreferenceFragment",
                    nodeText = "Blocker Use Blocker Blocker shortcut"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), blockerDetail)

            val stopDialog = ScopedTamperGuard.evaluate(
                TamperEvalInput(
                    isDebugBuild = false,
                    isProtectionActive = true,
                    isDeviceOwnerLocked = doLocked,
                    eventPackage = "com.android.settings",
                    nodeText = "Stop Blocker? Tapping Stop will turn off Blocker Stop Cancel"
                )
            )
            assertEquals(TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY), stopDialog)
        }

        // 3. Initial setup / Protection Mode OFF -> Accessibility Settings remain completely accessible
        val setupOffA11y = ScopedTamperGuard.evaluate(
            TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = false,
                eventPackage = "com.android.settings",
                className = "com.android.settings.accessibility.AccessibilitySettings",
                windowTitle = "Accessibility",
                nodeText = "Downloaded apps Blocker Use Blocker"
            )
        )
        assertFalse(setupOffA11y.isBlocked)
    }
}

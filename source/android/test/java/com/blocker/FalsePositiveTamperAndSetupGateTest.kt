package com.blocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FalsePositiveTamperAndSetupGateTest {

    @Test
    fun tamperScanning_ignoresNonSystemAppsAndApkDeletions() {
        // Non-system apps (Gemini, Chrome, WhatsApp, File Manager) must never be tamper hosts
        assertFalse(ScopedTamperGuard.isExplicitSystemTamperHost("com.google.android.apps.bard", null))
        assertFalse(ScopedTamperGuard.isExplicitSystemTamperHost("com.android.chrome", null))
        assertFalse(ScopedTamperGuard.isExplicitSystemTamperHost("com.whatsapp", null))
        assertFalse(ScopedTamperGuard.isExplicitSystemTamperHost("com.google.android.apps.nbu.files", null))

        // SystemUI is only allowed for explicit system/device-admin/permission dialogs
        assertFalse(ScopedTamperGuard.isExplicitSystemTamperHost("com.android.systemui", null, textLower = "notification shade"))
        assertTrue(ScopedTamperGuard.isExplicitSystemTamperHost("com.android.systemui", null, textLower = "device admin deactivate"))

        // Explicit system tamper packages are allowed
        assertTrue(ScopedTamperGuard.isExplicitSystemTamperHost("com.android.settings", null))
        assertTrue(ScopedTamperGuard.isExplicitSystemTamperHost("com.google.android.packageinstaller", null))
        assertTrue(ScopedTamperGuard.isExplicitSystemTamperHost("com.vivo.permissionmanager", null))
        assertTrue(ScopedTamperGuard.isExplicitSystemTamperHost("com.iqoo.secure", null))

        // Deleting blocker.apk must never trigger Rule B uninstall
        assertTrue(ScopedTamperGuard.hasApkFileReference("delete blocker-release-1.0.7.2.apk?"))
        val decisionApkDelete = ScopedTamperGuard.evaluate(
            ScopedTamperGuard.TamperEvalInput(
                isDebugBuild = false,
                isProtectionActive = true,
                eventPackage = "com.google.android.packageinstaller",
                nodeText = "Delete blocker.apk from Downloads?"
            )
        )
        assertFalse(decisionApkDelete.isBlocked)
    }

    @Test
    fun setupCompletionAndSettingsExitGraceGate_preventsPostSetupSelfLock() {
        // Not armed while onboarding/setup is incomplete
        assertFalse(
            ScopedTamperGuard.isTamperEngineArmedPure(
                isSetupComplete = false,
                isProtectionActive = true,
                hasExitedSettingsSinceConnect = true,
                elapsedSinceConnectMs = 60_000L
            )
        )

        // Not armed right after onServiceConnected while user hasn't exited Settings yet (< 20s)
        assertFalse(
            ScopedTamperGuard.isTamperEngineArmedPure(
                isSetupComplete = true,
                isProtectionActive = true,
                hasExitedSettingsSinceConnect = false,
                elapsedSinceConnectMs = 5_000L
            )
        )

        // Armed immediately once user exits Settings after setup is complete
        assertTrue(
            ScopedTamperGuard.isTamperEngineArmedPure(
                isSetupComplete = true,
                isProtectionActive = true,
                hasExitedSettingsSinceConnect = true,
                elapsedSinceConnectMs = 500L
            )
        )

        // Also armed after 20s post-setup grace window expires
        assertTrue(
            ScopedTamperGuard.isTamperEngineArmedPure(
                isSetupComplete = true,
                isProtectionActive = true,
                hasExitedSettingsSinceConnect = false,
                elapsedSinceConnectMs = 20_000L
            )
        )
    }
}

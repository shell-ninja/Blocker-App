package com.blocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusPlayStoreAndFastPathTest {

    private val stores = listOf(
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.xiaomi.mipicks",
        "com.heytap.market",
        "com.bbk.appstore",
        "com.transsion.phoenix",
        "com.afmobi.palmplay",
        "com.huawei.appmarket"
    )

    @Test
    fun playStoreAndOemStores_areStrictlyBlockedInFocusModeUnlessExplicitlyAllowed() {
        for (store in stores) {
            assertTrue("Expected $store to be recognized as app store", SystemExemptions.isAppStorePackage(store))
            assertFalse(
                "Store $store must NEVER be system-exempt in Focus Mode",
                SystemExemptions.isNeverBlockPackagePure(
                    rawPkg = store,
                    ownPackage = "com.blocker",
                    launcherPackagesLower = SystemExemptions.KNOWN_LAUNCHERS,
                    imePackagesLower = setOf("com.google.android.inputmethod.latin"),
                    emergencyAndDialerLower = SystemExemptions.DIALER_PACKAGES
                )
            )

            assertFalse(
                "Store $store must be blocked during normal Focus Mode when not allowed",
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = store,
                    isStrictPenaltyFocusActive = false,
                    isNormalFocusActive = true,
                    allowedUserPackages = setOf("com.whatsapp"),
                    isSystemExempt = false
                )
            )
        }

        // Allowed ONLY when explicitly added to Focus Mode's Allowed Apps list (normal Focus)
        assertTrue(
            FocusEnforcer.isPackageAllowedUnderFocus(
                pkg = "com.android.vending",
                isStrictPenaltyFocusActive = false,
                isNormalFocusActive = true,
                allowedUserPackages = setOf("com.android.vending"),
                isSystemExempt = false
            )
        )

        // Stage 4 Total Focus still blocks even explicitly allowed apps
        assertFalse(
            FocusEnforcer.isPackageAllowedUnderFocus(
                pkg = "com.android.vending",
                isStrictPenaltyFocusActive = true,
                isNormalFocusActive = true,
                allowedUserPackages = setOf("com.android.vending"),
                isSystemExempt = false
            )
        )
    }

    @Test
    fun essentialRuntimePackages_remainExemptDuringNormalFocusMode() {
        val essential = listOf(
            "com.blocker",
            "com.android.systemui",
            "com.android.launcher3",
            "com.transsion.xoslauncher",
            "com.sec.android.app.launcher",
            "com.google.android.inputmethod.latin",
            "com.android.emergency",
            "com.android.server.telecom"
        )
        for (pkg in essential) {
            assertFalse("Essential runtime $pkg must not be treated as app store", SystemExemptions.isAppStorePackage(pkg))
            assertTrue(
                "Essential runtime $pkg must remain exempt in normal Focus Mode",
                SystemExemptions.isNeverBlockPackagePure(
                    rawPkg = pkg,
                    ownPackage = "com.blocker",
                    launcherPackagesLower = SystemExemptions.KNOWN_LAUNCHERS,
                    imePackagesLower = setOf("com.google.android.inputmethod.latin"),
                    emergencyAndDialerLower = SystemExemptions.DIALER_PACKAGES
                )
            )
            assertTrue(
                FocusEnforcer.isPackageAllowedUnderFocus(
                    pkg = pkg,
                    isStrictPenaltyFocusActive = false,
                    isNormalFocusActive = true,
                    allowedUserPackages = emptySet(),
                    isSystemExempt = true
                )
            )
        }
    }
}

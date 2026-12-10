package com.blocker

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.UserManager

/**
 * Release-only kernel-level Device Owner protection engine.
 * - Release (!BuildConfig.DEBUG): enforces full OS lockdown when Device Owner + active.
 * - Debug (BuildConfig.DEBUG): skips destructive locks so testing/uninstall/ADB stay frictionless.
 */
object DeviceOwnerController {

    @Volatile
    var isMaxLockdownActive: Boolean = false
        private set

    val MANAGED_BROWSER_PACKAGES = listOf(
        // Chrome
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.chromium.chrome",
        // Microsoft Edge
        "com.microsoft.emmx",
        "com.microsoft.emmx.beta",
        "com.microsoft.emmx.canary",
        // Samsung Internet
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        // Brave
        "com.brave.browser",
        "com.brave.browser_beta",
        "com.brave.browser_nightly",
        // Vivaldi
        "com.vivaldi.browser",
        "com.vivaldi.browser.snapshot",
        // Opera
        "com.opera.browser",
        "com.opera.browser.beta",
        "com.opera.gx",
        "com.opera.mini.native",
        "com.opera.mini.native.beta",
        "com.opera.touch",
        // Firefox
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        // DuckDuckGo / Ecosia / Kiwi
        "com.duckduckgo.mobile.android",
        "com.ecosia.android",
        "com.kiwibrowser.browser"
    )

    private fun isPackageInstalled(context: Context, pkg: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg, 0)
        }
        true
    }.getOrDefault(false)

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context, BlockerDeviceAdminReceiver::class.java)

    fun isDeviceOwner(context: Context): Boolean = runCatching {
        dpm(context)?.isDeviceOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun isActiveMaxLockdown(context: Context): Boolean =
        isDeviceOwner(context) && isMaxLockdownActive

    private fun unknownSourcesRestriction(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY
        } else {
            @Suppress("DEPRECATION")
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES
        }

    @Suppress("UNUSED_PARAMETER")
    fun shouldEnforceUnknownSourcesRestriction(
        isDebugBuild: Boolean,
        isDeviceOwner: Boolean,
        isProtectionActive: Boolean,
        isDo15MinWindowActive: Boolean
    ): Boolean = isDeviceOwner && isProtectionActive && !isDo15MinWindowActive

    @Suppress("UNUSED_PARAMETER")
    fun shouldLiftUnknownSourcesRestrictionForWindow(
        isDebugBuild: Boolean,
        isDeviceOwner: Boolean,
        isDo15MinWindowActive: Boolean
    ): Boolean = isDeviceOwner && isDo15MinWindowActive

    /**
     * High-security Device Owner lockdown (active in both Release and Debug).
     * Enforces uninstall block, user control disable (blocks Force Stop / Clear Data / RAM cleaners),
     * Date & Time lock + auto-time, USB/Wireless Debugging lock, and unknown-source APK sideloading lock.
     */
    fun applyMaxLockdown(context: Context, blockedPackages: Set<String> = BlockerStore.set(context, "apps")) {
        if (!isDeviceOwner(context)) {
            isMaxLockdownActive = false
            return
        }
        if (!ProtectionStateCache.isProtectionActiveNow(context)) {
            isMaxLockdownActive = false
            return
        }

        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)

        val uninstallOk = runCatching { dpm.setUninstallBlocked(admin, context.packageName, true); true }.getOrDefault(false)
        val userCtrlOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { dpm.setUserControlDisabledPackages(admin, listOf(context.packageName)); true }.getOrDefault(false)
        } else true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { dpm.setAutoTimeEnabled(admin, true) }
        }
        val timeOk = runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME); true }.getOrDefault(false)
        // Immediately terminate any 5-minute pre-Device-Owner setup window before evaluating unlock gate
        TamperGuardPolicy.closePreDoSetupWindowStateOnly(context)
        val adbWindowOpen = TamperGuardPolicy.isAdbSetupWindowActive(context) &&
            TamperGuardPolicy.getAdbUnlockMode(context) == DebuggingUnlockMode.DO_CHALLENGE_15M
        val sideloadRestriction = unknownSourcesRestriction()
        if (adbWindowOpen) {
            runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
            runCatching { dpm.clearUserRestriction(admin, sideloadRestriction) }
        } else {
            runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
            runCatching { dpm.addUserRestriction(admin, sideloadRestriction) }
        }

        val adultMatched = runCatching {
            com.blocker.data.AdultAppBlockEngine.findMatchingInstalledPackages(context)
        }.getOrDefault(emptySet())
        syncBlockedPackages(context, blockedPackages + adultMatched, suspend = true)
        syncSafeSearchRestrictions(context, forceActive = true)
        isMaxLockdownActive = uninstallOk && userCtrlOk && timeOk
    }

    fun buildManagedBrowserRestrictionsMap(enforceSafeSearch: Boolean): Map<String, Any> {
        if (!enforceSafeSearch) return emptyMap()
        return linkedMapOf(
            "ForceGoogleSafeSearch" to true,
            "ForceBingSafeSearch" to true,
            "ForceYouTubeRestrict" to 2,
            "DnsOverHttpsMode" to "off"
        )
    }

    /**
     * Tier 1 OS-level SafeSearch & Private DNS Family DoT enforcement for Device Owner.
     * - Enforces Private DNS Family (`family.adguard-dns.com`) + `DISALLOW_CONFIG_PRIVATE_DNS` on API 29+.
     * - Pushes managed enterprise browser policies (`ForceGoogleSafeSearch`, `ForceBingSafeSearch`,
     *   `ForceYouTubeRestrict`, and `DnsOverHttpsMode`) to all installed compatible browsers without
     *   restricting Incognito / Private browsing tabs, restoring opportunistic DNS when unlocked.
     */
    fun syncSafeSearchRestrictions(context: Context, forceActive: Boolean? = null) {
        if (!isDeviceOwner(context)) return
        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)

        val protectionActive = forceActive ?: ProtectionStateCache.isProtectionActiveNow(context)
        val enforceSafeSearch = protectionActive && BlockerStore.enforceSafeSearchGuard(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (enforceSafeSearch) {
                runCatching { dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, "family.adguard-dns.com") }
                runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS) }
            } else {
                runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS) }
                runCatching { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
            }
        }

        val policyMap = buildManagedBrowserRestrictionsMap(enforceSafeSearch)
        val restrictions = Bundle().apply {
            for ((key, value) in policyMap) {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                }
            }
        }

        for (pkg in MANAGED_BROWSER_PACKAGES) {
            if (!isPackageInstalled(context, pkg)) continue
            runCatching {
                dpm.setApplicationRestrictions(admin, pkg, Bundle(restrictions))
            }
        }
    }

    /**
     * Toggles DISALLOW_DEBUGGING_FEATURES & DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY cleanly when
     * Device Owner is active during the 15-minute temporary debugging/update window without relaxing
     * Uninstall, Force Stop, Clear Data, Device Admin, or Date & Time locks.
     */
    fun setDebuggingAllowedTemporarily(context: Context, allowed: Boolean) {
        if (!isDeviceOwner(context)) return
        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)
        val sideloadRestriction = unknownSourcesRestriction()
        if (allowed) {
            runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
            runCatching { dpm.clearUserRestriction(admin, sideloadRestriction) }
        } else if (ProtectionStateCache.isProtectionActiveNow(context)) {
            enforceDebuggingAndSideloadLockdownNow(context)
        }
    }

    /**
     * Tier 1 OS-level shutdown for Device Owner: enforces DISALLOW_DEBUGGING_FEATURES
     * and DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY plus belt-and-suspenders global flags.
     */
    fun enforceDebuggingAndSideloadLockdownNow(context: Context) {
        if (!isDeviceOwner(context)) return
        if (!ProtectionStateCache.isProtectionActiveNow(context)) return
        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)
        runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
        @Suppress("DEPRECATION")
        runCatching { dpm.setGlobalSetting(admin, android.provider.Settings.Global.ADB_ENABLED, "0") }
        @Suppress("DEPRECATION")
        runCatching { dpm.setGlobalSetting(admin, "adb_wifi_enabled", "0") }
        runCatching { dpm.addUserRestriction(admin, unknownSourcesRestriction()) }
    }

    fun applyProtectionPolicies(context: Context, blockedPackages: Set<String> = emptySet()) {
        applyMaxLockdown(context, blockedPackages)
    }

    fun releaseProtectionPolicies(context: Context, previouslyBlocked: Set<String> = emptySet()) {
        isMaxLockdownActive = false
        if (!isDeviceOwner(context)) return
        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)

        runCatching { dpm.setUninstallBlocked(admin, context.packageName, false) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { dpm.setUserControlDisabledPackages(admin, emptyList()) }
        }
        runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME) }
        runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }
        runCatching { dpm.clearUserRestriction(admin, unknownSourcesRestriction()) }
        syncSafeSearchRestrictions(context, forceActive = false)

        val adultMatched = runCatching {
            com.blocker.data.AdultAppBlockEngine.findMatchingInstalledPackages(context)
        }.getOrDefault(emptySet())
        syncBlockedPackages(context, previouslyBlocked + adultMatched, suspend = false)
    }

    fun syncBlockedPackages(context: Context, packages: Set<String>, suspend: Boolean = true) {
        if (!isDeviceOwner(context)) return
        val dpm = dpm(context) ?: return
        val admin = adminComponent(context)

        val safePackages = packages.filter { pkg ->
            pkg != context.packageName &&
                !SystemExemptions.isNeverBlockPackage(context, pkg) &&
                !MessagingAppExclusions.isExcludedMessagingApp(context, pkg)
        }.toTypedArray()

        if (safePackages.isNotEmpty()) {
            runCatching { dpm.setPackagesSuspended(admin, safePackages, suspend) }
        }
    }

    fun clearDeviceOwner(context: Context): Boolean {
        if (!isDeviceOwner(context)) return false
        val dpm = dpm(context) ?: return false
        releaseProtectionPolicies(context, BlockerStore.set(context, "apps"))
        return runCatching {
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
            true
        }.getOrDefault(false)
    }

    fun getAdbCommand(context: Context): String {
        val admin = adminComponent(context)
        return "adb shell dpm set-device-owner ${context.packageName}/${admin.className}"
    }
}

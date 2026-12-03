package com.blocker

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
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

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context, BlockerDeviceAdminReceiver::class.java)

    fun isDeviceOwner(context: Context): Boolean = runCatching {
        dpm(context)?.isDeviceOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun isActiveMaxLockdown(context: Context): Boolean =
        !BuildConfig.DEBUG && isDeviceOwner(context) && isMaxLockdownActive

    /**
     * Release-only high-security Device Owner lockdown.
     * Enforces uninstall block, user control disable (blocks Force Stop / Clear Data / RAM cleaners),
     * Date & Time lock + auto-time, and USB/Wireless Debugging lock.
     */
    fun applyMaxLockdown(context: Context, blockedPackages: Set<String> = BlockerStore.set(context, "apps")) {
        if (!isDeviceOwner(context)) {
            isMaxLockdownActive = false
            return
        }
        val isRelease = !BuildConfig.DEBUG
        if (!isRelease) {
            releaseProtectionPolicies(context, blockedPackages)
            return
        }
        if (!BlockerStore.active(context)) {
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
        runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES) }

        syncBlockedPackages(context, blockedPackages, suspend = true)
        isMaxLockdownActive = uninstallOk && userCtrlOk && timeOk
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

        syncBlockedPackages(context, previouslyBlocked, suspend = false)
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

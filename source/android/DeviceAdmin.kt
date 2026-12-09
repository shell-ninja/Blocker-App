package com.blocker

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import androidx.core.app.NotificationCompat

/**
 * Helper to manage Device Owner operations, Safe Boot restriction, and deactivation.
 */
object DeviceOwnerHelper {
    fun guardEngaged(context: Context): Boolean =
        BlockerStore.active(context) && BlockerStore.shield(context) &&
        !BlockerStore.guardOpen(context, "protection") && !BlockerStore.guardOpen(context, "shield")

    fun getAdminComponent(context: Context): ComponentName {
        return ComponentName(context, BlockerDeviceAdminReceiver::class.java)
    }

    fun isDeviceOwner(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.isDeviceOwnerApp(context.packageName) == true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * When the app is a Device Owner, enforce DISALLOW_SAFE_BOOT so users cannot
     * bypass protection by booting into Android Safe Mode (Volume Down during boot).
     * Wrapped in try-catch so normal Device Admin mode is unaffected.
     */
    fun enforceDisallowSafeBoot(context: Context) {
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                val admin = getAdminComponent(context)
                val guardOn = guardEngaged(context)
                try {
                    if (guardOn) {
                        dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                    } else {
                        dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                    }
                } catch (_: Exception) {}
                try {
                    dpm.setUninstallBlocked(admin, context.packageName, guardOn)
                } catch (_: Exception) {}
                // Freeze / hide scheduled power-off packages so RTC hardware alarms cannot trigger
                val scheduledPowerPackages = listOf(
                    "com.mediatek.schpwronoff",
                    "com.coloros.oppopowermanager",
                    "com.vivo.scheduledpower"
                )
                for (p in scheduledPowerPackages) {
                    try {
                        dpm.setApplicationHidden(admin, p, guardOn)
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    fun updateUninstallBlocked(context: Context, blocked: Boolean) {
        val effectiveBlocked = blocked
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                val admin = getAdminComponent(context)
                dpm.setUninstallBlocked(admin, context.packageName, effectiveBlocked)
            }
        } catch (_: Exception) {}
    }

    /**
     * Clears DISALLOW_SAFE_BOOT user restriction when deactivating Device Owner.
     */
    fun clearDisallowSafeBoot(context: Context) {
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
            val admin = getAdminComponent(context)
            try {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            } catch (_: Exception) {}
            val scheduledPowerPackages = listOf(
                "com.mediatek.schpwronoff",
                "com.coloros.oppopowermanager",
                "com.vivo.scheduledpower"
            )
            for (p in scheduledPowerPackages) {
                try {
                    dpm.setApplicationHidden(admin, p, false)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    /**
     * Deactivates Device Owner: clears DISALLOW_SAFE_BOOT, removes restrictions,
     * and calls dpm.clearDeviceOwnerApp.
     */
    fun removeDeviceOwner(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: throw IllegalStateException("DevicePolicyManager service is unavailable.")
        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            throw IllegalStateException("App is not set as device owner.")
        }

        // 1. Clear DISALLOW_SAFE_BOOT restriction
        clearDisallowSafeBoot(context)

        // 2. Clear any additional restrictions and uninstall block
        try {
            val admin = getAdminComponent(context)
            try {
                dpm.setUninstallBlocked(admin, context.packageName, false)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            } catch (_: Exception) {}
        } catch (_: Exception) {}

        // 3. Clear device owner status in Android OS
        dpm.clearDeviceOwnerApp(context.packageName)
        return true
    }
}

open class BlockerDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        const val NOTIFICATION_ID_ADMIN_ALERT = 1002
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        DeviceOwnerHelper.enforceDisallowSafeBoot(context)
        if (DeviceOwnerController.isDeviceOwner(context)) {
            TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(context)
            DeviceOwnerController.applyMaxLockdown(context)
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        BlockerStore.prefs(context).edit().putBoolean("admin_lost", false).apply()
        DeviceOwnerHelper.enforceDisallowSafeBoot(context)
        if (DeviceOwnerController.isDeviceOwner(context)) {
            TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(context)
            DeviceOwnerController.applyMaxLockdown(context)
        }
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        DeviceOwnerHelper.enforceDisallowSafeBoot(context)
        if (DeviceOwnerController.isDeviceOwner(context)) {
            TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(context)
            DeviceOwnerController.applyMaxLockdown(context)
        }
    }

    // Both Protection and the Uninstall & settings shield must be on for any kick/cancel action here —
    // this is what lets the app be uninstalled normally once the user has deliberately turned both off.
    private fun guardEngaged(context: Context): Boolean = DeviceOwnerHelper.guardEngaged(context)

    // Shown in the system's deactivation confirmation dialog. Android does not allow vetoing here.
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val snap = com.blocker.engine.tamper.AccessibilityPauseState.load(context)
        if (snap.isGuardRequired()) {
            com.blocker.engine.tamper.AccessibilityPauseGuardService.start(context, forceLockdownNow = true)
            val home = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            runCatching { context.startActivity(home) }
            return "Blocker Uninstall Protection is locked. Re-enable Accessibility first."
        }
        if (!guardEngaged(context) && !ProtectionStateCache.isProtectionActiveNow(context)) {
            return "Deactivate this device admin app?"
        }
        BlockerAccessibilityService.pendingAdminKick = true
        BlockerStore.prefs(context).edit()
            .putBoolean("admin_disable_requested", true)
            .putLong("admin_disable_requested_elapsed", android.os.SystemClock.elapsedRealtime())
            .apply()

        val outcome = AccessibilityPenaltyController.onAccessibilityTamperDetected(context)
        when (outcome) {
            is AccessibilityPenaltyController.PenaltyOutcome.INITIAL_LOCK_15M,
            is AccessibilityPenaltyController.PenaltyOutcome.WARNING_1_OF_3,
            is AccessibilityPenaltyController.PenaltyOutcome.WARNING_2_OF_3,
            is AccessibilityPenaltyController.PenaltyOutcome.WARNING_3_OF_3,
            is AccessibilityPenaltyController.PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H -> {
                BlockerStore.incr(context, "tamper")
                AccessibilityPenaltyController.savePendingPostUnlockBanner(context, outcome)
            }
            else -> Unit
        }

        // Immediate protective exit via AccessibilityService (never raw CATEGORY_HOME intents) + panic lock
        BlockerAccessibilityService.instance?.let { service ->
            runCatching {
                AccessibilityKickCurtain.showAndAutoDismiss(
                    service = service,
                    durationMs = TamperKickDispatcher.SETTINGS_LOCK_CURTAIN_DURATION_MS,
                    message = "Device Admin Locked"
                )
            }
            runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
            if (Build.VERSION.SDK_INT >= 31) {
                runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
            }
            runCatching { TamperShieldManager.showInstantShield(service, 700L) }
            runCatching { OverlayHudManager.show(service, "Device admin deactivation is locked while Protection is active") }
        }
        runCatching { BlockerAccessibilityService.instance?.kickToHomeAndCancel() }
        if (!StandardModePanicLock.triggerIfAllowed(context)) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = ComponentName(context, BlockerDeviceAdminReceiver::class.java)
            if (dpm?.isAdminActive(admin) == true) {
                runCatching { dpm.lockNow() }
            }
        }

        return "Blocker protection is locked. Deactivating admin triggers Settings lockout and requires the delay timer."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        val p = BlockerStore.prefs(context)
        p.edit().putBoolean("admin_lost", true).apply()
        if (!guardEngaged(context)) return   // let the OS's own uninstall flow continue unimpeded
        // Kick to home immediately BEFORE protective touch-blocking shield
        BlockerAccessibilityService.instance?.let { service ->
            runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
            if (Build.VERSION.SDK_INT >= 31) {
                runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
            }
            runCatching { TamperShieldManager.showInstantShield(service, 700L) }
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { context.startActivity(homeIntent) }
        runCatching { BlockerAccessibilityService.instance?.kickToHomeAndCancel() }
        // Signal the accessibility service to watch for any follow-up installer dialogs
        BlockerAccessibilityService.pendingAdminKick = true
        p.edit()
            .putBoolean("admin_disable_requested", true)
            .putLong("admin_disable_requested_elapsed", android.os.SystemClock.elapsedRealtime())
            .apply()
        BlockerStore.incr(context, "tamper")

        // Immediately prompt to re-enable Device Admin
        runCatching {
            val addAdminIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(
                    DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                    ComponentName(context, BlockerDeviceAdminReceiver::class.java)
                )
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Blocker protection is locked. Device Admin must remain enabled."
                )
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(addAdminIntent)
        }

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel("blocker_alerts", "Protection alerts", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val n = NotificationCompat.Builder(context, "blocker_alerts")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("Blocker protection weakened")
                .setContentText("Device admin was deactivated. Re-enable it in Blocker.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            // Fix Finding 4.1: Use unique ID 1002 to avoid collision with foreground service ID 1001
            nm.notify(NOTIFICATION_ID_ADMIN_ALERT, n)
        }
    }
}

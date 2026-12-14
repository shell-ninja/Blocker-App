package com.blocker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat

/**
 * BroadcastReceiver to prime Blocker's background protection immediately upon
 * device boot or package update without requiring the user to open the app.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        const val NOTIFICATION_ID_A11Y_RESTORE = 1003
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_USER_PRESENT
        ) {
            OemPackageResolver.init(context)
            MonotonicClockGuard.onBootCompleted(context)
            AccessibilityPenaltyController.reconcile(context)
            TamperGuardPolicy.scheduleAdbRelockAlarmIfNeeded(context)
            ProtectionWatchdogWorker.schedule(context)
            val pauseSnap = com.blocker.engine.tamper.AccessibilityPauseState.load(context)
            if (pauseSnap.isGuardRequired()) {
                com.blocker.engine.tamper.AccessibilityPauseGuardService.start(context)
            }
            BlockerForegroundService.start(context)
            DeviceOwnerHelper.enforceDisallowSafeBoot(context)
            DeviceOwnerController.applyMaxLockdown(context)
            DebuggingEnforcementController.enforceDebuggingShutdown(context, forceAutoDisableRetry = false)
            AccessibilityAutoRestoreWatchdog.checkAndHeal(context)
        }
    }
}

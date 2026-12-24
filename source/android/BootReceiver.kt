package com.blocker

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Direct-Boot-aware BroadcastReceiver to prime Blocker's background protection
 * cleanly across LOCKED_BOOT_COMPLETED, BOOT_COMPLETED, and USER_UNLOCKED without
 * touching credential-encrypted storage before unlock or triggering FGS restrictions.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        const val NOTIFICATION_ID_A11Y_RESTORE = 1003
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_USER_PRESENT
        ) {
            val bootState = DirectBootState.load(context)
            // Never read credential-encrypted storage (BlockerStore/Room/default prefs) while locked
            if (!DirectBootState.isUserUnlocked(context)) {
                return
            }

            val pending = goAsync()
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    OemPackageResolver.init(appCtx)
                    MonotonicClockGuard.onBootCompleted(appCtx)
                    AccessibilityPenaltyController.reconcile(appCtx)
                    TamperGuardPolicy.scheduleAdbRelockAlarmIfNeeded(appCtx)
                    ProtectionWatchdogWorker.schedule(appCtx)
                    com.blocker.data.EncryptedBlocklistLoader.initAsync(appCtx)
                    com.blocker.data.AdultAppBlockEngine.initAsync(appCtx)
                    DirectBootState.syncFromCredentialProtected(appCtx)

                    val pauseSnap = com.blocker.engine.tamper.AccessibilityPauseState.load(appCtx)
                    if (pauseSnap.isGuardRequired()) {
                        try {
                            com.blocker.engine.tamper.AccessibilityPauseGuardService.start(appCtx)
                        } catch (t: Throwable) {
                            if (Build.VERSION.SDK_INT >= 31 && t is ForegroundServiceStartNotAllowedException) {
                                // Safe fallback when background FGS start is restricted by OS
                            }
                        }
                    }

                    if (bootState.protectionEnabled || BlockerStore.active(appCtx) || BlockerStore.focusActive(appCtx)) {
                        try {
                            BlockerForegroundService.start(appCtx)
                        } catch (t: Throwable) {
                            if (Build.VERSION.SDK_INT >= 31 && t is ForegroundServiceStartNotAllowedException) {
                                // Safe fallback: Direct-Boot-aware AccessibilityService acts as primary guard
                            }
                        }
                    }

                    DeviceOwnerHelper.enforceDisallowSafeBoot(appCtx)
                    DeviceOwnerController.applyMaxLockdown(appCtx)
                    DebuggingEnforcementController.enforceDebuggingShutdown(appCtx, forceAutoDisableRetry = false)
                    AccessibilityAutoRestoreWatchdog.checkAndHeal(appCtx)
                } finally {
                    runCatching { pending.finish() }
                }
            }
        }
    }
}

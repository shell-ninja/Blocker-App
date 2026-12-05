package com.blocker

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings

enum class StandardEnforcementAction {
    NONE,
    AUTO_DISABLE_ACCESSIBILITY,
    SHOW_ENFORCEMENT_GATE,
    ALLOW_DEV_OPTIONS_FOR_MANUAL_SHUTOFF,
    CLEAR_GATE_AND_LOCK_DEV_OPTIONS
}

/**
 * Unified 3-tier debugging shutdown & enforcement controller invoked whenever:
 * - A temporary debugging unlock timer expires (AlarmManager / Watchdog / Accessibility / Boot),
 * - The user taps "Lock Debugging Now",
 * - Protection Mode is first activated (`isProtectionActive` -> true), or
 * - Device Owner is newly provisioned.
 */
object DebuggingEnforcementController {

    private const val PREF_ENFORCEMENT_GATE_PENDING = "dbg_enforcement_gate_pending"

    @Volatile
    var isDeveloperOptionsAllowedForShutoff: Boolean = false
        private set

    fun isUsbDebuggingOn(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 }
            .getOrDefault(false)

    fun isWirelessDebuggingOn(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }
            .getOrDefault(false)

    fun isAnyDebuggingOn(context: Context): Boolean =
        isUsbDebuggingOn(context) || isWirelessDebuggingOn(context)

    fun isEnforcementGatePending(context: Context): Boolean =
        runCatching {
            TamperGuardPolicy.isDebuggingLockActive(context) && isAnyDebuggingOn(context) &&
                context.applicationContext.getSharedPreferences("blocker_adb_setup", Context.MODE_PRIVATE)
                    .getBoolean(PREF_ENFORCEMENT_GATE_PENDING, false)
        }.getOrDefault(false)

    private fun setEnforcementGatePending(context: Context, pending: Boolean) {
        runCatching {
            context.applicationContext.getSharedPreferences("blocker_adb_setup", Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_ENFORCEMENT_GATE_PENDING, pending)
                .apply()
        }
    }

    /**
     * Pure testable decision function for Tier 3 Standard Mode fallback.
     */
    fun evaluateStandardModeEnforcement(
        isDebugBuild: Boolean,
        isDebuggingLockActive: Boolean,
        isAnyDebuggingOn: Boolean,
        isScreenInteractive: Boolean,
        hasAccessibilityService: Boolean,
        autoDisableTimedOutOrFailed: Boolean,
        isManualDevOptionsAllowed: Boolean
    ): StandardEnforcementAction {
        if (isDebugBuild) return StandardEnforcementAction.NONE
        if (!isDebuggingLockActive || !isAnyDebuggingOn) {
            return StandardEnforcementAction.CLEAR_GATE_AND_LOCK_DEV_OPTIONS
        }
        if (isManualDevOptionsAllowed) {
            return StandardEnforcementAction.ALLOW_DEV_OPTIONS_FOR_MANUAL_SHUTOFF
        }
        if (isScreenInteractive && hasAccessibilityService && !autoDisableTimedOutOrFailed) {
            return StandardEnforcementAction.AUTO_DISABLE_ACCESSIBILITY
        }
        return StandardEnforcementAction.SHOW_ENFORCEMENT_GATE
    }

    fun shouldTemporarilyAllowDeveloperOptionsForShutoff(context: Context): Boolean {
        if (BuildConfig.DEBUG) return false
        if (!isDeveloperOptionsAllowedForShutoff) return false
        if (!TamperGuardPolicy.isDebuggingLockActive(context) || !isAnyDebuggingOn(context)) {
            isDeveloperOptionsAllowedForShutoff = false
            return false
        }
        return true
    }

    fun enforceOnProtectionActivated(context: Context) {
        enforceDebuggingShutdown(context, forceAutoDisableRetry = true)
    }

    fun enforceOnDeviceOwnerProvisioned(context: Context) {
        enforceDebuggingShutdown(context, forceAutoDisableRetry = false)
    }

    fun enforceOnTimerExpiryOrLock(context: Context) {
        isDeveloperOptionsAllowedForShutoff = false
        enforceDebuggingShutdown(context, forceAutoDisableRetry = true)
    }

    /**
     * Runs the 3-tier debugging shutdown pipeline:
     * Tier 1: Device Owner (`DISALLOW_DEBUGGING_FEATURES` + global settings + unknown sources lock)
     * Tier 2: `WRITE_SECURE_SETTINGS` direct write (`ADB_ENABLED = 0`, `adb_wifi_enabled = 0`)
     * Tier 3: Standard Mode fallback (10s Accessibility auto-toggle OR unbypassable "Debugging Is Still Active" gate)
     */
    fun enforceDebuggingShutdown(
        context: Context,
        forceAutoDisableRetry: Boolean = false
    ) {
        val appCtx = context.applicationContext
        if (BuildConfig.DEBUG) return

        if (!TamperGuardPolicy.isDebuggingLockActive(appCtx)) {
            clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = false)
            return
        }

        // Tier 1: Device Owner OS-level shutdown (silent, instant, guaranteed)
        if (DeviceOwnerController.isDeviceOwner(appCtx)) {
            DeviceOwnerController.enforceDebuggingAndSideloadLockdownNow(appCtx)
            if (!isAnyDebuggingOn(appCtx)) {
                clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = false)
                return
            }
        }

        // Tier 2: Direct WRITE_SECURE_SETTINGS shutdown when granted in Standard Mode
        if (!DeviceOwnerController.isDeviceOwner(appCtx) && TamperGuardPolicy.hasWriteSecureSettings(appCtx)) {
            TamperGuardPolicy.enforceAdbOffViaSecureSettings(appCtx, forceWrite = true)
            if (!isAnyDebuggingOn(appCtx)) {
                clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = false)
                return
            }
        }

        // Verify live OS flags before touching fallback UI
        if (!isAnyDebuggingOn(appCtx)) {
            clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = false)
            return
        }

        // Tier 3: Standard Mode Fallback
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        val svc = BlockerAccessibilityService.instance

        val action = evaluateStandardModeEnforcement(
            isDebugBuild = BuildConfig.DEBUG,
            isDebuggingLockActive = true,
            isAnyDebuggingOn = true,
            isScreenInteractive = isInteractive,
            hasAccessibilityService = svc != null,
            autoDisableTimedOutOrFailed = false,
            isManualDevOptionsAllowed = isDeveloperOptionsAllowedForShutoff
        )

        when (action) {
            StandardEnforcementAction.AUTO_DISABLE_ACCESSIBILITY -> {
                if (svc != null && !svc.isProtectedSelfTamperContextNow()) {
                    setEnforcementGatePending(appCtx, true)
                    TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
                    BlockerAccessibilityService.startAutoDisableAdbFlow(
                        context = appCtx,
                        forceImmediate = forceAutoDisableRetry
                    )
                } else {
                    showUnbypassableEnforcementGate(appCtx)
                }
            }
            StandardEnforcementAction.SHOW_ENFORCEMENT_GATE -> {
                showUnbypassableEnforcementGate(appCtx)
            }
            StandardEnforcementAction.ALLOW_DEV_OPTIONS_FOR_MANUAL_SHUTOFF -> {
                setEnforcementGatePending(appCtx, true)
                TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
            }
            else -> Unit
        }
    }

    /**
     * Step B fallback triggered when Accessibility auto-toggle times out (10s) or fails to turn off debugging.
     */
    fun showUnbypassableEnforcementGate(context: Context) {
        val appCtx = context.applicationContext
        if (BuildConfig.DEBUG) return
        if (!TamperGuardPolicy.isDebuggingLockActive(appCtx) || !isAnyDebuggingOn(appCtx)) {
            clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = true)
            return
        }
        isDeveloperOptionsAllowedForShutoff = false
        setEnforcementGatePending(appCtx, true)
        TamperCurtainOverlay.showAdbLockdownShield(appCtx) {
            enterManualDeveloperOptionsShutoff(appCtx)
        }
    }

    /**
     * Triggered by "Open Developer Options" inside the non-dismissible gate.
     * Temporarily allows ONLY Developer Options while `isAnyDebuggingOn(context) == true`.
     */
    fun enterManualDeveloperOptionsShutoff(context: Context) {
        val appCtx = context.applicationContext
        if (BuildConfig.DEBUG) return
        if (!isAnyDebuggingOn(appCtx) || !TamperGuardPolicy.isDebuggingLockActive(appCtx)) {
            clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = true)
            return
        }
        isDeveloperOptionsAllowedForShutoff = true
        setEnforcementGatePending(appCtx, true)
        TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            appCtx.startActivity(intent)
        }
    }

    /**
     * Called immediately on ContentObserver `adb_enabled` / `adb_wifi_enabled` change and foreground checks.
     */
    fun onDebuggingFlagObservedChanged(context: Context) {
        val appCtx = context.applicationContext
        if (!isAnyDebuggingOn(appCtx)) {
            clearGateAndLockDeveloperOptions(appCtx, kickHomeIfInDevOptions = true)
        }
    }

    fun clearGateAndLockDeveloperOptions(context: Context, kickHomeIfInDevOptions: Boolean) {
        val appCtx = context.applicationContext
        val wasAllowed = isDeveloperOptionsAllowedForShutoff || isEnforcementGatePending(appCtx)
        isDeveloperOptionsAllowedForShutoff = false
        setEnforcementGatePending(appCtx, false)
        TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
        BlockerAccessibilityService.stopAutoDisableAdbFlow()
        if (kickHomeIfInDevOptions && wasAllowed && !BuildConfig.DEBUG && TamperGuardPolicy.isDebuggingLockActive(appCtx)) {
            BlockerAccessibilityService.instance?.reLockDeveloperOptionsAfterShutoff()
        }
    }
}

package com.blocker

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Layer 2 OS-level ContentObserver monitoring USB Debugging, Wireless Debugging,
 * Auto-Time, and Auto-Timezone settings even when changed via Quick Settings tiles
 * or outside Settings UI.
 */
class SystemSettingsTamperObserver(
    private val appContext: Context,
    handler: Handler = Handler(Looper.getMainLooper())
) : ContentObserver(handler) {

    companion object {
        fun isUsbDebuggingOn(context: Context): Boolean =
            DebuggingEnforcementController.isUsbDebuggingOn(context)

        fun isWirelessDebuggingOn(context: Context): Boolean =
            DebuggingEnforcementController.isWirelessDebuggingOn(context)
    }

    private var registered = false

    fun register() {
        if (registered) return
        val cr = appContext.contentResolver
        runCatching {
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, this)
            cr.registerContentObserver(Settings.Global.getUriFor("adb_wifi_enabled"), false, this)
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.AUTO_TIME), false, this)
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.AUTO_TIME_ZONE), false, this)
            registered = true
        }
    }

    fun unregister() {
        if (!registered) return
        runCatching { appContext.contentResolver.unregisterContentObserver(this) }
        registered = false
        TamperCurtainOverlay.dismissAdbLockdownShield(appContext)
    }

    override fun onChange(selfChange: Boolean) {
        onChange(selfChange, null)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        val uriStr = uri?.toString().orEmpty()
        if (uriStr.contains(Settings.Global.AUTO_TIME) || uriStr.contains(Settings.Global.AUTO_TIME_ZONE)) {
            MonotonicClockGuard.onSystemTimeOrAutoTimeChanged(appContext)
        }
        val isAdbUri = uriStr.isEmpty() ||
            uriStr.contains(Settings.Global.ADB_ENABLED) ||
            uriStr.contains("adb_wifi_enabled")
        evaluateNow(fromStartupOrUnlock = false, fromObserverChange = isAdbUri)
    }

    fun evaluateNow(fromStartupOrUnlock: Boolean = false, fromObserverChange: Boolean = false) {
        if (!TamperGuardPolicy.isDebuggingLockActive(appContext)) {
            DebuggingEnforcementController.clearGateAndLockDeveloperOptions(appContext, kickHomeIfInDevOptions = false)
            return
        }

        if (!DebuggingEnforcementController.isAnyDebuggingOn(appContext)) {
            DebuggingEnforcementController.onDebuggingFlagObservedChanged(appContext)
            BlockerAccessibilityService.instance?.onDebuggingDisabledObserved()
            return
        }

        if (fromObserverChange && !fromStartupOrUnlock) {
            BlockerStore.incr(appContext, "tamper")
        }
        DebuggingEnforcementController.enforceDebuggingShutdown(
            context = appContext,
            forceAutoDisableRetry = fromObserverChange || fromStartupOrUnlock
        )
    }
}

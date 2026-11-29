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
            runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 }
                .getOrDefault(false)

        fun isWirelessDebuggingOn(context: Context): Boolean =
            runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }
                .getOrDefault(false)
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
        if (!TamperGuardPolicy.isDebuggingOrTimeLockActive(appContext)) {
            TamperCurtainOverlay.dismissAdbLockdownShield(appContext)
            BlockerAccessibilityService.stopAutoDisableAdbFlow()
            return
        }

        val usbDebugOn = isUsbDebuggingOn(appContext)
        val wifiDebugOn = isWirelessDebuggingOn(appContext)

        if (!usbDebugOn && !wifiDebugOn) {
            TamperCurtainOverlay.dismissAdbLockdownShield(appContext)
            BlockerAccessibilityService.instance?.onDebuggingDisabledObserved()
            return
        }

        // Tier 1: Instant silent disable via WRITE_SECURE_SETTINGS if granted
        if (TamperGuardPolicy.hasWriteSecureSettings(appContext)) {
            TamperGuardPolicy.enforceAdbOffViaSecureSettings(appContext, forceWrite = true)
            if (!isUsbDebuggingOn(appContext) && !isWirelessDebuggingOn(appContext)) {
                TamperCurtainOverlay.dismissAdbLockdownShield(appContext)
                if (!fromStartupOrUnlock && fromObserverChange) {
                    BlockerStore.incr(appContext, "tamper")
                    BlockerAccessibilityService.instance?.onSecureSettingsAdbBlocked()
                }
                return
            }
        }

        // Tier 2: Automatic Accessibility switch-off for standard phones without WRITE_SECURE_SETTINGS.
        // STRICT ISOLATION: Never interrupt or hijack an active Uninstall / App Info / Device Admin /
        // Accessibility Details tamper guard.
        TamperCurtainOverlay.dismissAdbLockdownShield(appContext)
        val svc = BlockerAccessibilityService.instance
        if (svc != null) {
            if (svc.isProtectedSelfTamperContextNow()) {
                return
            }
            if (fromObserverChange && !fromStartupOrUnlock) {
                BlockerStore.incr(appContext, "tamper")
            }
            BlockerAccessibilityService.startAutoDisableAdbFlow(
                context = appContext,
                forceImmediate = fromObserverChange || fromStartupOrUnlock
            )
            return
        }

        TamperCurtainOverlay.showAdbLockdownShield(appContext) {
            BlockerAccessibilityService.startAutoDisableAdbFlow(appContext, forceImmediate = true)
        }
    }
}

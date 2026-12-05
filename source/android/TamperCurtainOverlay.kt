package com.blocker

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared activation, package, className, and WRITE_SECURE_SETTINGS policy for
 * zero-race anti-tamper protection (Developer Options, ADB/Wireless Debugging, Date & Time).
 */
object TamperGuardPolicy {

    const val ADB_SETUP_TIMER_ID = "adb_setup_window_15m"
    const val ADB_PRE_DO_DURATION_MS = DebuggingUnlockGate.SETUP_DURATION_5M_MS
    const val ADB_SETUP_DURATION_MS = DebuggingUnlockGate.CHALLENGE_DURATION_15M_MS
    private const val PREF_ADB_SETUP_ANCHOR = "adb_setup_window_anchor_ms"
    private const val PREF_ADB_SETUP_MODE = "adb_setup_window_mode"
    private const val ADB_RELOCK_ALARM_REQUEST_CODE = 9415

    private fun adbPrefs(context: Context) =
        context.applicationContext.getSharedPreferences("blocker_adb_setup_window", Context.MODE_PRIVATE)

    @Volatile
    var lastTamperHomeKickElapsedMs: Long = 0L

    private fun hasProtectionOrSessionLock(context: Context): Boolean {
        if (BuildConfig.DEBUG) return false
        if (ProtectionStateCache.isProtectionActiveNow(context)) return true
        if (BlockerStore.focusActive(context)) return true
        if (BlockerStore.studyActive(context)) return true
        if (BlockerStore.anyPrayerActiveNow(context)) return true
        if (hasActiveUnlockTimer(context)) return true
        return false
    }

    private fun getStoredModeInternal(context: Context): DebuggingUnlockMode {
        val appCtx = context.applicationContext
        val raw = adbPrefs(appCtx).getString(PREF_ADB_SETUP_MODE, null)
        val parsed = DebuggingUnlockGate.parseMode(raw)
        if (parsed != DebuggingUnlockMode.NONE) return parsed
        val anchor = adbPrefs(appCtx).getLong(PREF_ADB_SETUP_ANCHOR, 0L)
        return if (anchor > 0L) {
            // Backwards-compatible inference if an active timer predated explicit mode persistence
            if (DeviceOwnerController.isDeviceOwner(appCtx)) DebuggingUnlockMode.DO_CHALLENGE_15M
            else DebuggingUnlockMode.PRE_DO_SETUP_5M
        } else {
            DebuggingUnlockMode.NONE
        }
    }

    /**
     * Immediately clears any active 5-minute pre-Device-Owner setup window state without re-entering
     * DeviceOwnerController.applyMaxLockdown. Returns true if a pre-DO setup window was terminated.
     */
    fun closePreDoSetupWindowStateOnly(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (!DeviceOwnerController.isDeviceOwner(appCtx)) return false
        if (getStoredModeInternal(appCtx) != DebuggingUnlockMode.PRE_DO_SETUP_5M) return false
        cancelAdbRelockAlarm(appCtx)
        MonotonicClockGuard.cancelTimer(appCtx, ADB_SETUP_TIMER_ID)
        adbPrefs(appCtx).edit()
            .putLong(PREF_ADB_SETUP_ANCHOR, 0L)
            .putString(PREF_ADB_SETUP_MODE, DebuggingUnlockMode.NONE.name)
            .commit()
        ProtectionStateCache.setAdbSetupDeadline(appCtx, 0L, DebuggingUnlockMode.NONE)
        return true
    }

    /**
     * Detects transition to Device Owner while a 5-min pre-DO setup window was active,
     * immediately closes that setup window, and re-applies DISALLOW_DEBUGGING_FEATURES.
     */
    fun enforceDeviceOwnerTransitionLockdown(context: Context): Boolean {
        val appCtx = context.applicationContext
        val closed = closePreDoSetupWindowStateOnly(appCtx)
        if (closed) {
            DeviceOwnerController.setDebuggingAllowedTemporarily(appCtx, allowed = false)
            DeviceOwnerController.applyMaxLockdown(appCtx)
            BlockerAccessibilityService.instance?.reEvaluateDebuggingLockdown()
        }
        return closed
    }

    /**
     * Starts a direct 5-minute monotonic debugging window before Device Owner is enabled
     * (no typing challenge). Automatically closes if Device Owner is active.
     */
    fun startPreDeviceOwnerSetupWindow(context: Context): Long {
        val appCtx = context.applicationContext
        if (DeviceOwnerController.isDeviceOwner(appCtx)) {
            enforceDeviceOwnerTransitionLockdown(appCtx)
            return 0L
        }
        val projectedWallMs = MonotonicClockGuard.startTimer(appCtx, ADB_SETUP_TIMER_ID, ADB_PRE_DO_DURATION_MS)
        val anchorMs = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        adbPrefs(appCtx).edit()
            .putLong(PREF_ADB_SETUP_ANCHOR, anchorMs)
            .putString(PREF_ADB_SETUP_MODE, DebuggingUnlockMode.PRE_DO_SETUP_5M.name)
            .commit()
        ProtectionStateCache.setAdbSetupDeadline(appCtx, projectedWallMs, DebuggingUnlockMode.PRE_DO_SETUP_5M)
        TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
        BlockerAccessibilityService.stopAutoDisableAdbFlow()
        scheduleAdbRelockAlarmIfNeeded(appCtx, ADB_PRE_DO_DURATION_MS)
        return projectedWallMs
    }

    /**
     * Starts the 15-minute monotonic debugging unlock window after passing the typing challenge
     * while Device Owner is active.
     */
    fun startDeviceOwnerUnlockWindow(context: Context): Long {
        val appCtx = context.applicationContext
        val projectedWallMs = MonotonicClockGuard.startTimer(appCtx, ADB_SETUP_TIMER_ID, ADB_SETUP_DURATION_MS)
        val anchorMs = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        adbPrefs(appCtx).edit()
            .putLong(PREF_ADB_SETUP_ANCHOR, anchorMs)
            .putString(PREF_ADB_SETUP_MODE, DebuggingUnlockMode.DO_CHALLENGE_15M.name)
            .commit()
        ProtectionStateCache.setAdbSetupDeadline(appCtx, projectedWallMs, DebuggingUnlockMode.DO_CHALLENGE_15M)
        DeviceOwnerController.setDebuggingAllowedTemporarily(appCtx, allowed = true)
        TamperCurtainOverlay.dismissAdbLockdownShield(appCtx)
        BlockerAccessibilityService.stopAutoDisableAdbFlow()
        scheduleAdbRelockAlarmIfNeeded(appCtx, ADB_SETUP_DURATION_MS)
        return projectedWallMs
    }

    fun startAdbSetupWindow(context: Context): Long {
        val appCtx = context.applicationContext
        return if (DeviceOwnerController.isDeviceOwner(appCtx)) {
            startDeviceOwnerUnlockWindow(appCtx)
        } else {
            startPreDeviceOwnerSetupWindow(appCtx)
        }
    }

    fun getAdbUnlockMode(context: Context): DebuggingUnlockMode {
        val rem = getAdbSetupRemainingMs(context)
        if (rem <= 0L) return DebuggingUnlockMode.NONE
        return getStoredModeInternal(context)
    }

    fun getAdbSetupRemainingMs(context: Context): Long {
        val appCtx = context.applicationContext
        val isOwner = DeviceOwnerController.isDeviceOwner(appCtx)
        val storedMode = getStoredModeInternal(appCtx)
        if (isOwner && storedMode == DebuggingUnlockMode.PRE_DO_SETUP_5M) {
            clearAdbSetupWindow(appCtx, reengage = true)
            return 0L
        }
        val anchor = adbPrefs(appCtx).getLong(PREF_ADB_SETUP_ANCHOR, 0L)
        val hasMonotonic = MonotonicClockGuard.hasExplicitPauseAnchor(appCtx, ADB_SETUP_TIMER_ID)
        if (anchor <= 0L || !hasMonotonic) {
            if (anchor > 0L || storedMode != DebuggingUnlockMode.NONE) {
                adbPrefs(appCtx).edit()
                    .putLong(PREF_ADB_SETUP_ANCHOR, 0L)
                    .putString(PREF_ADB_SETUP_MODE, DebuggingUnlockMode.NONE.name)
                    .apply()
            }
            return 0L
        }
        val remMs = MonotonicClockGuard.remainingPauseMs(appCtx, ADB_SETUP_TIMER_ID)
        if (!DebuggingUnlockGate.isWindowValidForDeviceOwnerState(isOwner, storedMode, remMs)) {
            clearAdbSetupWindow(appCtx, reengage = true)
            return 0L
        }
        return remMs
    }

    fun isAdbSetupWindowActive(context: Context): Boolean = getAdbSetupRemainingMs(context) > 0L

    fun scheduleAdbRelockAlarmIfNeeded(context: Context, knownRemainingMs: Long? = null) {
        val appCtx = context.applicationContext
        if (enforceDeviceOwnerTransitionLockdown(appCtx)) {
            return
        }
        val remMs = knownRemainingMs ?: run {
            val anchor = adbPrefs(appCtx).getLong(PREF_ADB_SETUP_ANCHOR, 0L)
            if (anchor > 0L && MonotonicClockGuard.hasExplicitPauseAnchor(appCtx, ADB_SETUP_TIMER_ID)) {
                MonotonicClockGuard.remainingPauseMs(appCtx, ADB_SETUP_TIMER_ID)
            } else 0L
        }
        if (remMs <= 0L) {
            clearAdbSetupWindow(appCtx, reengage = true)
            return
        }
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, AdbRelockReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            appCtx,
            ADB_RELOCK_ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerElapsed = SystemClock.elapsedRealtime() + remMs
        runCatching {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, pi)
            }
        }
    }

    private fun cancelAdbRelockAlarm(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, AdbRelockReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            appCtx,
            ADB_RELOCK_ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            runCatching { alarmManager.cancel(pi) }
            pi.cancel()
        }
    }

    fun clearAdbSetupWindow(context: Context, reengage: Boolean = true) {
        val appCtx = context.applicationContext
        cancelAdbRelockAlarm(appCtx)
        MonotonicClockGuard.cancelTimer(appCtx, ADB_SETUP_TIMER_ID)
        adbPrefs(appCtx).edit()
            .putLong(PREF_ADB_SETUP_ANCHOR, 0L)
            .putString(PREF_ADB_SETUP_MODE, DebuggingUnlockMode.NONE.name)
            .commit()
        ProtectionStateCache.setAdbSetupDeadline(appCtx, 0L, DebuggingUnlockMode.NONE)
        if (reengage && hasProtectionOrSessionLock(appCtx)) {
            DeviceOwnerController.setDebuggingAllowedTemporarily(appCtx, allowed = false)
            if (DeviceOwnerController.isDeviceOwner(appCtx)) {
                DeviceOwnerController.applyMaxLockdown(appCtx)
            } else if (hasWriteSecureSettings(appCtx)) {
                enforceAdbOffViaSecureSettings(appCtx, forceWrite = true)
            }
            BlockerAccessibilityService.instance?.reEvaluateDebuggingLockdown()
        }
    }

    /**
     * Date & Time anti-tamper lock — remains 100% active even during temporary ADB Setup Window.
     */
    fun isTimeLockActive(context: Context): Boolean = hasProtectionOrSessionLock(context)

    /**
     * USB/Wireless Debugging & Developer Options lock — bypassed ONLY during an active
     * 15-minute ADB Setup Window while !DeviceOwner.
     */
    fun isDebuggingLockActive(context: Context): Boolean {
        if (!hasProtectionOrSessionLock(context)) return false
        if (isAdbSetupWindowActive(context)) return false
        return true
    }

    /**
     * Active in release builds whenever Master Protection Mode, Focus/Study/Prayer session,
     * or any unlock countdown timer is active.
     */
    fun isDebuggingOrTimeLockActive(context: Context): Boolean = isTimeLockActive(context)

    private val STATIC_SETTINGS_PACKAGES = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.coloros.settings",
        "com.oplus.safecenter",
        "com.oplus.settings",
        "com.vivo.settings",
        "com.transsion.settings",
        "com.transsion.ossettingsext",
        "com.transsion.phonemaster",
        "com.transsion.phonemanager",
        "com.transsion.powercenter",
        "com.transsion.batterylab",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    private val DATE_TIME_CLASS_TOKENS = listOf(
        "DateTimeSettings",
        "DateAndTime",
        "ZonePicker",
        "TimeZoneSettings",
        "DatePickerDialog",
        "TimePickerDialog",
        "DualClockSettings"
    )

    private val DEV_DEBUG_CLASS_TOKENS = listOf(
        "DevelopmentSettings",
        "DeveloperOptions",
        "WirelessDebugging",
        "AdbDialog",
        "EnableAdb",
        "AdbWireless"
    )

    private val WIRELESS_DEBUGGING_CLASS_TOKENS = listOf(
        "WirelessDebugging",
        "AdbWireless"
    )

    fun hasActiveUnlockTimer(context: Context): Boolean {
        if (MonotonicClockGuard.hasAnyActiveUnlockCountdown(context)) return true
        val p = runCatching { BlockerStore.prefs(context) }.getOrNull() ?: return false
        for ((k, v) in p.all) {
            if (k.startsWith("pending_") && v is Number) {
                if (v.toLong() > 0L && BlockerStore.getTimerRemainingMs(context, k, v.toLong()) > 0L) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Legacy combined check kept synced cleanly via [isTimeLockActive] and [isDebuggingLockActive].
     */

    fun isSettingsPackage(pkg: String?, extraDiscovered: Set<String> = emptySet()): Boolean {
        if (pkg.isNullOrEmpty()) return false
        if (pkg in STATIC_SETTINGS_PACKAGES || pkg in extraDiscovered) return true
        val lower = pkg.lowercase()
        return lower.contains("settings") ||
            lower.contains("securitycenter") ||
            lower.contains("safecenter") ||
            lower.contains("phonemaster") ||
            lower.contains("phonemanager") ||
            lower.contains("ossettingsext") ||
            lower.contains("scorpio") ||
            lower.contains("securitycom")
    }

    fun isDateTimeClassName(cls: String?): Boolean {
        if (cls.isNullOrBlank()) return false
        return DATE_TIME_CLASS_TOKENS.any { cls.contains(it, ignoreCase = true) }
    }

    fun isDevOrDebuggingClassName(cls: String?): Boolean {
        if (cls.isNullOrBlank()) return false
        return DEV_DEBUG_CLASS_TOKENS.any { cls.contains(it, ignoreCase = true) }
    }

    fun isWirelessDebuggingClassName(cls: String?): Boolean {
        if (cls.isNullOrBlank()) return false
        return WIRELESS_DEBUGGING_CLASS_TOKENS.any { cls.contains(it, ignoreCase = true) }
    }

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * Writes 0 to Settings.Global.ADB_ENABLED and "adb_wifi_enabled" when WRITE_SECURE_SETTINGS
     * is granted. Returns true if either setting was previously enabled (1).
     */
    fun enforceAdbOffViaSecureSettings(context: Context, forceWrite: Boolean = true): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        val cr = context.contentResolver
        val usbWasOn = runCatching { Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) != 0 }.getOrDefault(false)
        val wifiWasOn = runCatching { Settings.Global.getInt(cr, "adb_wifi_enabled", 0) != 0 }.getOrDefault(false)
        if (forceWrite || usbWasOn) {
            runCatching { Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0) }
        }
        if (forceWrite || wifiWasOn) {
            runCatching { Settings.Global.putInt(cr, "adb_wifi_enabled", 0) }
        }
        return usbWasOn || wifiWasOn
    }

    fun isUsbDebuggingOn(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 }
            .getOrDefault(false)

    fun isWirelessDebuggingOn(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }
            .getOrDefault(false)
}

/**
 * Zero-freeze, strict main-thread, single-instance tamper curtain & Layer 2 debugging lockdown manager.
 */
object TamperCurtainOverlay {
    private const val AUTO_DISMISS_MS = 850L
    private const val RETRIGGER_COOLDOWN_MS = 1_500L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val gateLock = Any()

    // Track EVERY attached view on the main thread so an orphaned view is impossible
    private val attachedViews = mutableListOf<View>()
    private val attachedLockdownViews = mutableListOf<View>()
    private var dismissRunnable: Runnable? = null

    @Volatile
    private var isShowing: Boolean = false

    @Volatile
    private var lastShownElapsedMs: Long = 0L

    @Volatile
    private var isLockdownShowing: Boolean = false

    fun isCurrentlyShowing(): Boolean = isShowing

    fun isAdbLockdownShowing(): Boolean = isLockdownShowing

    fun showBriefly(
        context: Context,
        title: String,
        message: String,
        onGoHome: (() -> Unit)? = null
    ) {
        synchronized(gateLock) {
            val now = SystemClock.elapsedRealtime()
            // CRITICAL: NEVER stack a second overlay and NEVER reset/postpone an active dismiss timer!
            if (isShowing || (now - lastShownElapsedMs) < RETRIGGER_COOLDOWN_MS) {
                return
            }
            lastShownElapsedMs = now
            isShowing = true
        }

        val appCtx = context.applicationContext
        mainHandler.post {
            if (!Settings.canDrawOverlays(appCtx)) {
                synchronized(gateLock) { isShowing = false }
                return@post
            }

            // Clean up any leftover views defensively before adding
            removeAllViewsInternal(appCtx, keepShowingFlag = true)

            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val overlayView = buildCurtainView(appCtx, title, message, onGoHome)

            // CRITICAL: Include FLAG_NOT_FOCUSABLE so the overlay NEVER steals rootInActiveWindow
            // focus from AccessibilityService or blocks system Home/Nav gestures, while OMITTING
            // FLAG_NOT_TOUCHABLE so it still absorbs 100% of fast taps on Settings underneath!
            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                dimAmount = 0.22f
                OverlayBackdropBlur.applyCrossWindowBlur(appCtx, this, 56)
            }

            val added = runCatching {
                wm.addView(overlayView, params)
                attachedViews.add(overlayView)
                true
            }.getOrDefault(false)

            if (!added) {
                synchronized(gateLock) { isShowing = false }
                return@post
            }

            // Guaranteed hard auto-dismiss after 900ms (never cancelled or extended by re-triggers)
            val runnable = Runnable {
                removeAllViewsInternal(appCtx, keepShowingFlag = false)
            }
            dismissRunnable = runnable
            mainHandler.postDelayed(runnable, AUTO_DISMISS_MS)
        }
    }

    fun dismissImmediately(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            removeAllViewsInternal(appCtx, keepShowingFlag = false)
        }
    }

    /**
     * Layer 2 persistent Debugging Lockdown Shield (strictly shown ONLY when
     * ADB_ENABLED == 1 or adb_wifi_enabled == 1 and WRITE_SECURE_SETTINGS is not granted).
     */
    fun showAdbLockdownShield(
        context: Context,
        onDisableClick: () -> Unit
    ) {
        val appCtx = context.applicationContext
        val cr = appCtx.contentResolver
        val usbOn = runCatching { Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false)
        val wifiOn = runCatching { Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)
        if (!usbOn && !wifiOn) {
            dismissAdbLockdownShield(appCtx)
            return
        }

        mainHandler.post {
            if (isLockdownShowing && attachedLockdownViews.isNotEmpty()) {
                return@post
            }
            if (!Settings.canDrawOverlays(appCtx)) {
                isLockdownShowing = false
                return@post
            }
            removeAllLockdownViewsInternal(appCtx)

            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val lockdownView = buildLockdownView(appCtx, onDisableClick)

            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                dimAmount = 0.22f
                OverlayBackdropBlur.applyCrossWindowBlur(appCtx, this, 56)
            }

            val added = runCatching {
                wm.addView(lockdownView, params)
                attachedLockdownViews.add(lockdownView)
                true
            }.getOrDefault(false)

            isLockdownShowing = added
        }
    }

    fun dismissAdbLockdownShield(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            removeAllLockdownViewsInternal(appCtx)
        }
    }

    fun cleanup(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            removeAllViewsInternal(appCtx, keepShowingFlag = false)
            removeAllLockdownViewsInternal(appCtx)
        }
    }

    private fun removeAllViewsInternal(context: Context, keepShowingFlag: Boolean = false) {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val snapshot = attachedViews.toList()
        attachedViews.clear()
        for (v in snapshot) {
            runCatching { wm.removeViewImmediate(v) }
                .onFailure { runCatching { wm.removeView(v) } }
        }
        if (!keepShowingFlag) {
            synchronized(gateLock) { isShowing = false }
        }
    }

    private fun removeAllLockdownViewsInternal(context: Context) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val snapshot = attachedLockdownViews.toList()
        attachedLockdownViews.clear()
        for (v in snapshot) {
            runCatching { wm.removeViewImmediate(v) }
                .onFailure { runCatching { wm.removeView(v) } }
        }
        isLockdownShowing = false
    }

    private fun buildCurtainView(
        context: Context,
        title: String,
        message: String,
        onGoHome: (() -> Unit)?
    ): View {
        val dp = { v: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics
            ).toInt()
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0x78070312 else 0xB8070312.toInt())
            setPadding(dp(24), dp(32), dp(24), dp(32))
            isClickable = true
            // CRITICAL: Hide entire overlay from AccessibilityService so it can NEVER scan its own text!
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(24), dp(22), dp(22))
            background = OverlayBackdropBlur.createRoyalPurpleGlassDrawable(
                cornerRadiusPx = dp(24).toFloat(),
                strokeWidthPx = context.resources.displayMetrics.density * 1.0f,
                hasBlurredBackdrop = OverlayBackdropBlur.isCrossWindowBlurSupported(context),
                isWarningAccent = false
            )
        }

        val titleView = TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#F8F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val messageView = TextView(context).apply {
            text = message
            setTextColor(Color.parseColor("#E7DEFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0x66090417)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0x2EB89BFF)
            }
        }

        // Fail-safe manual dismiss button so the user can NEVER be trapped even in edge cases
        val dismissBtn = TextView(context).apply {
            text = "Dismiss"
            setTextColor(Color.parseColor("#F8F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            isClickable = true
            setPadding(dp(20), dp(11), dp(20), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#5B32C7"), Color.parseColor("#43209E"))
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0x3DB89BFF)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                removeAllViewsInternal(context, keepShowingFlag = false)
                onGoHome?.invoke() ?: run {
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { context.startActivity(home) }
                }
            }
        }

        card.addView(titleView)
        card.addView(
            messageView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(16)
            }
        )
        card.addView(dismissBtn)

        root.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return root
    }

    private fun buildLockdownView(
        context: Context,
        onDisableClick: () -> Unit
    ): View {
        val dp = { v: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics
            ).toInt()
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0x78070312 else 0xB8070312.toInt())
            setPadding(dp(24), dp(32), dp(24), dp(32))
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(24), dp(22), dp(22))
            background = OverlayBackdropBlur.createRoyalPurpleGlassDrawable(
                cornerRadiusPx = dp(24).toFloat(),
                strokeWidthPx = context.resources.displayMetrics.density * 1.0f,
                hasBlurredBackdrop = OverlayBackdropBlur.isCrossWindowBlurSupported(context),
                isWarningAccent = true
            )
        }

        val titleView = TextView(context).apply {
            text = "USB / Wireless Debugging Detected — Protection Locked"
            setTextColor(Color.parseColor("#F8F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val messageView = TextView(context).apply {
            text = "USB or Wireless Debugging is currently turned ON. Turn off debugging now to unlock normal device access."
            setTextColor(Color.parseColor("#E7DEFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0x66090417)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0x2EB89BFF)
            }
        }

        val disableBtn = TextView(context).apply {
            text = "Disable Debugging Now"
            setTextColor(Color.parseColor("#F8F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            isClickable = true
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#5B32C7"), Color.parseColor("#43209E"))
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0x3DB89BFF)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                removeAllLockdownViewsInternal(context)
                onDisableClick()
            }
        }

        card.addView(titleView)
        card.addView(
            messageView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(18)
            }
        )
        card.addView(disableBtn)

        root.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return root
    }
}

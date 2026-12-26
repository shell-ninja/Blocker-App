package com.blocker

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.ApplicationExitInfo
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Persistent foreground service to ensure the Blocker app process remains alive with
 * foreground priority in the background, preventing Android low memory killer and
 * OEM battery managers (MIUI, Samsung OneUI, HiOS, ColorOS) from killing the service.
 * Also runs scheduled background update checks every 2h (24h backoff when update pending).
 */
class BlockerForegroundService : Service {
    constructor() : super()

    companion object {
        const val CHANNEL_ID = "blocker_protection_channel"
        const val UPDATE_CHANNEL_ID = "blocker_updates"
        const val NOTIFICATION_ID = 1001
        const val UPDATE_NOTIFICATION_ID = 1002
        const val TAMPER_NOTIFICATION_ID = 1003
        const val RECOVERY_CHANNEL_ID = "blocker_tamper_recovery"
        const val RECOVERY_NOTIFICATION_ID = 1004
        const val TAMPER_RECOVERY_INTERVAL_MS = 15_000L

        val BANKING_PACKAGES = setOf(
            "com.bKash.customerapp",
            "com.konasl.nagad",
            "bd.com.upay.customer",
            "com.dbbl.mbs.apps.holder",
            "com.ibbl.cellfin"
        )

        const val REGULAR_UPDATE_COOLDOWN_MS = 2L * 60 * 60 * 1000L  // 2 hours
        const val PENDING_UPDATE_COOLDOWN_MS = 24L * 60 * 60 * 1000L // 24 hours
        const val USAGE_FOCUS_FALLBACK_POLL_MS = 1_200L
        const val USAGE_FOCUS_FALLBACK_COOLDOWN_MS = 1_500L
        const val USAGE_FOCUS_LOOKBACK_MS = 4_000L

        data class UsageFallbackDecision(
            val shouldBringBlockerToFront: Boolean,
            val shouldHealAccessibility: Boolean
        )

        fun evaluateUsageFocusFallbackPure(
            isProtectionActive: Boolean,
            isFocusActive: Boolean,
            isScreenInteractive: Boolean,
            isKeyguardLocked: Boolean,
            hasUsageStatsPermission: Boolean,
            isPackageBlocked: Boolean,
            isAccessibilityConnected: Boolean,
            nowElapsedMs: Long,
            lastBringToFrontElapsedMs: Long
        ): UsageFallbackDecision {
            if (!isProtectionActive || !isFocusActive || !isScreenInteractive || isKeyguardLocked || !hasUsageStatsPermission || !isPackageBlocked) {
                return UsageFallbackDecision(shouldBringBlockerToFront = false, shouldHealAccessibility = false)
            }
            val cooledDown = (nowElapsedMs - lastBringToFrontElapsedMs) >= USAGE_FOCUS_FALLBACK_COOLDOWN_MS
            return UsageFallbackDecision(
                shouldBringBlockerToFront = cooledDown,
                shouldHealAccessibility = !isAccessibilityConnected
            )
        }

        fun formatExitReasonSummary(timestampMs: Long, reason: Int, description: String?): String {
            val label = when (reason) {
                4 -> "REASON_CRASH"
                5 -> "REASON_CRASH_NATIVE"
                6 -> "REASON_ANR"
                7 -> "REASON_INITIALIZATION_FAILURE"
                8 -> "REASON_PERMISSION_CHANGE"
                9 -> "REASON_EXCESSIVE_RESOURCE_USAGE"
                10 -> "REASON_USER_REQUESTED"
                11 -> "REASON_USER_STOPPED"
                12 -> "REASON_DEPENDENCY_DIED"
                13 -> "REASON_OTHER"
                14 -> "REASON_FREEZER"
                3 -> "REASON_LOW_MEMORY"
                2 -> "REASON_SIGNALED"
                1 -> "REASON_EXIT_SELF"
                else -> "REASON_$reason"
            }
            val desc = description?.trim()?.take(120)?.takeIf { it.isNotEmpty() } ?: "none"
            return "$timestampMs|$label|$desc"
        }

        fun start(ctx: Context) {
            DeviceOwnerHelper.enforceDisallowSafeBoot(ctx)
            try {
                val intent = Intent(ctx, BlockerForegroundService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            } catch (t: Throwable) {
                if (Build.VERSION.SDK_INT >= 31 && t is android.app.ForegroundServiceStartNotAllowedException) {
                    // Ignored on Android 12-15+ when OS blocks background FGS start
                }
            }
        }

        fun stop(ctx: Context) {
            runCatching {
                val intent = Intent(ctx, BlockerForegroundService::class.java)
                ctx.stopService(intent)
            }
        }
    }

    private val updateExecutor = Executors.newSingleThreadScheduledExecutor()
    private val watchdogExecutor = Executors.newSingleThreadScheduledExecutor()
    private var watchdogFuture: ScheduledFuture<*>? = null
    @Volatile private var isScreenInteractive = true
    @Volatile private var lastUsageFallbackPollElapsedMs = 0L
    @Volatile private var lastUsageFallbackBringToFrontElapsedMs = 0L
    private var screenReceiverRegistered = false
    private var lastTamperAlertTs = 0L

    private var timeReceiverRegistered = false
    private val timeTamperReceiver = TimeTamperReceiver()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    MonotonicClockGuard.checkpointAll(this@BlockerForegroundService)
                    TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(this@BlockerForegroundService)
                    DeviceOwnerController.applyMaxLockdown(this@BlockerForegroundService)
                    DebuggingEnforcementController.enforceOnTimerExpiryOrLock(this@BlockerForegroundService)
                    AccessibilityAutoRestoreWatchdog.checkAndHeal(this@BlockerForegroundService)
                    checkStandardModeTamperRecovery()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    MonotonicClockGuard.checkpointAll(this@BlockerForegroundService, fromShutdown = true)
                    TamperCurtainOverlay.dismissImmediately(this@BlockerForegroundService)
                    AccessibilityToggleMuteOverlay.hide()
                    BlockedFullPageOverlay.dismissImmediately()
                }
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var a11yObserverRegistered = false
    private val a11ySettingsObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            AccessibilityAutoRestoreWatchdog.checkAndHeal(this@BlockerForegroundService)
        }
    }
    private val updateCheckRunnable = object : Runnable {
        override fun run() {
            checkUpdateSchedule()
            handler.postDelayed(this, 15 * 60 * 1000L) // evaluate schedule every 15 minutes
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        recordLastProcessExitReason()
        SystemExemptions.init(this)
        MonotonicClockGuard.onBootCompleted(this)
        TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(this)
        DeviceOwnerController.applyMaxLockdown(this)
        if (TamperGuardPolicy.isDebuggingLockActive(this)) {
            TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
        }
        createNotificationChannel()
        handler.postDelayed(updateCheckRunnable, 30_000L) // initial check 30s after service launch
        registerScreenReceiver()
        registerTimeReceiver()
        if (!a11yObserverRegistered) {
            runCatching {
                contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                    false,
                    a11ySettingsObserver
                )
                a11yObserverRegistered = true
            }
        }
        startWatchdog()
    }

    override fun onDestroy() {
        MonotonicClockGuard.checkpointAll(this, fromShutdown = true)
        TamperCurtainOverlay.dismissImmediately(this)
        TamperCurtainOverlay.cleanup(this)
        BlockedFullPageOverlay.dismissImmediately()
        BlockedFullPageOverlay.cleanup()
        handler.removeCallbacks(updateCheckRunnable)
        stopWatchdog()
        if (a11yObserverRegistered) {
            runCatching { contentResolver.unregisterContentObserver(a11ySettingsObserver) }
            a11yObserverRegistered = false
        }
        unregisterScreenReceiver()
        unregisterTimeReceiver()
        runCatching { updateExecutor.shutdownNow() }
        runCatching { watchdogExecutor.shutdownNow() }
        runCatching { FocusNotificationManager.cancelTimer(this) }
        runCatching { clearTamperRecoveryNotification() }
        super.onDestroy()
        if (ProtectionStateCache.isProtectionActiveNow(this)) {
            start(this)
        }
    }

    private fun registerScreenReceiver() {
        if (!screenReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                registerReceiver(screenReceiver, filter)
                screenReceiverRegistered = true
            }
        }
    }

    private fun unregisterScreenReceiver() {
        if (screenReceiverRegistered) {
            runCatching {
                unregisterReceiver(screenReceiver)
                screenReceiverRegistered = false
            }
        }
    }

    private fun registerTimeReceiver() {
        if (!timeReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    addAction(Intent.ACTION_SHUTDOWN)
                }
                registerReceiver(timeTamperReceiver, filter)
                timeReceiverRegistered = true
            }
        }
    }

    private fun unregisterTimeReceiver() {
        if (timeReceiverRegistered) {
            runCatching {
                unregisterReceiver(timeTamperReceiver)
                timeReceiverRegistered = false
            }
        }
    }

    @Volatile private var lastPrayerDndSyncElapsed = 0L
    @Volatile private var lastTamperRecoveryCheckElapsed = 0L
    @Volatile private var wasTamperInterruptedEpisode = false
    @Volatile private var wasSessionActiveForNotif = false

    private fun startWatchdog() {
        stopWatchdog()
        watchdogFuture = watchdogExecutor.scheduleWithFixedDelay({
            val elapsed = android.os.SystemClock.elapsedRealtime()
            if (isScreenInteractive && (elapsed - lastTamperRecoveryCheckElapsed) >= TAMPER_RECOVERY_INTERVAL_MS) {
                lastTamperRecoveryCheckElapsed = elapsed
                runCatching { checkStandardModeTamperRecovery() }
            }
            if (elapsed - lastPrayerDndSyncElapsed >= 1000L) {
                lastPrayerDndSyncElapsed = elapsed
                runCatching { MonotonicClockGuard.checkpointAll(this) }
                runCatching { AccessibilityPenaltyController.reconcile(this, elapsed) }
                runCatching { TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(this) }
                runCatching { TamperGuardPolicy.isAdbSetupWindowActive(this) }
                runCatching {
                    if (TamperGuardPolicy.isDebuggingLockActive(this) &&
                        DebuggingEnforcementController.isAnyDebuggingOn(this) &&
                        !BlockerAccessibilityService.isAutoDisableAdbModeActive() &&
                        !DebuggingEnforcementController.shouldTemporarilyAllowDeveloperOptionsForShutoff(this) &&
                        !TamperCurtainOverlay.isCurrentlyShowing()
                    ) {
                        DebuggingEnforcementController.enforceDebuggingShutdown(this, forceAutoDisableRetry = false)
                    }
                }
                runCatching { BlockerStore.syncPrayerAutoDnd(this) }
                runCatching { FocusNotificationManager.onTick(this) }
                runCatching { AccessibilityAutoRestoreWatchdog.checkAndHeal(this, elapsed) }
                runCatching {
                    val snap = com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
                    val sessionNow = snap.isManualFocusRunningNow() ||
                        snap.isStudyModeRunningNow(this) ||
                        snap.getActiveScheduleNow() != null ||
                        snap.getActivePrayerSlotNow() != null
                    if (sessionNow && !wasSessionActiveForNotif) {
                        BlockerNotificationListenerService.sweepActiveNotificationsIfRunning()
                    }
                    wasSessionActiveForNotif = sessionNow
                }
            }
            if (!isScreenInteractive) return@scheduleWithFixedDelay
            runCatching { inspectUsageFocusFallback(elapsed) }
            runCatching { inspectForegroundState() }
        }, 1000L, 250L, TimeUnit.MILLISECONDS)
    }

    private fun recordLastProcessExitReason() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val reasons = am.getHistoricalProcessExitReasons(packageName, 0, 3)
            val latest = reasons.firstOrNull() ?: return
            val summary = formatExitReasonSummary(latest.timestamp, latest.reason, latest.description)
            BlockerStore.prefs(this).edit().putString("last_process_exit_reason", summary).apply()
        }
    }

    private fun hasUsageStatsPermission(): Boolean = runCatching {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun getLatestUsageForegroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(now - USAGE_FOCUS_LOOKBACK_MS, now) }.getOrNull() ?: return null
        var lastPkg: String? = null
        val ev = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            @Suppress("DEPRECATION")
            val isFgEvent = ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (isFgEvent && !ev.packageName.isNullOrBlank()) {
                lastPkg = ev.packageName
            }
        }
        return lastPkg
    }

    private fun inspectUsageFocusFallback(elapsedMs: Long) {
        if (elapsedMs - lastUsageFallbackPollElapsedMs < USAGE_FOCUS_FALLBACK_POLL_MS) return
        lastUsageFallbackPollElapsedMs = elapsedMs

        if (!ProtectionStateCache.isProtectionActiveNow(this)) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive != false
        val keyguardLocked = km?.isKeyguardLocked == true
        if (!interactive || keyguardLocked) return

        val snapshot = com.blocker.data.RuleSnapshotHolder.getFreshSnapshot(this)
        val isPenaltyFocus = AccessibilityPenaltyController.isStrictPenaltyFocusActive(this)
        val isNormalFocus = snapshot.isManualFocusRunningNow() ||
            snapshot.getActiveScheduleNow() != null ||
            snapshot.getActivePrayerSlotNow() != null
        if (!isPenaltyFocus && !isNormalFocus) return
        if (!hasUsageStatsPermission()) return

        val topPkg = getLatestUsageForegroundPackage() ?: return

        // Enforce active 15-minute System Settings lock via UsageStats fallback even when Accessibility is down
        if (AccessibilityPenaltyController.isSettingsLockActive(this, elapsedMs) &&
            (topPkg.equals("com.android.settings", ignoreCase = true) || OemPackageResolver.isSettingsPackage(this, topPkg))
        ) {
            if ((elapsedMs - lastUsageFallbackBringToFrontElapsedMs) >= USAGE_FOCUS_FALLBACK_COOLDOWN_MS) {
                lastUsageFallbackBringToFrontElapsedMs = elapsedMs
                runCatching {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        )
                    }
                    startActivity(intent)
                }
            }
            if (!BlockerAccessibilityService.isServiceConnected) {
                runCatching { AccessibilityAutoRestoreWatchdog.checkAndHeal(this, elapsedMs) }
            }
            return
        }

        val isSafAllowed = !isPenaltyFocus && BackupRestoreFlowGuard.isAllowedSafPackage(topPkg)
        val isBlocked = !isSafAllowed && FocusEnforcer.isPackageBlockedByFocusNow(this, topPkg)
        val isVivoPlayStore = FocusEnforcer.shouldTriggerVivoPlayStoreSettingsLock(
            isVivoOrIqoo = FocusEnforcer.isVivoOrIqooDevice(),
            isFocusActive = true,
            pkg = topPkg
        )
        if (isVivoPlayStore) {
            runCatching {
                AccessibilityPenaltyController.activateSettingsLock15Min(
                    context = this,
                    nowElapsedMs = elapsedMs,
                    minDurationMs = FocusEnforcer.getActiveFocusRemainingMs(this)
                )
            }
            if (!BlockerAccessibilityService.isServiceConnected) {
                runCatching { AccessibilityAutoRestoreWatchdog.checkAndHeal(this, elapsedMs) }
            }
        }

        val decision = evaluateUsageFocusFallbackPure(
            isProtectionActive = true,
            isFocusActive = true,
            isScreenInteractive = true,
            isKeyguardLocked = false,
            hasUsageStatsPermission = true,
            isPackageBlocked = isBlocked,
            isAccessibilityConnected = BlockerAccessibilityService.isServiceConnected,
            nowElapsedMs = elapsedMs,
            lastBringToFrontElapsedMs = lastUsageFallbackBringToFrontElapsedMs
        )
        if (decision.shouldBringBlockerToFront) {
            lastUsageFallbackBringToFrontElapsedMs = elapsedMs
            runCatching {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                    putExtra("tab", "focus")
                }
                startActivity(intent)
            }
        }
        if (decision.shouldHealAccessibility) {
            runCatching { AccessibilityAutoRestoreWatchdog.checkAndHeal(this, elapsedMs) }
        }
    }

    private fun stopWatchdog() {
        watchdogFuture?.cancel(false)
        watchdogFuture = null
    }

    @Volatile private var lastTamperHomeKickWallMs = 0L

    private fun inspectForegroundState() {
        BlockerStore.checkAndApplyExpiredDelayTimers(this)

        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (nowElapsed - SystemExemptions.lastFocusHomeKickElapsedMs < 1200L) {
            return
        }

        val (topPkg, topCls, eventTs) = getTopActivity()
        val pkg = topPkg ?: return
        if (pkg == packageName) return
        val isBn = BlockerStore.popupLanguage(this) == "bn"

        // High-priority anti-tamper watchdog (Layer 1 & 2 fallback):
        // Guarded strictly against active curtain, 1800ms cooldown, and stale UsageStatsManager history.
        val isOwner = DeviceOwnerController.isDeviceOwner(this)
        val timeLockActive = !isOwner && TamperGuardPolicy.isTimeLockActive(this)
        val dbgLockActive = !isOwner && TamperGuardPolicy.isDebuggingLockActive(this)
        if ((timeLockActive || dbgLockActive) && (TamperGuardPolicy.isSettingsPackage(pkg) || pkg == "com.android.systemui")) {
            if (dbgLockActive) {
                TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
            }

            val svc = BlockerAccessibilityService.instance
            val liveRootPkg = svc?.getLiveRootWindowPackage()
            val blockedByCurtainOrCooldown = TamperCurtainOverlay.isCurrentlyShowing() ||
                (nowElapsed - TamperGuardPolicy.lastTamperHomeKickElapsedMs) < 1_500L
            val staleUsageStats = if (liveRootPkg != null) {
                !TamperGuardPolicy.isSettingsPackage(liveRootPkg) && liveRootPkg != "com.android.systemui"
            } else {
                eventTs <= lastTamperHomeKickWallMs
            }

            if (!blockedByCurtainOrCooldown && !staleUsageStats) {
                val isVerifiedSettings = ScopedTamperGuard.isVerifiedSettingsPackage(pkg)
                if (timeLockActive && isVerifiedSettings && TamperGuardPolicy.isDateTimeClassName(topCls)) {
                    if (svc != null) {
                        svc.triggerWatchdogDateTimeBlock(topCls)
                    } else {
                        TamperGuardPolicy.lastTamperHomeKickElapsedMs = nowElapsed
                        SystemExemptions.lastFocusHomeKickElapsedMs = nowElapsed
                        lastTamperHomeKickWallMs = System.currentTimeMillis()
                        TamperCurtainOverlay.showBriefly(
                            this,
                            title = if (isBn) "তারিখ ও সময় সেটিংস লক করা" else "Blocked: Date & Time Settings Locked",
                            message = if (isBn) "সুরক্ষা সক্রিয় থাকা অবস্থায় তারিখ ও সময় পরিবর্তন করা যাবে না।"
                                      else "Date & Time settings cannot be opened while protection is active."
                        ) { kickToHome() }
                        kickToHome()
                    }
                    return
                }
                if (dbgLockActive && TamperGuardPolicy.isDevOrDebuggingClassName(topCls) &&
                    !BlockerAccessibilityService.isAutoDisableAdbModeActive() &&
                    !DebuggingEnforcementController.shouldTemporarilyAllowDeveloperOptionsForShutoff(this)
                ) {
                    if (svc != null) {
                        svc.triggerWatchdogDevOrDebuggingBlock(topCls)
                    } else {
                        TamperGuardPolicy.lastTamperHomeKickElapsedMs = nowElapsed
                        SystemExemptions.lastFocusHomeKickElapsedMs = nowElapsed
                        lastTamperHomeKickWallMs = System.currentTimeMillis()
                        TamperCurtainOverlay.showBriefly(
                            this,
                            title = if (isBn) "ডেভেলপার ও ডিবাগিং লক করা" else "Blocked: Developer & Debugging Settings Locked",
                            message = if (isBn) "সুরক্ষা সক্রিয় থাকা অবস্থায় Developer Options ও USB/Wireless ডিবাগিং লক করা।"
                                      else "Developer Options and USB/Wireless debugging are locked while protection is active."
                        ) { kickToHome() }
                        kickToHome()
                    }
                    return
                }
            }
        }

        val isStage4FocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(this)
        val isExemptForWatchdog = if (isStage4FocusActive) {
            OemPackageResolver.isStage4FocusExemptPackage(this, pkg)
        } else {
            SystemExemptions.isNeverBlockPackage(this, pkg)
        }
        if (isExemptForWatchdog) return

        // 1. Focus Mode Watchdog Enforcement (Immediate fallback even if accessibility is interrupted)
        if (FocusEnforcer.inspectWatchdogForeground(this, pkg)) {
            return
        }

        val active = BlockerStore.active(this)
        val shield = BlockerStore.shield(this)
        val guardOpen = BlockerStore.guardOpen(this, "shield") || BlockerStore.guardOpen(this, "protection")

        // If protection is not engaged or user deliberately passed delay timer, skip
        if (!active || !shield || guardOpen) return

        // Blocked app enforcement fallback (even if accessibility is off/interrupted)
        val blockedApps = BlockerStore.set(this, "apps")
        if (pkg in blockedApps) {
            if (SystemExemptions.isNeverBlockPackage(this, pkg)) return
            SystemExemptions.lastFocusHomeKickElapsedMs = android.os.SystemClock.elapsedRealtime()
            kickToHome()
            showTamperAlert(
                title = if (isBn) "অ্যাপটি বন্ধ রাখা হয়েছে" else "App Blocked",
                message = if (isBn) "মনোযোগ ধরে রাখতে এই অ্যাপটি বন্ধ করা হয়েছে।"
                          else "This app is restricted to help maintain focus."
            )
            return
        }

        // Approved Browser Whitelist enforcement fallback
        if (BrowserRegistry.isDisallowedBrowser(this, pkg)) {
            SystemExemptions.lastFocusHomeKickElapsedMs = android.os.SystemClock.elapsedRealtime()
            kickToHome()
            showTamperAlert(
                title = if (isBn) "অননুমোদিত ব্রাউজার ব্লক করা হয়েছে" else "Unapproved Browser Blocked",
                message = if (isBn) "ব্লকারের Approved Browsers তালিকাভুক্ত নয় এমন ব্রাউজার বন্ধ করা হয়েছে।"
                          else "Only approved browsers in Blocker settings can be opened while Protection Mode is active."
            )
        }
    }

    private fun getDefaultLauncherPackage(): String? = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        resolveInfo?.activityInfo?.packageName
    }.getOrNull()

    private fun isStrictCoreSystemExempt(pkg: String): Boolean = FocusEnforcer.isStrictCoreSystemExempt(this, pkg)

    private fun getAllowedFocusPackages(): Set<String> {
        val now = SecureTime.now(this)
        val isManual = BlockerStore.focusUntil(this) > now
        val activeSchedules = BlockerStore.schedules(this).filter { BlockerStore.scheduleIsActiveNow(it, this) }
        val activePrayer = BlockerStore.activePrayerSlot(this)

        val allowed = mutableSetOf<String>()
        if (isManual || activePrayer != null) {
            allowed.addAll(BlockerStore.focusApps(this))
        }
        for (s in activeSchedules) {
            allowed.addAll(s.allowedApps)
            allowed.addAll(s.allowedPackages)
        }
        return allowed
    }

    private fun getTopActivity(): Triple<String?, String?, Long> {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return Triple(null, null, 0L)
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 3000, now) ?: return Triple(null, null, 0L)
        var lastPkg: String? = null
        var lastCls: String? = null
        var lastTs = 0L
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastPkg = event.packageName
                lastCls = event.className
                lastTs = event.timeStamp
            }
        }
        return Triple(lastPkg, lastCls, lastTs)
    }

    private fun isInstaller(pkg: String): Boolean {
        if (pkg.isEmpty() || pkg in BANKING_PACKAGES || pkg == packageName) return false
        val lower = pkg.lowercase()
        return lower.contains("packageinstaller") ||
            lower.contains("packagemanager") ||
            (lower.contains("installer") && !lower.contains("permission"))
    }

    private fun kickToHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { startActivity(homeIntent) }
    }

    internal fun showTamperAlert(title: String, message: String) {
        val now = System.currentTimeMillis()
        if (now - lastTamperAlertTs < 2000L) return
        lastTamperAlertTs = now
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = if (launchIntent != null) PendingIntent.getActivity(this, 0, launchIntent, flags) else null
            val builder = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
            if (pendingIntent != null) builder.setContentIntent(pendingIntent)
            nm.notify(TAMPER_NOTIFICATION_ID, builder.build())
        }
    }

    private fun checkStandardModeTamperRecovery() {
        val guardUnlockedOrOff = DeviceOwnerController.isDeviceOwner(this) ||
            !ProtectionStateCache.isProtectionActiveNow(this) ||
            !BlockerStore.active(this) ||
            BlockerStore.guardOpen(this, "protection") ||
            BlockerStore.guardOpen(this, "shield")

        if (guardUnlockedOrOff) {
            wasTamperInterruptedEpisode = false
            clearTamperRecoveryNotification()
            return
        }

        val cr = contentResolver
        val a11yMasterOn = runCatching {
            Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        }.getOrDefault(false)
        val enabledServices = runCatching {
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        }.getOrDefault("")
        val isA11yActive = a11yMasterOn && enabledServices.contains(packageName)

        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val isAdminActive = runCatching {
            dpm?.isAdminActive(DeviceOwnerHelper.getAdminComponent(this)) == true
        }.getOrDefault(false)

        if (!isA11yActive || !isAdminActive) {
            if (!wasTamperInterruptedEpisode) {
                wasTamperInterruptedEpisode = true
                BlockerStore.incr(this, "tamper")
            }
            showTamperRecoveryNotification()
        } else {
            wasTamperInterruptedEpisode = false
            clearTamperRecoveryNotification()
        }
    }

    private fun showTamperRecoveryNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val launchIntent = (packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, MainActivity::class.java)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_restore_permissions", true)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getActivity(this, RECOVERY_NOTIFICATION_ID, launchIntent, flags)
            val isBn = BlockerStore.popupLanguage(this) == "bn"
            val title = if (isBn) "সুরক্ষা বিঘ্নিত হয়েছে" else "Protection Interrupted"
            val message = if (isBn) {
                "সুরক্ষা টেম্পার শনাক্ত হয়েছে — অবিলম্বে ব্লকার পুনরুদ্ধার করতে ট্যাপ করুন"
            } else {
                "Protection Tamper Detected — Tap to restore Blocker immediately"
            }
            val builder = NotificationCompat.Builder(this, RECOVERY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lock_cyber)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
            nm.notify(RECOVERY_NOTIFICATION_ID, builder.build())
        }
    }

    private fun clearTamperRecoveryNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(RECOVERY_NOTIFICATION_ID)
        }
    }

    private fun checkAndNotifyIfAccessibilityDisabled() {
        AccessibilityAutoRestoreWatchdog.checkAndHeal(this)
    }

    private fun showAccessibilityReEnableNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            PermissionFlowTracker.isLaunchingPermissionIntent = true
            PermissionFlowTracker.lastAccessibilityPermissionRequestMs = SystemClock.elapsedRealtime()
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getActivity(this, 9001, intent, flags)
            val isBn = BlockerStore.popupLanguage(this) == "bn"
            val title = if (isBn) "সাময়িক বিরতি সমাপ্ত" else "Temporary Pause Ended"
            val message = if (isBn) "ব্লকার অ্যাক্সেসিবিলিটি পুনরায় চালু করতে ট্যাপ করুন" else "Tap to re-enable Blocker Accessibility"
            val builder = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
            nm.notify(9001, builder.build())
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (ProtectionStateCache.isProtectionActiveNow(this)) {
            start(this)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            // Fallback for devices without type declaration
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Blocker Protection",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps Blocker running reliably in the background."
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
                nm.createNotificationChannel(channel)
            }
            if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
                val updateChannel = NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    "Blocker Updates",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifications for new releases and updates."
                }
                nm.createNotificationChannel(updateChannel)
            }
            if (nm.getNotificationChannel(RECOVERY_CHANNEL_ID) == null) {
                val recoveryChannel = NotificationChannel(
                    RECOVERY_CHANNEL_ID,
                    "Protection Recovery Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts if Blocker permissions are disabled while Protection Mode is active."
                }
                nm.createNotificationChannel(recoveryChannel)
            }
        }
    }

    private fun checkUpdateSchedule() {
        val prefs = BlockerStore.prefs(this)
        val lastCheck = prefs.getLong("last_update_check_ts", 0L)
        val hasPendingUpdate = prefs.getBoolean("has_pending_update", false)
        val cooldownMs = if (hasPendingUpdate) PENDING_UPDATE_COOLDOWN_MS else REGULAR_UPDATE_COOLDOWN_MS
        val now = System.currentTimeMillis()
        if (now - lastCheck >= cooldownMs) {
            updateExecutor.execute {
                runBackgroundUpdateCheck()
            }
        }
    }

    private fun runBackgroundUpdateCheck() {
        try {
            val url = URL(com.blocker.data.UpdateManager.GITHUB_API_URL)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github.v3+json")
                setRequestProperty("User-Agent", "Blocker-App")
            }
            val code = conn.responseCode
            val tagName = if (code == 200) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val resp = reader.readText()
                reader.close()
                conn.disconnect()
                JSONObject(resp).optString("tag_name", "")
            } else {
                conn.disconnect()
                if (code == 403 || code == 429) {
                    com.blocker.data.UpdateManager.resolveLatestTagViaWeb().orEmpty()
                } else {
                    ""
                }
            }

            if (tagName.isNotBlank()) {
                val version = tagName.removePrefix("v").removePrefix("V")
                val currentVersion = runCatching {
                    packageManager.getPackageInfo(packageName, 0).versionName.orEmpty().trim()
                }.getOrDefault("")

                val hasUpdate = isNewerVersion(version, currentVersion)
                val prefs = BlockerStore.prefs(this)
                val now = System.currentTimeMillis()

                prefs.edit()
                    .putLong("last_update_check_ts", now)
                    .putBoolean("has_pending_update", hasUpdate)
                    .apply()

                if (hasUpdate) {
                    val lastNotified = prefs.getString("last_notified_version", null)
                    if (lastNotified != version) {
                        prefs.edit().putString("last_notified_version", version).apply()
                        showUpdateNotification(tagName, version)
                    }
                }
            }
        } catch (_: Throwable) {
            // Network failure / offline: safe ignore, will retry
        }
    }

    private fun isNewerVersion(v1: String, v2: String): Boolean {
        if (v1.isEmpty() || v2.isEmpty()) return false
        val p1 = v1.split('-', '+')[0].split('.').map { it.toIntOrNull() ?: 0 }
        val p2 = v2.split('-', '+')[0].split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(p1.size, p2.size)
        for (i in 0 until maxLen) {
            val num1 = p1.getOrElse(i) { 0 }
            val num2 = p2.getOrElse(i) { 0 }
            if (num1 > num2) return true
            if (num1 < num2) return false
        }
        return false
    }

    private fun showUpdateNotification(tagName: String, version: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra("open_update", true)
                putExtra("update_version", version)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getActivity(this, UPDATE_NOTIFICATION_ID, launchIntent, flags)
            val builder = NotificationCompat.Builder(this, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Blocker Update Available ($tagName)")
                .setContentText("Blocker $tagName is now available with new features and fixes. Tap to update.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Blocker $tagName is now available with new features and fixes. Tap to update."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            nm.notify(UPDATE_NOTIFICATION_ID, builder.build())
        } catch (_: Throwable) {}
    }

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = if (launchIntent != null) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            PendingIntent.getActivity(this, 0, launchIntent, flags)
        } else null

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val appIconRes = applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_lock_idle_lock

        builder.setContentTitle("Blocker is active")
            .setContentText("Continuous distraction and adult content protection.")
            .setSmallIcon(appIconRes)
            .setOngoing(true)
            .setAutoCancel(false)

        if (pendingIntent != null) {
            builder.setContentIntent(pendingIntent)
        }

        return builder.build()
    }
}

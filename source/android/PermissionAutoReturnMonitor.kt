package com.blocker

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PermissionType(val displayName: String) {
    OVERLAY("Display over other apps"),
    ACCESSIBILITY("Accessibility Service"),
    USAGE_ACCESS("Usage Access"),
    NOTIFICATION_LISTENER("Notification Access"),
    DND_ACCESS("Do Not Disturb Access"),
    BATTERY_UNRESTRICTED("Unrestricted Battery"),
    EXACT_ALARM("Alarms & Reminders"),
    DEVICE_ADMIN("Device Administrator")
}

data class PendingPermissionReturn(
    val type: PermissionType,
    val returnRoute: String,
    val deadlineElapsedMs: Long
)

data class GrantedPermissionFeedback(
    val permissionType: PermissionType,
    val shownAtElapsedMs: Long
)

/**
 * Monotonic-bounded auto-return watcher that brings Blocker back to the foreground the instant
 * a user grants a requested permission inside Android Settings (eliminating manual Back taps).
 *
 * Strictly uses [SystemClock.elapsedRealtime] (90s bounded timeout) and clears all state as soon as
 * the permission transitions false -> true or when MainActivity resumes manually.
 */
object PermissionAutoReturnMonitor {

    const val ACTION_PERMISSION_AUTO_RETURN = "com.blocker.action.PERMISSION_AUTO_RETURN"
    const val EXTRA_RETURN_ROUTE = "extra_return_route"
    const val EXTRA_GRANTED_PERMISSION = "extra_granted_permission"
    const val WATCH_TIMEOUT_MS = 90_000L
    const val POLL_INTERVAL_MS = 300L

    sealed class PollOutcome {
        data class Granted(val pending: PendingPermissionReturn) : PollOutcome()
        object Expired : PollOutcome()
        object ContinueWaiting : PollOutcome()
        object None : PollOutcome()
    }

    private val lock = Any()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var pending: PendingPermissionReturn? = null

    private var pollRunnable: Runnable? = null

    private val _pendingReturnRoute = MutableStateFlow<String?>(null)
    val pendingReturnRoute: StateFlow<String?> = _pendingReturnRoute.asStateFlow()

    private val _grantedFeedback = MutableStateFlow<GrantedPermissionFeedback?>(null)
    val grantedFeedback: StateFlow<GrantedPermissionFeedback?> = _grantedFeedback.asStateFlow()

    fun peekPending(): PendingPermissionReturn? = synchronized(lock) { pending }

    /**
     * Pure JVM-safe state arming helper (no Android Handler/Looper calls).
     */
    fun armPending(
        type: PermissionType,
        returnRoute: String,
        nowElapsedMs: Long,
        timeoutMs: Long = WATCH_TIMEOUT_MS
    ): PendingPermissionReturn = synchronized(lock) {
        val entry = PendingPermissionReturn(
            type = type,
            returnRoute = returnRoute.ifBlank { "settings" },
            deadlineElapsedMs = nowElapsedMs + timeoutMs.coerceAtLeast(1L)
        )
        pending = entry
        return entry
    }

    /**
     * Pure JVM-safe evaluation step used by both the 300ms poll loop and unit tests.
     * Clears [pending] immediately on Grant or Expiration so auto-return fires at most once.
     */
    fun evaluatePollStep(isGrantedNow: Boolean, nowElapsedMs: Long): PollOutcome = synchronized(lock) {
        val current = pending ?: return PollOutcome.None
        if (nowElapsedMs >= current.deadlineElapsedMs) {
            pending = null
            return PollOutcome.Expired
        }
        if (isGrantedNow) {
            pending = null
            return PollOutcome.Granted(current)
        }
        return PollOutcome.ContinueWaiting
    }

    /**
     * Atomically checks whether [type] is currently awaited (before the monotonic deadline) and
     * clears pending state so it fires at most once. Used by BlockerAccessibilityService.onServiceConnected()
     * so Accessibility auto-return never runs on device reboot or background restarts.
     */
    fun consumeIfWaitingFor(
        type: PermissionType,
        nowElapsedMs: Long = safeElapsedRealtime()
    ): PendingPermissionReturn? {
        val consumed = synchronized(lock) {
            val current = pending ?: return@synchronized null
            if (nowElapsedMs >= current.deadlineElapsedMs) {
                pending = null
                return@synchronized null
            }
            if (current.type != type) {
                return@synchronized null
            }
            pending = null
            current
        }
        if (consumed != null || synchronized(lock) { pending == null }) {
            cancelPollCallbacks()
        }
        return consumed
    }

    /**
     * Pure JVM-safe cancellation (clears in-memory pending state and stops poll runnable if on Android).
     */
    fun cancel() {
        synchronized(lock) {
            pending = null
        }
        cancelPollCallbacks()
    }

    fun startWatching(context: Context, type: PermissionType, returnRoute: String) {
        val appCtx = context.applicationContext
        cancel()
        if (isPermissionGranted(appCtx, type)) {
            return
        }
        armPending(type, returnRoute, SystemClock.elapsedRealtime(), WATCH_TIMEOUT_MS)
        schedulePollLoop(appCtx)
    }

    private fun schedulePollLoop(appContext: Context) {
        cancelPollCallbacks()
        val runnable = object : Runnable {
            override fun run() {
                val cur = peekPending() ?: run {
                    pollRunnable = null
                    return
                }
                val granted = runCatching { isPermissionGranted(appContext, cur.type) }.getOrDefault(false)
                when (val outcome = evaluatePollStep(granted, SystemClock.elapsedRealtime())) {
                    is PollOutcome.Granted -> {
                        pollRunnable = null
                        launchReturnToBlocker(appContext, outcome.pending)
                    }
                    PollOutcome.Expired, PollOutcome.None -> {
                        pollRunnable = null
                    }
                    PollOutcome.ContinueWaiting -> {
                        mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                    }
                }
            }
        }
        pollRunnable = runnable
        mainHandler.postDelayed(runnable, POLL_INTERVAL_MS)
    }

    private fun cancelPollCallbacks() {
        runCatching {
            if (Looper.getMainLooper() != null) {
                pollRunnable?.let { mainHandler.removeCallbacks(it) }
            }
        }
        pollRunnable = null
    }

    private fun safeElapsedRealtime(): Long = runCatching {
        SystemClock.elapsedRealtime()
    }.getOrDefault(0L)

    fun buildReturnIntent(context: Context, pending: PendingPermissionReturn): Intent {
        return Intent(context, MainActivity::class.java).apply {
            action = ACTION_PERMISSION_AUTO_RETURN
            putExtra(EXTRA_RETURN_ROUTE, pending.returnRoute)
            putExtra(EXTRA_GRANTED_PERMISSION, pending.type.name)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
    }

    fun launchReturnToBlocker(context: Context, pending: PendingPermissionReturn) {
        val appCtx = context.applicationContext
        val action = Runnable {
            dispatchReturnNavigationAndBanner(pending.returnRoute, pending.type)
            val returnIntent = buildReturnIntent(appCtx, pending)
            // Prefer AccessibilityService context when active (holds BAL exemption across Android versions)
            val privilegedCtx: Context = BlockerAccessibilityService.instance ?: appCtx
            val launched = runCatching {
                privilegedCtx.startActivity(returnIntent)
                true
            }.getOrDefault(false)
            if (!launched && privilegedCtx !== appCtx) {
                runCatching { appCtx.startActivity(returnIntent) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    fun handleAutoReturnIntent(intent: Intent?) {
        if (intent?.action != ACTION_PERMISSION_AUTO_RETURN) return
        val route = intent.getStringExtra(EXTRA_RETURN_ROUTE)
        val permType = parsePermissionType(intent.getStringExtra(EXTRA_GRANTED_PERMISSION))
        PermissionFlowTracker.clearGrantWindow()
        cancel()
        dispatchReturnNavigationAndBanner(route, permType)
    }

    /**
     * Called in MainActivity.onResume(): if the user returned to Blocker directly after granting a
     * pending permission (e.g. direct system dialog), records confirmation feedback; either way,
     * cancels any active monitor loop so no polling job leaks while Blocker is in foreground.
     */
    fun handleHostActivityResumed(context: Context) {
        val current = peekPending()
        if (current != null && isPermissionGranted(context, current.type)) {
            consumeIfWaitingFor(current.type)?.let {
                reportGrantedFeedback(it.type)
            }
        }
        cancel()
        PermissionFlowTracker.clearGrantWindow()
    }

    fun dispatchReturnNavigationAndBanner(route: String?, permissionType: PermissionType?) {
        if (!route.isNullOrBlank()) {
            _pendingReturnRoute.value = route
        }
        if (permissionType != null) {
            reportGrantedFeedback(permissionType)
        }
    }

    fun reportGrantedFeedback(type: PermissionType) {
        _grantedFeedback.value = GrantedPermissionFeedback(
            permissionType = type,
            shownAtElapsedMs = safeElapsedRealtime()
        )
    }

    fun consumePendingReturnRoute() {
        _pendingReturnRoute.value = null
    }

    fun clearGrantedFeedback() {
        _grantedFeedback.value = null
    }

    fun parsePermissionType(raw: String?): PermissionType? =
        PermissionType.values().firstOrNull { it.name == raw }

    fun isPermissionGranted(context: Context, type: PermissionType): Boolean = when (type) {
        PermissionType.OVERLAY -> runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        PermissionType.ACCESSIBILITY -> isAccessibilityServiceEnabled(context)
        PermissionType.USAGE_ACCESS -> hasUsageAccessPermission(context)
        PermissionType.NOTIFICATION_LISTENER -> runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)
        PermissionType.DND_ACCESS -> runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.isNotificationPolicyAccessGranted == true
        }.getOrDefault(false)
        PermissionType.BATTERY_UNRESTRICTED -> runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
        PermissionType.EXACT_ALARM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                am?.canScheduleExactAlarms() == true
            }.getOrDefault(false)
        } else true
        PermissionType.DEVICE_ADMIN -> runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.isAdminActive(ComponentName(context, BlockerDeviceAdminReceiver::class.java)) == true
        }.getOrDefault(false)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (BlockerAccessibilityService.instance != null) return true
        val cn = ComponentName(context, BlockerAccessibilityService::class.java)
        val expectedFull = cn.flattenToString()
        val expectedShort = cn.flattenToShortString()
        val enabledServices = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        if (enabledServices.isEmpty()) return false
        return enabledServices.split(':').any { token ->
            val t = token.trim()
            t.equals(expectedFull, ignoreCase = true) ||
                t.equals(expectedShort, ignoreCase = true) ||
                t.contains(context.packageName, ignoreCase = true)
        }
    }

    private fun hasUsageAccessPermission(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
}

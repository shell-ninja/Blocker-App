package com.blocker

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Self-healing Accessibility watchdog that detects both OS-revoked (`DISABLED_BY_OS`) and
 * killed-binder (`ZOMBIE_UNBOUND`) Accessibility states whenever Protection Mode is active,
 * restores or toggle-heals via `WRITE_SECURE_SETTINGS` cleanly, or posts an actionable 1-tap
 * restoration notification when silent write permission is unavailable.
 */
object AccessibilityAutoRestoreWatchdog {

    const val HEAL_COOLDOWN_MS = 30_000L
    const val STARTUP_GRACE_MS = 15_000L
    const val ZOMBIE_REBIND_DELAY_MS = 180L
    const val DISCONNECT_HEAL_DELAY_MS = 1_500L
    const val NOTIFICATION_ID_A11Y_RESTORE = 1003
    private const val ALERT_CHANNEL_ID = "blocker_alerts"

    enum class AccessibilityHealth {
        HEALTHY,
        DISABLED_BY_OS,
        ZOMBIE_UNBOUND
    }

    @Volatile private var processStartElapsedMs: Long = 0L
    @Volatile private var lastHealAttemptElapsedMs: Long = 0L
    private val zombieToggleInProgress = AtomicBoolean(false)
    private val healLock = Any()

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val bgHandler: Handler by lazy {
        val t = HandlerThread("BlockerA11yHeal").apply { isDaemon = true; start() }
        Handler(t.looper)
    }

    private fun ensureStartupElapsed(nowElapsedMs: Long): Long {
        if (processStartElapsedMs == 0L) {
            processStartElapsedMs = nowElapsedMs
        }
        return processStartElapsedMs
    }

    /** Parses `enabledRaw` preserving all other services, then appends `targetFlat` without duplicates. */
    fun mergeAccessibilityService(existingRaw: String?, targetFlat: String, targetShort: String): String {
        val flat = targetFlat.trim()
        val shortName = targetShort.trim()
        val tokens = existingRaw.orEmpty()
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val result = ArrayList<String>(tokens.size + 1)
        val seen = HashSet<String>(tokens.size + 1)
        var hasSelf = false

        for (tok in tokens) {
            val lower = tok.lowercase()
            if (seen.add(lower)) {
                result.add(tok)
                if (lower == flat.lowercase() || (shortName.isNotEmpty() && lower == shortName.lowercase())) {
                    hasSelf = true
                }
            }
        }
        if (!hasSelf && flat.isNotEmpty()) {
            result.add(flat)
        }
        return result.joinToString(":")
    }

    /** Removes ONLY Blocker's entries from `existingRaw` during zombie toggle-heal, preserving all others. */
    fun removeAccessibilityService(existingRaw: String?, targetFlat: String, targetShort: String): String {
        val flatLower = targetFlat.trim().lowercase()
        val shortLower = targetShort.trim().lowercase()
        val tokens = existingRaw.orEmpty()
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val result = ArrayList<String>(tokens.size)
        val seen = HashSet<String>(tokens.size)
        for (tok in tokens) {
            val lower = tok.lowercase()
            if (lower == flatLower || (shortLower.isNotEmpty() && lower == shortLower)) {
                continue
            }
            if (seen.add(lower)) {
                result.add(tok)
            }
        }
        return result.joinToString(":")
    }

    fun isServiceListed(existingRaw: String?, targetFlat: String, targetShort: String): Boolean {
        val flatLower = targetFlat.trim().lowercase()
        val shortLower = targetShort.trim().lowercase()
        return existingRaw.orEmpty()
            .split(':')
            .any { raw ->
                val lower = raw.trim().lowercase()
                lower.isNotEmpty() && (lower == flatLower || (shortLower.isNotEmpty() && lower == shortLower))
            }
    }

    fun evaluateHealthState(
        enabledServicesRaw: String?,
        accessibilityEnabled: Int,
        targetFlat: String,
        targetShort: String,
        isServiceConnected: Boolean,
        isInManagerEnabledList: Boolean,
        nowElapsedMs: Long,
        startupElapsedMs: Long = 0L,
        graceWindowMs: Long = STARTUP_GRACE_MS
    ): AccessibilityHealth {
        if (!isServiceListed(enabledServicesRaw, targetFlat, targetShort) || accessibilityEnabled != 1) {
            return AccessibilityHealth.DISABLED_BY_OS
        }
        if (isServiceConnected || isInManagerEnabledList) {
            return AccessibilityHealth.HEALTHY
        }
        if (nowElapsedMs >= startupElapsedMs && (nowElapsedMs - startupElapsedMs) < graceWindowMs) {
            return AccessibilityHealth.HEALTHY
        }
        return AccessibilityHealth.ZOMBIE_UNBOUND
    }

    fun shouldAttemptHeal(
        isProtectionActive: Boolean,
        health: AccessibilityHealth,
        nowElapsedMs: Long,
        lastHealElapsedMs: Long,
        cooldownMs: Long = HEAL_COOLDOWN_MS
    ): Boolean {
        if (!isProtectionActive || health == AccessibilityHealth.HEALTHY) {
            return false
        }
        if (lastHealElapsedMs > 0L && nowElapsedMs >= lastHealElapsedMs && (nowElapsedMs - lastHealElapsedMs) < cooldownMs) {
            return false
        }
        return true
    }

    fun evaluateAccessibilityHealth(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): AccessibilityHealth {
        val startupMs = ensureStartupElapsed(nowElapsedMs)
        val appCtx = context.applicationContext
        val comp = ComponentName(appCtx, BlockerAccessibilityService::class.java)
        val targetFlat = comp.flattenToString()
        val targetShort = comp.flattenToShortString()

        val cr = appCtx.contentResolver
        val enabledRaw = runCatching {
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull()
        val a11yEnabled = runCatching {
            Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        }.getOrDefault(0)

        val am = appCtx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val inEnabledList = runCatching {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val resolvedPkg = info.resolveInfo?.serviceInfo?.packageName
                    val resolvedCls = info.resolveInfo?.serviceInfo?.name
                    info.id.equals(targetFlat, ignoreCase = true) ||
                        info.id.equals(targetShort, ignoreCase = true) ||
                        (resolvedPkg == appCtx.packageName && resolvedCls == BlockerAccessibilityService::class.java.name)
                } == true
        }.getOrDefault(false)

        return evaluateHealthState(
            enabledServicesRaw = enabledRaw,
            accessibilityEnabled = a11yEnabled,
            targetFlat = targetFlat,
            targetShort = targetShort,
            isServiceConnected = BlockerAccessibilityService.isServiceConnected,
            isInManagerEnabledList = inEnabledList,
            nowElapsedMs = nowElapsedMs,
            startupElapsedMs = startupMs
        )
    }

    fun hasWriteSecureSettingsPermission(context: Context): Boolean = runCatching {
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun onServiceConnected(context: Context) {
        ensureStartupElapsed(SystemClock.elapsedRealtime())
        synchronized(healLock) {
            zombieToggleInProgress.set(false)
        }
        clearRestoreAlertNotifications(context)
    }

    fun onServiceDisconnected(context: Context) {
        val appCtx = context.applicationContext
        if (!ProtectionStateCache.isProtectionActiveNow(appCtx)) {
            return
        }
        runCatching { BlockerForegroundService.start(appCtx) }
        mainHandler.postDelayed({
            checkAndHeal(appCtx)
        }, DISCONNECT_HEAL_DELAY_MS)
    }

    fun checkAndHeal(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val appCtx = context.applicationContext
        if (!ProtectionStateCache.isProtectionActiveNow(appCtx)) {
            clearRestoreAlertNotifications(appCtx)
            return
        }

        val health = evaluateAccessibilityHealth(appCtx, nowElapsedMs)
        if (health == AccessibilityHealth.HEALTHY) {
            clearRestoreAlertNotifications(appCtx)
            return
        }

        val canWriteSecure = hasWriteSecureSettingsPermission(appCtx)
        val allowHeal = synchronized(healLock) {
            if (!shouldAttemptHeal(true, health, nowElapsedMs, lastHealAttemptElapsedMs)) {
                false
            } else {
                lastHealAttemptElapsedMs = nowElapsedMs
                true
            }
        }
        if (!allowHeal) {
            return
        }

        if (!canWriteSecure) {
            postRestoreAlertNotification(appCtx)
            return
        }

        bgHandler.post {
            performSilentWriteHeal(appCtx, health)
        }
    }

    private fun performSilentWriteHeal(appCtx: Context, health: AccessibilityHealth) {
        val comp = ComponentName(appCtx, BlockerAccessibilityService::class.java)
        val targetFlat = comp.flattenToString()
        val targetShort = comp.flattenToShortString()
        val cr = appCtx.contentResolver

        if (health == AccessibilityHealth.DISABLED_BY_OS) {
            val wrote = runCatching {
                val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                val merged = mergeAccessibilityService(existing, targetFlat, targetShort)
                val ok1 = Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, merged)
                val ok2 = Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                ok1 && ok2
            }.getOrDefault(false)

            if (!wrote) {
                postRestoreAlertNotification(appCtx)
                return
            }
            bgHandler.postDelayed({
                if (evaluateAccessibilityHealth(appCtx) != AccessibilityHealth.HEALTHY) {
                    postRestoreAlertNotification(appCtx)
                } else {
                    clearRestoreAlertNotifications(appCtx)
                }
            }, 900L)
            return
        }

        // ZOMBIE_UNBOUND toggle-heal: remove Blocker cleanly -> wait 180ms -> re-add Blocker without disturbing other services
        if (!zombieToggleInProgress.compareAndSet(false, true)) {
            return
        }
        val removed = runCatching {
            val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val stripped = removeAccessibilityService(existing, targetFlat, targetShort)
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, stripped)
        }.getOrDefault(false)

        if (!removed) {
            zombieToggleInProgress.set(false)
            postRestoreAlertNotification(appCtx)
            return
        }

        bgHandler.postDelayed({
            try {
                runCatching {
                    val latest = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    val merged = mergeAccessibilityService(latest, targetFlat, targetShort)
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, merged)
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                }
                bgHandler.postDelayed({
                    if (!BlockerAccessibilityService.isServiceConnected &&
                        ProtectionStateCache.isProtectionActiveNow(appCtx) &&
                        evaluateAccessibilityHealth(appCtx) != AccessibilityHealth.HEALTHY
                    ) {
                        postRestoreAlertNotification(appCtx)
                    } else {
                        clearRestoreAlertNotifications(appCtx)
                    }
                }, 900L)
            } finally {
                zombieToggleInProgress.set(false)
            }
        }, ZOMBIE_REBIND_DELAY_MS)
    }

    fun postRestoreAlertNotification(context: Context) {
        val appCtx = context.applicationContext
        if (!ProtectionStateCache.isProtectionActiveNow(appCtx)) return
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Protection Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                )
                nm.createNotificationChannel(ch)
            }
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pi = PendingIntent.getActivity(appCtx, NOTIFICATION_ID_A11Y_RESTORE, intent, flags)
            val isBn = BlockerStore.popupLanguage(appCtx) == "bn"
            val title = if (isBn) {
                "সিস্টেম দ্বারা অ্যাক্সেসিবিলিটি বন্ধ হয়েছে"
            } else {
                "Accessibility Disabled by System"
            }
            val body = if (isBn) {
                "ব্লকার পুনরায় চালু করতে এখানে ট্যাপ করুন"
            } else {
                "Accessibility Disabled by System — Tap to restore Blocker"
            }
            val notification = NotificationCompat.Builder(appCtx, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(NOTIFICATION_ID_A11Y_RESTORE, notification)
        }
    }

    fun clearRestoreAlertNotifications(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(NOTIFICATION_ID_A11Y_RESTORE)
            nm.cancel(9001)
        }
    }
}

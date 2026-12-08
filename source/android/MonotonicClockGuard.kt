package com.blocker

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject
import kotlin.math.abs

/**
 * Hardware-monotonic countdown engine backed by SystemClock.elapsedRealtime(), BOOT_COUNT,
 * and Settings.Global.AUTO_TIME. Immune to manual Date & Time advances, timezone shifts,
 * offline clock-cheat reboots, and ADB date tampering.
 */
object MonotonicClockGuard {

    private const val PREF_NAME = "blocker_monotonic_timers"
    private const val KEY_PREFIX = "timer_"
    private const val FLAG_AUTO_TIME_TAMPERED = "auto_time_tampered_boot"
    private const val MAX_REASONABLE_OFFLINE_NO_NET_MS = 15L * 60_000L
    private const val MAX_REASONABLE_OFFLINE_WITH_NET_MS = 14L * 86_400_000L

    private val lock = Any()
    @Volatile private var lastCheckpointElapsedMs: Long = 0L

    private fun prefs(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isAutoTimeDisabled(c: Context): Boolean = runCatching {
        Settings.Global.getInt(c.contentResolver, Settings.Global.AUTO_TIME, 0) == 0
    }.getOrDefault(false)

    fun currentBootCount(c: Context): Int = runCatching {
        Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
    }.getOrDefault(0)

    private fun isNetworkValidated(c: Context): Boolean = runCatching {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun isAirplaneModeOn(c: Context): Boolean = runCatching {
        Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    }.getOrDefault(false)

    private data class TimerRecord(
        val durationMs: Long,
        val startedElapsedRealtimeMs: Long,
        val startedBootCount: Int,
        val startedWallEpochMs: Long,
        val accumulatedElapsedBeforeRebootMs: Long,
        val lastWallCheckpointMs: Long,
        val tamperedThisBoot: Boolean
    ) {
        fun toJson(): String = JSONObject()
            .put("durationMs", durationMs)
            .put("startedElapsedRealtimeMs", startedElapsedRealtimeMs)
            .put("startedBootCount", startedBootCount)
            .put("startedWallEpochMs", startedWallEpochMs)
            .put("accumulatedElapsedBeforeRebootMs", accumulatedElapsedBeforeRebootMs)
            .put("lastWallCheckpointMs", lastWallCheckpointMs)
            .put("tamperedThisBoot", tamperedThisBoot)
            .toString()

        companion object {
            fun fromJson(raw: String?): TimerRecord? {
                if (raw.isNullOrBlank()) return null
                return runCatching {
                    val o = JSONObject(raw)
                    TimerRecord(
                        durationMs = o.optLong("durationMs", 0L),
                        startedElapsedRealtimeMs = o.optLong("startedElapsedRealtimeMs", 0L),
                        startedBootCount = o.optInt("startedBootCount", 0),
                        startedWallEpochMs = o.optLong("startedWallEpochMs", 0L),
                        accumulatedElapsedBeforeRebootMs = o.optLong("accumulatedElapsedBeforeRebootMs", 0L),
                        lastWallCheckpointMs = o.optLong("lastWallCheckpointMs", o.optLong("startedWallEpochMs", 0L)),
                        tamperedThisBoot = o.optBoolean("tamperedThisBoot", false)
                    )
                }.getOrNull()
            }
        }
    }

    private fun saveRecord(c: Context, timerId: String, rec: TimerRecord) {
        prefs(c).edit().putString("$KEY_PREFIX$timerId", rec.toJson()).apply()
    }

    private fun loadRecord(c: Context, timerId: String): TimerRecord? =
        TimerRecord.fromJson(prefs(c).getString("$KEY_PREFIX$timerId", null))

    /**
     * Starts (or resets) a monotonic countdown anchor for [timerId] lasting [durationMs].
     * Returns the initial projected wall target timestamp (for UI legacy compatibility).
     */
    fun startTimer(c: Context, timerId: String, durationMs: Long): Long = synchronized(lock) {
        val safeDur = durationMs.coerceAtLeast(0L)
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val bootCount = currentBootCount(c)
        val rec = TimerRecord(
            durationMs = safeDur,
            startedElapsedRealtimeMs = nowElapsed,
            startedBootCount = bootCount,
            startedWallEpochMs = nowWall,
            accumulatedElapsedBeforeRebootMs = 0L,
            lastWallCheckpointMs = nowWall,
            tamperedThisBoot = false
        )
        saveRecord(c, timerId, rec)
        return nowWall + safeDur
    }

    /**
     * Ensures an existing legacy wall-clock deadline has a monotonic anchor (used once during upgrade).
     */
    fun ensureTimerAnchored(c: Context, timerId: String, legacyTargetWallMs: Long, maxSpanMs: Long = Long.MAX_VALUE) {
        synchronized(lock) {
            if (legacyTargetWallMs <= 0L) return
            if (loadRecord(c, timerId) != null) return
            val rem = (legacyTargetWallMs - System.currentTimeMillis()).coerceIn(0L, maxSpanMs)
            startTimer(c, timerId, rem)
        }
    }

    fun cancelTimer(c: Context, timerId: String) = synchronized(lock) {
        prefs(c).edit().remove("$KEY_PREFIX$timerId").apply()
    }

    fun hasTimer(c: Context, timerId: String): Boolean = synchronized(lock) {
        loadRecord(c, timerId) != null
    }

    /**
     * Returns true ONLY when an explicit monotonic pause/timer anchor has been started
     * with positive duration and elapsed-realtime start timestamp.
     */
    fun hasExplicitPauseAnchor(c: Context, timerId: String = "filtering_pause_10m"): Boolean = synchronized(lock) {
        val rec = loadRecord(c, timerId) ?: return false
        rec.durationMs > 0L && rec.startedElapsedRealtimeMs > 0L
    }

    /** Returns the explicit monotonic start anchor in elapsedRealtime ms, or 0L if none. */
    fun getTimerAnchorMs(c: Context, timerId: String = "filtering_pause_10m"): Long = synchronized(lock) {
        val rec = loadRecord(c, timerId) ?: return 0L
        if (rec.durationMs <= 0L || rec.startedElapsedRealtimeMs <= 0L) return 0L
        rec.startedElapsedRealtimeMs
    }

    /**
     * Strictly returns remaining filtering pause milliseconds (0L if no explicit pause anchor exists).
     */
    fun remainingPauseMs(c: Context, timerId: String = "filtering_pause_10m"): Long = synchronized(lock) {
        if (!hasExplicitPauseAnchor(c, timerId)) return 0L
        getRemainingMs(c, timerId).coerceAtLeast(0L)
    }

    fun computeSameBootRemainingMs(
        durationMs: Long,
        accumulatedBeforeRebootMs: Long,
        startedElapsedRealtimeMs: Long,
        nowElapsedRealtimeMs: Long
    ): Long {
        val sinceStart = (nowElapsedRealtimeMs - startedElapsedRealtimeMs).coerceAtLeast(0L)
        val totalElapsed = accumulatedBeforeRebootMs + sinceStart
        return (durationMs - totalElapsed).coerceAtLeast(0L)
    }

    /**
     * Returns remaining milliseconds using SystemClock.elapsedRealtime() on the current boot,
     * and validates AUTO_TIME + reboot integrity if a reboot occurred.
     */
    fun getRemainingMs(c: Context, timerId: String): Long = synchronized(lock) {
        val rec = loadRecord(c, timerId) ?: return 0L
        val nowBootCount = currentBootCount(c)
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val sameBoot = (nowBootCount == rec.startedBootCount) && (nowElapsed >= rec.startedElapsedRealtimeMs)

        if (sameBoot) {
            val sinceStart = (nowElapsed - rec.startedElapsedRealtimeMs).coerceAtLeast(0L)
            val expectedWall = rec.lastWallCheckpointMs + sinceStart
            val discrepancy = abs(nowWall - expectedWall)
            val autoTimeOff = isAutoTimeDisabled(c)
            if (!rec.tamperedThisBoot && (autoTimeOff && discrepancy > 60_000L || discrepancy > 300_000L)) {
                saveRecord(c, timerId, rec.copy(tamperedThisBoot = true))
                prefs(c).edit().putBoolean(FLAG_AUTO_TIME_TAMPERED, true).apply()
            }
            return computeSameBootRemainingMs(
                durationMs = rec.durationMs,
                accumulatedBeforeRebootMs = rec.accumulatedElapsedBeforeRebootMs,
                startedElapsedRealtimeMs = rec.startedElapsedRealtimeMs,
                nowElapsedRealtimeMs = nowElapsed
            )
        }

        // Case B: Reboot occurred (BOOT_COUNT changed or elapsedRealtime reset)
        val autoTimeOn = !isAutoTimeDisabled(c)
        val priorBootTampered = rec.tamperedThisBoot || prefs(c).getBoolean(FLAG_AUTO_TIME_TAMPERED, false)
        val wallDelta = nowWall - rec.lastWallCheckpointMs

        val creditedOfflineMs = if (!autoTimeOn || priorBootTampered || wallDelta <= 0L) {
            // AUTO_TIME == 0 or clock tamper flagged: treat offline reboot duration as 0ms
            0L
        } else {
            val hasTrustedNet = !isAirplaneModeOn(c) && isNetworkValidated(c)
            val bound = if (hasTrustedNet) {
                minOf(rec.durationMs, MAX_REASONABLE_OFFLINE_WITH_NET_MS)
            } else {
                MAX_REASONABLE_OFFLINE_NO_NET_MS
            }
            minOf(wallDelta, bound)
        }

        val newAccumulated = (rec.accumulatedElapsedBeforeRebootMs + creditedOfflineMs).coerceAtMost(rec.durationMs)
        val updated = rec.copy(
            startedElapsedRealtimeMs = nowElapsed,
            startedBootCount = nowBootCount,
            accumulatedElapsedBeforeRebootMs = newAccumulated,
            lastWallCheckpointMs = nowWall,
            tamperedThisBoot = false
        )
        saveRecord(c, timerId, updated)
        prefs(c).edit().putBoolean(FLAG_AUTO_TIME_TAMPERED, false).apply()

        return (rec.durationMs - newAccumulated).coerceAtLeast(0L)
    }

    fun isExpired(c: Context, timerId: String): Boolean = synchronized(lock) {
        val rec = loadRecord(c, timerId) ?: return false
        getRemainingMs(c, timerId) <= 0L && rec.durationMs >= 0L
    }

    fun isActive(c: Context, timerId: String): Boolean = synchronized(lock) {
        hasTimer(c, timerId) && getRemainingMs(c, timerId) > 0L
    }

    fun getProjectedTargetWallMs(c: Context, timerId: String): Long = synchronized(lock) {
        if (!hasTimer(c, timerId)) return 0L
        val rem = getRemainingMs(c, timerId)
        val now = System.currentTimeMillis()
        if (rem > 0L) now + rem else (now - 1000L)
    }

    /**
     * Persists hardware elapsed progress across normal uptime & shutdown without trusting
     * forward manual jumps in System.currentTimeMillis().
     */
    fun checkpointAll(c: Context, fromShutdown: Boolean = false): Unit = synchronized(lock) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!fromShutdown && nowElapsed - lastCheckpointElapsedMs < 55_000L) {
            return
        }
        lastCheckpointElapsedMs = nowElapsed

        val nowBootCount = currentBootCount(c)
        val nowWall = System.currentTimeMillis()
        val p = prefs(c)
        val editor = p.edit()
        var mutated = false
        val autoTimeOff = isAutoTimeDisabled(c)

        for ((k, raw) in p.all) {
            if (!k.startsWith(KEY_PREFIX)) continue
            val rec = TimerRecord.fromJson(raw as? String) ?: continue
            val sameBoot = (nowBootCount == rec.startedBootCount) && (nowElapsed >= rec.startedElapsedRealtimeMs)
            if (sameBoot) {
                val deltaElapsed = (nowElapsed - rec.startedElapsedRealtimeMs).coerceAtLeast(0L)
                if (deltaElapsed > 0L) {
                    val expectedWall = rec.lastWallCheckpointMs + deltaElapsed
                    val discrepancy = abs(nowWall - expectedWall)
                    val isTampered = rec.tamperedThisBoot ||
                        (autoTimeOff && discrepancy > 60_000L) ||
                        (discrepancy > 300_000L)
                    if (isTampered) {
                        editor.putBoolean(FLAG_AUTO_TIME_TAMPERED, true)
                    }
                    // Advance checkpoint wall anchor strictly by hardware elapsed delta so manual
                    // clock changes can never inject fake elapsed time into lastWallCheckpointMs.
                    val newRec = rec.copy(
                        startedElapsedRealtimeMs = nowElapsed,
                        accumulatedElapsedBeforeRebootMs = rec.accumulatedElapsedBeforeRebootMs + deltaElapsed,
                        lastWallCheckpointMs = expectedWall,
                        tamperedThisBoot = isTampered
                    )
                    editor.putString(k, newRec.toJson())
                    mutated = true
                }
            } else {
                // Re-anchor across reboot through getRemainingMs
                val timerId = k.removePrefix(KEY_PREFIX)
                getRemainingMs(c, timerId)
            }
        }
        if (mutated) editor.apply()
        runCatching { AccessibilityPenaltyController.reconcile(c, nowElapsed) }
        Unit
    }

    fun onSystemTimeOrAutoTimeChanged(c: Context) = synchronized(lock) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowBootCount = currentBootCount(c)
        val nowWall = System.currentTimeMillis()
        val autoTimeOff = isAutoTimeDisabled(c)
        val p = prefs(c)
        val editor = p.edit()
        var mutated = false

        for ((k, raw) in p.all) {
            if (!k.startsWith(KEY_PREFIX)) continue
            val rec = TimerRecord.fromJson(raw as? String) ?: continue
            val sameBoot = (nowBootCount == rec.startedBootCount) && (nowElapsed >= rec.startedElapsedRealtimeMs)
            if (sameBoot) {
                val deltaElapsed = (nowElapsed - rec.startedElapsedRealtimeMs).coerceAtLeast(0L)
                val expectedWall = rec.lastWallCheckpointMs + deltaElapsed
                val discrepancy = abs(nowWall - expectedWall)
                if (autoTimeOff || discrepancy > 60_000L) {
                    editor.putBoolean(FLAG_AUTO_TIME_TAMPERED, true)
                    editor.putString(k, rec.copy(tamperedThisBoot = true).toJson())
                    mutated = true
                    if (BlockerStore.active(c)) {
                        runCatching { BlockerStore.incr(c, "tamper") }
                    }
                }
            }
        }
        if (mutated) editor.apply()
        // Never recalculate duration or end target from new system clock; only checkpoint monotonic progress
        checkpointAll(c, fromShutdown = true)
    }

    fun onBootCompleted(c: Context): Unit = synchronized(lock) {
        val keys = prefs(c).all.keys.filter { it.startsWith(KEY_PREFIX) }
        for (k in keys) {
            getRemainingMs(c, k.removePrefix(KEY_PREFIX))
        }
        runCatching { AccessibilityPenaltyController.reconcile(c) }
        Unit
    }

    fun clampAllToMax(c: Context, maxAllowedMs: Long) = synchronized(lock) {
        val p = prefs(c)
        val editor = p.edit()
        var mutated = false
        for ((k, raw) in p.all) {
            if (!k.startsWith(KEY_PREFIX)) continue
            val timerId = k.removePrefix(KEY_PREFIX)
            if (timerId == "focus_until" ||
                timerId == "study_until" ||
                timerId == "filtering_pause_10m" ||
                timerId == "adb_setup_window_15m" ||
                timerId.startsWith("adb_setup_window") ||
                timerId.startsWith("open_")
            ) continue
            val rec = TimerRecord.fromJson(raw as? String) ?: continue
            val rem = getRemainingMs(c, timerId)
            if (rem > maxAllowedMs) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val currentElapsed = rec.accumulatedElapsedBeforeRebootMs +
                    (nowElapsed - rec.startedElapsedRealtimeMs).coerceAtLeast(0L)
                val newDuration = currentElapsed + maxAllowedMs
                editor.putString(k, rec.copy(durationMs = newDuration).toJson())
                mutated = true
            }
        }
        if (mutated) editor.apply()
    }

    fun hasAnyActiveUnlockCountdown(c: Context): Boolean = synchronized(lock) {
        val keys = prefs(c).all.keys.filter { it.startsWith(KEY_PREFIX) }
        for (k in keys) {
            val timerId = k.removePrefix(KEY_PREFIX)
            if ((timerId.startsWith("pending_") || timerId == "restore_backup" || timerId.startsWith(APP_UNBLOCK_PREFIX)) && getRemainingMs(c, timerId) > 0L) {
                return true
            }
        }
        return false
    }

    private const val APP_UNBLOCK_PREFIX = "app_unblock_"

    fun startAppUnblockTimer(c: Context, packageName: String, durationMs: Long): Long {
        return startTimer(c, "$APP_UNBLOCK_PREFIX$packageName", durationMs)
    }

    fun cancelAppUnblockTimer(c: Context, packageName: String) {
        cancelTimer(c, "$APP_UNBLOCK_PREFIX$packageName")
    }

    fun getAppUnblockRemainingMs(c: Context, packageName: String): Long {
        return getRemainingMs(c, "$APP_UNBLOCK_PREFIX$packageName")
    }

    fun getPendingAppUnblocks(c: Context): Map<String, Long> = synchronized(lock) {
        val result = mutableMapOf<String, Long>()
        val keys = prefs(c).all.keys.filter { it.startsWith("$KEY_PREFIX$APP_UNBLOCK_PREFIX") }
        for (k in keys) {
            val pkg = k.removePrefix("$KEY_PREFIX$APP_UNBLOCK_PREFIX")
            val rem = getRemainingMs(c, "$APP_UNBLOCK_PREFIX$pkg")
            if (rem > 0L) {
                result[pkg] = rem
            }
        }
        return result
    }

    fun checkAndCompletePendingAppUnblocks(c: Context): List<String> = synchronized(lock) {
        val completed = mutableListOf<String>()
        val keys = prefs(c).all.keys.filter { it.startsWith("$KEY_PREFIX$APP_UNBLOCK_PREFIX") }
        for (k in keys) {
            val pkg = k.removePrefix("$KEY_PREFIX$APP_UNBLOCK_PREFIX")
            val rem = getRemainingMs(c, "$APP_UNBLOCK_PREFIX$pkg")
            if (rem <= 0L) {
                cancelTimer(c, "$APP_UNBLOCK_PREFIX$pkg")
                completed.add(pkg)
            }
        }
        return completed
    }
}

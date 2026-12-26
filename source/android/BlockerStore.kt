package com.blocker

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.app.UiModeManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.security.MessageDigest
import java.util.UUID
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Keywords this app used to ship. They are dropped from saved lists without the delay timer. */
private val RETIRED_KEYWORDS = setOf(
    "usb debugging",
    "wireless debugging",
    "wireless adb",
    "usb debug",
    "wireless debug",
    "oem unlocking",
    "oem unlock",
    "bare"
)

data class PasswordRuleCheck(
    val minLength: Boolean,
    val hasUpper: Boolean,
    val hasLower: Boolean,
    val hasDigit: Boolean,
    val hasSpecial: Boolean
) {
    val isValid: Boolean get() = minLength && hasUpper && hasLower && hasDigit && hasSpecial
    val score: Int get() = listOf(minLength, hasUpper, hasLower, hasDigit, hasSpecial).count { it }
}

/** One recurring daily focus window, e.g. "Bedtime" 22:00 to 06:00, with optional per-schedule unblocked apps. */
data class FocusSchedule(
    val id: String,
    val label: String,
    val startMin: Int,
    val endMin: Int,
    val enabled: Boolean,
    val allowedApps: Set<String> = emptySet(),
    val allowedPackages: Set<String> = allowedApps,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7) // 1=Mon .. 7=Sun (DayOfWeek.value)
) {
    fun isRunningAt(dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now()): Boolean {
        if (!enabled) return false
        val nowMinutes = dateTime.hour * 60 + dateTime.minute
        val todayDow = dateTime.dayOfWeek.value // 1 (Mon) .. 7 (Sun)
        val yesterdayDow = if (todayDow == 1) 7 else todayDow - 1

        val start = startMin.coerceIn(0, 1439)
        val end = endMin.coerceIn(0, 1439)

        return if (start == end) {
            false
        } else if (start < end) {
            // Case 1: Same-Day Schedule (e.g. 12:00 AM [0] to 06:00 AM [360], or 09:00 AM [540] to 05:00 PM [1020])
            (todayDow in daysOfWeek) && (nowMinutes in start until end)
        } else {
            // Case 2: Overnight Schedule crossing midnight (e.g. 11:00 PM [1380] to 06:00 AM [360])
            if (nowMinutes >= start) {
                todayDow in daysOfWeek
            } else if (nowMinutes < end) {
                yesterdayDow in daysOfWeek
            } else {
                false
            }
        }
    }

    fun getRemainingMillisNow(dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now()): Long {
        if (!isRunningAt(dateTime)) return 0L
        val nowMinutes = dateTime.hour * 60 + dateTime.minute
        val start = startMin.coerceIn(0, 1439)
        val end = endMin.coerceIn(0, 1439)

        val targetDateTime = if (start < end) {
            dateTime.toLocalDate().atTime(end / 60, end % 60, 0)
        } else {
            if (nowMinutes >= start) {
                dateTime.toLocalDate().plusDays(1).atTime(end / 60, end % 60, 0)
            } else {
                dateTime.toLocalDate().atTime(end / 60, end % 60, 0)
            }
        }
        val zone = java.time.ZoneId.systemDefault()
        val targetMs = targetDateTime.atZone(zone).toInstant().toEpochMilli()
        val nowMs = dateTime.atZone(zone).toInstant().toEpochMilli()
        return (targetMs - nowMs).coerceAtLeast(0L)
    }

    fun getNextStartMillis(dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now()): Long? {
        if (!enabled) return null
        val nowMinutes = dateTime.hour * 60 + dateTime.minute
        val start = startMin.coerceIn(0, 1439)

        for (dayOffset in 0..7) {
            val checkDate = dateTime.toLocalDate().plusDays(dayOffset.toLong())
            val checkDow = checkDate.dayOfWeek.value
            if (checkDow in daysOfWeek) {
                if (dayOffset == 0 && nowMinutes >= start) {
                    continue
                }
                val startDateTime = checkDate.atTime(start / 60, start % 60, 0)
                val zone = java.time.ZoneId.systemDefault()
                val targetMs = startDateTime.atZone(zone).toInstant().toEpochMilli()
                val nowMs = dateTime.atZone(zone).toInstant().toEpochMilli()
                return (targetMs - nowMs).coerceAtLeast(0L)
            }
        }
        return null
    }

    fun toJson(): JSONObject {
        val appArr = JSONArray()
        allowedPackages.forEach { appArr.put(it) }
        val daysArr = JSONArray()
        daysOfWeek.forEach { daysArr.put(it) }
        return JSONObject()
            .put("id", id).put("label", label).put("startMin", startMin).put("endMin", endMin).put("enabled", enabled)
            .put("allowedApps", appArr)
            .put("allowedPackages", appArr)
            .put("daysOfWeek", daysArr)
    }

    companion object {
        fun fromJson(o: JSONObject): FocusSchedule {
            val appSet = mutableSetOf<String>()
            val arr = o.optJSONArray("allowedPackages") ?: o.optJSONArray("allowedApps")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val a = arr.optString(i, "")
                    if (a.isNotEmpty()) appSet.add(a)
                }
            }
            val daysSet = mutableSetOf<Int>()
            val dArr = o.optJSONArray("daysOfWeek")
            if (dArr != null && dArr.length() > 0) {
                for (i in 0 until dArr.length()) {
                    daysSet.add(dArr.getInt(i))
                }
            } else {
                daysSet.addAll(listOf(1, 2, 3, 4, 5, 6, 7))
            }
            var sMin = o.getInt("startMin")
            val eMin = o.getInt("endMin")
            val lbl = o.optString("label", "Schedule")
            if (sMin == 720 && (lbl.contains("12", ignoreCase = true) || lbl.contains("midnight", ignoreCase = true) || lbl.contains("night", ignoreCase = true))) {
                sMin = 0
            }
            return FocusSchedule(
                id = o.getString("id"),
                label = lbl,
                startMin = sMin,
                endMin = eMin,
                enabled = o.optBoolean("enabled", true),
                allowedApps = appSet,
                allowedPackages = appSet,
                daysOfWeek = daysSet
            )
        }
    }
}

/** One manually adjustable daily prayer / Jumu'ah focus window for seasonal adjustments. */
data class PrayerSlot(
    val id: String,              // "FAJR", "DHUHR", "JUMUAH", "ASR", "MAGHRIB", "ISHA"
    val nameEn: String,
    val nameBn: String,
    val startHour24: Int,        // 0..23
    val startMinute: Int,        // 0..59
    val durationMinutes: Int,    // 10..90
    val isEnabled: Boolean = false,
    val autoDnd: Boolean = true
) {
    fun startTotalMinutes(): Int = startHour24.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)

    fun endTotalMinutes(): Int = (startTotalMinutes() + durationMinutes.coerceIn(10, 90)) % 1440

    fun isApplicableOnDate(date: java.time.LocalDate, hasEnabledJumuah: Boolean): Boolean {
        val isFri = date.dayOfWeek == java.time.DayOfWeek.FRIDAY
        return when (id) {
            "JUMUAH" -> isFri
            "DHUHR" -> !(isFri && hasEnabledJumuah)
            else -> true
        }
    }

    fun getActiveEndEpochMs(
        dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
        hasEnabledJumuah: Boolean = false
    ): Long? {
        if (!isEnabled) return null
        val zone = java.time.ZoneId.systemDefault()
        val nowMs = dateTime.atZone(zone).toInstant().toEpochMilli()
        val durMs = durationMinutes.coerceIn(10, 90) * 60_000L
        val h = startHour24.coerceIn(0, 23)
        val m = startMinute.coerceIn(0, 59)
        for (offset in -1L..0L) {
            val checkDate = dateTime.toLocalDate().plusDays(offset)
            if (!isApplicableOnDate(checkDate, hasEnabledJumuah)) continue
            val startEpoch = checkDate.atTime(h, m, 0).atZone(zone).toInstant().toEpochMilli()
            val endEpoch = startEpoch + durMs
            if (nowMs in startEpoch until endEpoch) {
                return endEpoch
            }
        }
        return null
    }

    fun isRunningAt(
        dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
        hasEnabledJumuah: Boolean = false
    ): Boolean = getActiveEndEpochMs(dateTime, hasEnabledJumuah) != null

    fun getRemainingMillisNow(
        dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
        hasEnabledJumuah: Boolean = false
    ): Long {
        val endEpoch = getActiveEndEpochMs(dateTime, hasEnabledJumuah) ?: return 0L
        val nowMs = dateTime.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        return (endEpoch - nowMs).coerceAtLeast(0L)
    }

    fun getNextStartMillis(
        dateTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
        hasEnabledJumuah: Boolean = false
    ): Long? {
        if (!isEnabled) return null
        val zone = java.time.ZoneId.systemDefault()
        val nowMs = dateTime.atZone(zone).toInstant().toEpochMilli()
        val h = startHour24.coerceIn(0, 23)
        val m = startMinute.coerceIn(0, 59)
        for (offset in 0L..7L) {
            val checkDate = dateTime.toLocalDate().plusDays(offset)
            if (!isApplicableOnDate(checkDate, hasEnabledJumuah)) continue
            val startEpoch = checkDate.atTime(h, m, 0).atZone(zone).toInstant().toEpochMilli()
            if (startEpoch > nowMs) {
                return startEpoch - nowMs
            }
        }
        return null
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("nameEn", nameEn)
        .put("nameBn", nameBn)
        .put("startHour24", startHour24.coerceIn(0, 23))
        .put("startMinute", startMinute.coerceIn(0, 59))
        .put("durationMinutes", durationMinutes.coerceIn(10, 90))
        .put("isEnabled", isEnabled)
        .put("autoDnd", autoDnd)

    companion object {
        fun defaultSlots(): List<PrayerSlot> = listOf(
            PrayerSlot("FAJR", "Fajr", "ফজর", 5, 0, 25, isEnabled = false, autoDnd = true),
            PrayerSlot("DHUHR", "Dhuhr", "যোহর", 12, 15, 25, isEnabled = false, autoDnd = true),
            PrayerSlot("JUMUAH", "Jumu'ah (Friday)", "জুমু'আহ (শুক্রবার)", 12, 45, 45, isEnabled = false, autoDnd = true),
            PrayerSlot("ASR", "Asr", "আসর", 15, 45, 20, isEnabled = false, autoDnd = true),
            PrayerSlot("MAGHRIB", "Maghrib", "মাগরিব", 17, 30, 20, isEnabled = false, autoDnd = true),
            PrayerSlot("ISHA", "Isha", "এশা", 19, 15, 25, isEnabled = false, autoDnd = true)
        )

        fun fromJson(o: JSONObject): PrayerSlot {
            val id = o.optString("id", "FAJR")
            val def = defaultSlots().find { it.id == id } ?: defaultSlots().first()
            return PrayerSlot(
                id = id,
                nameEn = o.optString("nameEn", def.nameEn),
                nameBn = o.optString("nameBn", def.nameBn),
                startHour24 = o.optInt("startHour24", def.startHour24).coerceIn(0, 23),
                startMinute = o.optInt("startMinute", def.startMinute).coerceIn(0, 59),
                durationMinutes = o.optInt("durationMinutes", def.durationMinutes).coerceIn(10, 90),
                isEnabled = o.optBoolean("isEnabled", false),
                autoDnd = o.optBoolean("autoDnd", true)
            )
        }
    }
}

/**
 * Tamper-resistant monotonic time provider.
 * Protects all delay timers, Pomodoro sessions, and daily schedules against
 * wall-clock manipulation (ADB date -s, SIM removal, rogue NTP, and manual clock changes).
 */
object SecureTime {
    private val lock = Any()
    @Volatile private var memAnchorElapsed = 0L
    @Volatile private var memAnchorWall = 0L
    @Volatile private var lastTamperIncrementTime = 0L

    fun now(c: Context): Long = synchronized(lock) {
        val currentElapsed = SystemClock.elapsedRealtime()
        val currentWall = System.currentTimeMillis()

        if (memAnchorElapsed == 0L || memAnchorWall == 0L) {
            val p = BlockerStore.prefs(c)
            memAnchorElapsed = p.getLong("sec_anchor_elapsed", 0L)
            memAnchorWall = p.getLong("sec_anchor_wall", 0L)

            if (memAnchorElapsed == 0L || memAnchorWall == 0L || currentElapsed < memAnchorElapsed) {
                memAnchorElapsed = currentElapsed
                memAnchorWall = currentWall
                p.edit()
                    .putLong("sec_anchor_elapsed", currentElapsed)
                    .putLong("sec_anchor_wall", currentWall)
                    .apply()
                return currentWall
            }
        }

        // Reboot detection: elapsedRealtime resets on device boot
        if (currentElapsed < memAnchorElapsed) {
            val wallDelta = currentWall - memAnchorWall
            val isAutoTime = runCatching {
                Settings.Global.getInt(c.contentResolver, Settings.Global.AUTO_TIME, 0) == 1
            }.getOrDefault(false)

            val maxAllowedOfflineJump = if (isAutoTime) 86_400_000L * 30 else 300_000L
            val creditedJump = if (wallDelta > 0) minOf(wallDelta, maxAllowedOfflineJump) else 0L

            val newAnchorWall = memAnchorWall + creditedJump
            memAnchorElapsed = currentElapsed
            memAnchorWall = newAnchorWall
            BlockerStore.prefs(c).edit()
                .putLong("sec_anchor_elapsed", currentElapsed)
                .putLong("sec_anchor_wall", newAnchorWall)
                .apply()
            return newAnchorWall
        }

        // Running device: elapsedRealtime is strictly monotonic hardware time
        val elapsedDelta = currentElapsed - memAnchorElapsed
        val expectedWall = memAnchorWall + elapsedDelta
        val wallDiscrepancy = currentWall - expectedWall

        // Normal clock synchronization / minor drift tolerance (up to 5 minutes)
        if (Math.abs(wallDiscrepancy) <= 300_000L) {
            // Keep anchor aligned periodically every 5 minutes
            if (elapsedDelta > 300_000L) {
                memAnchorElapsed = currentElapsed
                memAnchorWall = currentWall
                BlockerStore.prefs(c).edit()
                    .putLong("sec_anchor_elapsed", currentElapsed)
                    .putLong("sec_anchor_wall", currentWall)
                    .apply()
            }
            return currentWall
        }

        // Clock Tampering detected: jump > 5 minutes forward or rewind > 5 minutes backward
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastTamperIncrementTime > 60_000L) {
            lastTamperIncrementTime = nowElapsed
            if (BlockerStore.active(c)) {
                BlockerStore.incr(c, "tamper")
            }
        }

        // Continue monotonically from expected hardware time so timers are immune to clock jumps
        return expectedWall
    }
}

/** Shared state between the RN module, accessibility service and device admin receiver. */
enum class SiteLimitMutationResult {
    ADDED,
    INVALID_PATTERN,
    INVALID_MINUTES,
    DUPLICATE_OR_CONFLICT,
    LOCKED
}

enum class SiteLimitThresholdWarning {
    NONE,
    HALFWAY_50,
    WARNING_75
}

data class SiteUsageLimit(
    val pattern: String,
    val dailyLimitMinutes: Int,
    val usedSecondsToday: Long = 0L,
    val lastResetDate: String = "",
    val createdAt: Long = 0L,
    val pendingDeleteAtMillis: Long? = null,
    val halfwayNotifiedToday: Boolean = false,
    val seventyFiveNotifiedToday: Boolean = false
) {
    val limitSeconds: Long get() = dailyLimitMinutes.coerceAtLeast(1) * 60L
    val isBlockedToday: Boolean get() = usedSecondsToday >= limitSeconds
    val isPendingDelete: Boolean get() = pendingDeleteAtMillis != null && pendingDeleteAtMillis > 0L
}

object BlockerStore {
    val APP_VERSION: String get() = BuildConfig.VERSION_NAME
    val DISPLAY_VERSION: String get() = BuildConfig.VERSION_NAME
    val BUILD_NUMBER: Int get() = BuildConfig.VERSION_CODE
    const val NOTIFICATION_ID_BANKING_MODE = 1005
    const val DAY_MS = BuildPolicyConfig.RELEASE_UNLOCK_COOLDOWN_MS
    const val DEBUG_UNLOCK_DURATION_MS = BuildPolicyConfig.DEBUG_UNLOCK_COOLDOWN_MS
    const val GUARD_WINDOW_MS = 10 * 60_000L

    fun isTimerDebug(): Boolean = try {
        BuildConfig.DEBUG || BuildConfig.IS_DEBUG_TIMER
    } catch (_: Throwable) {
        false
    }

    fun resolveUnlockDelayDurationMs(c: Context? = null): Long =
        BuildPolicyConfig.unlockCooldownMs(isTimerDebug())

    fun prefs(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("blocker_store", Context.MODE_PRIVATE)

    private fun getHmacSecret(c: Context): ByteArray {
        val salt = "blocker_anti_tamper_${c.packageName}_salt_v2"
        return salt.toByteArray(Charsets.UTF_8)
    }

    fun computeIntegrityHmac(c: Context): String {
        val p = prefs(c)
        val sb = java.lang.StringBuilder()
        sb.append("active=").append(p.getBoolean("active", false)).append(";")
        sb.append("shield=").append(p.getBoolean("shield", true)).append(";")
        sb.append("prevent_power_off=").append(p.getBoolean("prevent_power_off", false)).append(";")
        sb.append("delay_days=").append(p.getInt("delay_days", 1)).append(";")
        sb.append("study_active=").append(p.getBoolean("study_active", false)).append(";")
        sb.append("focus_until=").append(p.getLong("focus_until", 0L)).append(";")
        sb.append("study_until=").append(p.getLong("study_until", 0L)).append(";")
        val all = p.all
        all.keys.filter { it.startsWith("open_") || it.startsWith("pending_") }
            .sorted()
            .forEach { k -> sb.append(k).append("=").append(all[k]).append(";") }

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(getHmacSecret(c), "HmacSHA256"))
        val sig = mac.doFinal(sb.toString().toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sig, Base64.NO_WRAP)
    }

    fun updateIntegrityHmac(c: Context) {
        prefs(c).edit().putString("state_integrity_hmac", computeIntegrityHmac(c)).apply()
    }

    @Volatile private var lastIntegrityCheck = 0L
    @Volatile private var cachedIntegrityValid = true

    fun verifyIntegrity(c: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastIntegrityCheck < 30_000L) {
            return cachedIntegrityValid
        }
        lastIntegrityCheck = now

        val p = prefs(c)
        val savedHmac = p.getString("state_integrity_hmac", null) ?: run {
            cachedIntegrityValid = true
            return true
        }
        val computed = computeIntegrityHmac(c)
        if (savedHmac != computed) {
            incr(c, "tamper")
            ProtectionStateCache.setProtectionActive(c, true)
            val editor = p.edit()
            editor.putBoolean("active", true)
            editor.putBoolean("shield", true)
            p.all.keys.filter { it.startsWith("open_") }.forEach { editor.remove(it) }
            editor.commit()
            updateIntegrityHmac(c)
            cachedIntegrityValid = false
            return false
        }
        cachedIntegrityValid = true
        return true
    }

    fun startMonotonicPendingTarget(c: Context, key: String, durationMs: Long): Long =
        MonotonicClockGuard.startTimer(c, key, durationMs)

    fun isTimerExpired(c: Context, key: String, legacyTargetMs: Long): Boolean {
        val maxSpan = if (isTimerDebug()) resolveUnlockDelayDurationMs(c) else DAY_MS * 2L
        if (legacyTargetMs <= 0L && !MonotonicClockGuard.hasTimer(c, key)) return false
        if (legacyTargetMs > 0L) MonotonicClockGuard.ensureTimerAnchored(c, key, legacyTargetMs, maxSpan)
        return MonotonicClockGuard.getRemainingMs(c, key) <= 0L
    }

    fun getTimerRemainingMs(
        c: Context,
        key: String,
        legacyTargetMs: Long,
        maxSpanMs: Long = if (isTimerDebug()) resolveUnlockDelayDurationMs(c) else DAY_MS * 2L
    ): Long {
        if (legacyTargetMs <= 0L && !MonotonicClockGuard.hasTimer(c, key)) return 0L
        if (legacyTargetMs > 0L) MonotonicClockGuard.ensureTimerAnchored(c, key, legacyTargetMs, maxSpanMs)
        return MonotonicClockGuard.getRemainingMs(c, key)
    }

    fun getProjectedPendingWallTarget(c: Context, key: String): Long {
        val legacy = prefs(c).getLong(key, 0L)
        if (legacy <= 0L && !MonotonicClockGuard.hasTimer(c, key)) return 0L
        val maxSpan = if (isTimerDebug()) resolveUnlockDelayDurationMs(c) else DAY_MS * 2L
        if (legacy > 0L) MonotonicClockGuard.ensureTimerAnchored(c, key, legacy, maxSpan)
        return MonotonicClockGuard.getProjectedTargetWallMs(c, key)
    }

    fun autoClampStuckTimers(c: Context) {
        if (!isTimerDebug()) return
        val maxAllowed = resolveUnlockDelayDurationMs(c)
        MonotonicClockGuard.clampAllToMax(c, maxAllowed)
        val p = prefs(c)
        val now = System.currentTimeMillis()
        var changed = false
        val editor = p.edit()
        val all = p.all
        for ((key, value) in all) {
            if (key.startsWith("pending_") || key.contains("unlock") || key.contains("cooldown")) {
                val target = (value as? Number)?.toLong() ?: continue
                if (target <= 0L) continue
                val remaining = target - now
                if (remaining > maxAllowed) {
                    editor.putLong(key, now + maxAllowed)
                    changed = true
                }
            }
        }
        if (changed) {
            editor.apply()
            updateIntegrityHmac(c)
        }
    }

    fun checkAndApplyExpiredDelayTimers(c: Context) {
        val now = System.currentTimeMillis()
        val p = prefs(c)
        var changed = false
        val editor = p.edit()

        val all = p.all
        for ((k, v) in all) {
            if (k == "pending_protection" || k == "pending_setting_focus_apps" || k.startsWith("pending_setting_sched_apps_")) {
                val target = (v as? Number)?.toLong() ?: continue
                if (target != 0L && isTimerExpired(c, k, target)) {
                    val baseKey = k.removePrefix("pending_")
                    editor.remove(k)
                    MonotonicClockGuard.cancelTimer(c, k)
                    val openTarget = MonotonicClockGuard.startTimer(c, "open_$baseKey", GUARD_WINDOW_MS)
                    editor.putLong("open_$baseKey", openTarget)
                    changed = true
                }
            } else if (k.startsWith("open_")) {
                val openUntil = (v as? Number)?.toLong() ?: continue
                if (openUntil != 0L && getTimerRemainingMs(c, k, openUntil, GUARD_WINDOW_MS) <= 0L) {
                    editor.remove(k)
                    MonotonicClockGuard.cancelTimer(c, k)
                    changed = true
                }
            }
        }

        if (changed) {
            editor.apply()
            updateIntegrityHmac(c)
        }
    }

    fun active(c: Context): Boolean {
        ProtectionStateCache.ensureLoaded(c)
        verifyIntegrity(c)
        checkAndApplyExpiredDelayTimers(c)
        return ProtectionStateCache.isProtectionActiveNow(c)
    }

    fun shield(c: Context): Boolean {
        verifyIntegrity(c)
        checkAndApplyExpiredDelayTimers(c)
        return prefs(c).getBoolean("shield", true)
    }

    fun isBankingMode(c: Context): Boolean = prefs(c).getBoolean("banking_mode_active", false)
    fun setBankingMode(c: Context, active: Boolean) =
        prefs(c).edit().putBoolean("banking_mode_active", active).apply()

    fun isAutoPauseBanking(c: Context): Boolean = prefs(c).getBoolean("auto_pause_banking", false)
    fun setAutoPauseBanking(c: Context, active: Boolean) =
        prefs(c).edit().putBoolean("auto_pause_banking", active).apply()

    fun preventPowerOff(c: Context): Boolean {
        verifyIntegrity(c)
        checkAndApplyExpiredDelayTimers(c)
        return prefs(c).getBoolean("prevent_power_off", false)
    }

    fun setPreventPowerOff(c: Context, enable: Boolean) {
        prefs(c).edit().putBoolean("prevent_power_off", enable).apply()
        updateIntegrityHmac(c)
    }

    fun powerOffCooldownUntil(c: Context): Long = prefs(c).getLong("pending_power_off_cooldown", 0L)
    fun setPowerOffCooldown(c: Context, target: Long) {
        val current = prefs(c).getLong("pending_power_off_cooldown", 0L)
        if (getTimerRemainingMs(c, "pending_power_off_cooldown", current) > 0L) return
        val dur = (target - SecureTime.now(c)).coerceAtLeast(1000L)
        val projected = MonotonicClockGuard.startTimer(c, "pending_power_off_cooldown", dur)
        prefs(c).edit().putLong("pending_power_off_cooldown", projected).apply()
        updateIntegrityHmac(c)
    }
    fun startPowerOffCooldown(c: Context, durationMs: Long) {
        val current = prefs(c).getLong("pending_power_off_cooldown", 0L)
        if (getTimerRemainingMs(c, "pending_power_off_cooldown", current) > 0L) return
        val projected = MonotonicClockGuard.startTimer(c, "pending_power_off_cooldown", durationMs)
        prefs(c).edit().putLong("pending_power_off_cooldown", projected).apply()
        updateIntegrityHmac(c)
    }
    fun cancelPowerOffCooldown(c: Context) {
        MonotonicClockGuard.cancelTimer(c, "pending_power_off_cooldown")
        prefs(c).edit().remove("pending_power_off_cooldown").apply()
        updateIntegrityHmac(c)
    }

    fun pendingFocusUnlockUntil(c: Context): Long = prefs(c).getLong("pending_focus_unlock", 0L)
    fun setPendingFocusUnlock(c: Context, target: Long) {
        val current = prefs(c).getLong("pending_focus_unlock", 0L)
        if (getTimerRemainingMs(c, "pending_focus_unlock", current) > 0L) return
        val dur = (target - SecureTime.now(c)).coerceAtLeast(1000L)
        val projected = MonotonicClockGuard.startTimer(c, "pending_focus_unlock", dur)
        prefs(c).edit().putLong("pending_focus_unlock", projected).apply()
        updateIntegrityHmac(c)
    }
    fun startPendingFocusUnlock(c: Context, durationMs: Long) {
        val current = prefs(c).getLong("pending_focus_unlock", 0L)
        if (getTimerRemainingMs(c, "pending_focus_unlock", current) > 0L) return
        val projected = MonotonicClockGuard.startTimer(c, "pending_focus_unlock", durationMs)
        prefs(c).edit().putLong("pending_focus_unlock", projected).commit()
        updateIntegrityHmac(c)
    }
    fun cancelPendingFocusUnlock(c: Context) {
        MonotonicClockGuard.cancelTimer(c, "pending_focus_unlock")
        prefs(c).edit().remove("pending_focus_unlock").commit()
        updateIntegrityHmac(c)
    }

    fun scheduleUnlockTarget(c: Context, id: String): Long = prefs(c).getLong("pending_sched_unlock_$id", 0L)
    fun setScheduleUnlockTarget(c: Context, id: String, target: Long, action: String = "delete") {
        val key = "pending_sched_unlock_$id"
        val current = prefs(c).getLong(key, 0L)
        if (getTimerRemainingMs(c, key, current) > 0L) return
        val dur = (target - SecureTime.now(c)).coerceAtLeast(1000L)
        val projected = MonotonicClockGuard.startTimer(c, key, dur)
        prefs(c).edit()
            .putLong(key, projected)
            .putString("pending_sched_action_$id", action)
            .apply()
        updateIntegrityHmac(c)
    }
    fun startScheduleUnlock(c: Context, id: String, durationMs: Long, action: String = "delete") {
        val key = "pending_sched_unlock_$id"
        val current = prefs(c).getLong(key, 0L)
        if (getTimerRemainingMs(c, key, current) > 0L) return
        val projected = MonotonicClockGuard.startTimer(c, key, durationMs)
        prefs(c).edit()
            .putLong(key, projected)
            .putString("pending_sched_action_$id", action)
            .apply()
        updateIntegrityHmac(c)
    }
    fun cancelScheduleUnlock(c: Context, id: String) {
        MonotonicClockGuard.cancelTimer(c, "pending_sched_unlock_$id")
        prefs(c).edit()
            .remove("pending_sched_unlock_$id")
            .remove("pending_sched_action_$id")
            .apply()
        updateIntegrityHmac(c)
    }

    fun settingUnlockTarget(c: Context, key: String): Long =
        prefs(c).getLong("pending_setting_$key", 0L)

    fun setSettingUnlockTarget(c: Context, key: String, target: Long) {
        val pKey = "pending_setting_$key"
        val current = prefs(c).getLong(pKey, 0L)
        if (getTimerRemainingMs(c, pKey, current) > 0L) return
        val dur = (target - System.currentTimeMillis()).coerceAtLeast(1000L)
        val projected = MonotonicClockGuard.startTimer(c, pKey, dur)
        prefs(c).edit().putLong(pKey, projected).apply()
        updateIntegrityHmac(c)
    }

    fun startSettingUnlock(c: Context, key: String, durationMs: Long) {
        val pKey = "pending_setting_$key"
        val current = prefs(c).getLong(pKey, 0L)
        if (getTimerRemainingMs(c, pKey, current) > 0L) return
        val projected = MonotonicClockGuard.startTimer(c, pKey, durationMs)
        prefs(c).edit().putLong(pKey, projected).apply()
        updateIntegrityHmac(c)
    }

    fun cancelSettingUnlockTarget(c: Context, key: String) {
        MonotonicClockGuard.cancelTimer(c, "pending_setting_$key")
        prefs(c).edit().remove("pending_setting_$key").apply()
        updateIntegrityHmac(c)
    }

    fun isSettingGuardOpen(c: Context, key: String): Boolean {
        val openUntil = prefs(c).getLong("open_setting_$key", 0L)
        return getTimerRemainingMs(c, "open_setting_$key", openUntil, GUARD_WINDOW_MS) > 0L
    }

    fun openSettingGuardWindow(c: Context, key: String) {
        MonotonicClockGuard.cancelTimer(c, "pending_setting_$key")
        val projected = MonotonicClockGuard.startTimer(c, "open_setting_$key", GUARD_WINDOW_MS)
        prefs(c).edit()
            .remove("pending_setting_$key")
            .putLong("open_setting_$key", projected)
            .apply()
        updateIntegrityHmac(c)
    }

    fun popupLanguage(c: Context): String = prefs(c).getString("popup_language", "en") ?: "en"

    fun setPopupLanguage(c: Context, lang: String) {
        prefs(c).edit().putString("popup_language", if (lang == "bn") "bn" else "en").apply()
    }

    const val POPUP_MODE_ISLAMIC = "islamic"
    const val POPUP_MODE_CUSTOM = "custom"
    const val DEFAULT_POPUP_DURATION_SECONDS = 5
    const val MIN_POPUP_DURATION_SECONDS = 2
    const val MAX_POPUP_DURATION_SECONDS = 30
    const val MAX_CUSTOM_POPUP_MESSAGE_LEN = 200
    const val MAX_CUSTOM_POPUP_HEADING_LEN = 60

    fun popupMessageMode(c: Context): String {
        val raw = prefs(c).getString("popup_message_mode", POPUP_MODE_ISLAMIC)
        return if (raw == POPUP_MODE_CUSTOM) POPUP_MODE_CUSTOM else POPUP_MODE_ISLAMIC
    }

    fun setPopupMessageMode(c: Context, mode: String) {
        val norm = if (mode == POPUP_MODE_CUSTOM) POPUP_MODE_CUSTOM else POPUP_MODE_ISLAMIC
        prefs(c).edit().putString("popup_message_mode", norm).apply()
    }

    fun customPopupHeading(c: Context): String =
        (prefs(c).getString("custom_popup_heading", "") ?: "").trim().take(MAX_CUSTOM_POPUP_HEADING_LEN)

    fun setCustomPopupHeading(c: Context, heading: String) {
        val clean = heading.trim().take(MAX_CUSTOM_POPUP_HEADING_LEN)
        prefs(c).edit().putString("custom_popup_heading", clean).apply()
    }

    fun customPopupMessage(c: Context): String =
        (prefs(c).getString("custom_popup_message", "") ?: "").trim().take(MAX_CUSTOM_POPUP_MESSAGE_LEN)

    fun setCustomPopupMessage(c: Context, msg: String) {
        val clean = msg.trim().take(MAX_CUSTOM_POPUP_MESSAGE_LEN)
        prefs(c).edit().putString("custom_popup_message", clean).apply()
    }

    fun popupDurationSeconds(c: Context): Int =
        prefs(c).getInt("popup_duration_seconds", DEFAULT_POPUP_DURATION_SECONDS)
            .coerceIn(MIN_POPUP_DURATION_SECONDS, MAX_POPUP_DURATION_SECONDS)

    fun setPopupDurationSeconds(c: Context, seconds: Int) {
        prefs(c).edit().putInt(
            "popup_duration_seconds",
            seconds.coerceIn(MIN_POPUP_DURATION_SECONDS, MAX_POPUP_DURATION_SECONDS)
        ).apply()
    }

    fun delayDays(c: Context): Int = 1
    // Strict 5-second cooldown in debug builds, strict 24-hour waiting period in production
    fun delayMs(c: Context): Long = resolveUnlockDelayDurationMs(c)

    fun ensureDeferredProtectionMigration(c: Context) {
        ProtectionStateCache.ensureLoaded(c)
    }

    fun hasCompletedPermissions(c: Context): Boolean =
        ProtectionStateCache.hasCompletedPermissionsNow(c)

    fun setCompletedPermissions(c: Context, completed: Boolean) {
        ProtectionStateCache.setHasCompletedPermissions(c, completed)
    }

    fun isOnboardingCompleted(c: Context): Boolean = hasCompletedPermissions(c)

    fun setOnboardingCompleted(c: Context, completed: Boolean) {
        setCompletedPermissions(c, completed)
    }

    fun isInitialSetupActivated(c: Context): Boolean =
        ProtectionStateCache.isProtectionActiveNow(c)

    fun setInitialSetupActivated(c: Context, activated: Boolean) {
        ProtectionStateCache.setProtectionActive(c, activated)
    }

    // --- Parental Security & App Lock ---
    fun validatePasswordStrength(pass: String): PasswordRuleCheck = PasswordRuleCheck(
        minLength = pass.length >= 8,
        hasUpper = pass.any { it.isUpperCase() },
        hasLower = pass.any { it.isLowerCase() },
        hasDigit = pass.any { it.isDigit() },
        hasSpecial = pass.any { !it.isLetterOrDigit() }
    )

    fun isParentLockEnabled(c: Context): Boolean = prefs(c).getBoolean("parent_lock_enabled", false)

    fun setParentLockEnabled(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("parent_lock_enabled", enabled).apply()
        updateIntegrityHmac(c)
    }

    fun hasParentPassword(c: Context): Boolean = !prefs(c).getString("parent_lock_hash", "").isNullOrEmpty()

    fun setParentPassword(c: Context, rawPass: String) {
        val salt = UUID.randomUUID().toString()
        val hash = sha256("$salt:$rawPass")
        prefs(c).edit()
            .putString("parent_lock_salt", salt)
            .putString("parent_lock_hash", hash)
            .putBoolean("parent_lock_enabled", true)
            .apply()
        updateIntegrityHmac(c)
    }

    fun verifyParentPassword(c: Context, rawPass: String): Boolean {
        val salt = prefs(c).getString("parent_lock_salt", "") ?: ""
        val storedHash = prefs(c).getString("parent_lock_hash", "") ?: ""
        if (salt.isEmpty() || storedHash.isEmpty()) return false
        val hash = sha256("$salt:$rawPass")
        return hash == storedHash
    }

    private fun sha256(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
    fun set(c: Context, key: String): Set<String> {
        val raw = prefs(c).getStringSet(key, emptySet())?.toSet() ?: emptySet()
        return if (key == "keywords") {
            raw.filterNot { it.trim().lowercase(java.util.Locale.ROOT) in RETIRED_KEYWORDS }.toSet()
        } else {
            raw
        }
    }
    fun putSet(c: Context, key: String, v: Set<String>) {
        val cleaned = if (key == "keywords") {
            v.filterNot { it.trim().lowercase(java.util.Locale.ROOT) in RETIRED_KEYWORDS }.toSet()
        } else {
            v
        }
        prefs(c).edit().putStringSet(key, cleaned).apply()
        if (key == "domains" || key == "keywords") {
            syncBinaryBlocklist(c)
        }
    }

    fun syncBinaryBlocklist(c: Context) {
        Executors.newSingleThreadExecutor().execute {
            try {
                val binFile = File(c.filesDir, "blocklist.bin")
                val d = set(c, "domains").toTypedArray()
                val k = (set(c, "keywords") - RETIRED_KEYWORDS).toTypedArray()
                if (d.isNotEmpty() || k.isNotEmpty()) {
                    if (NativeBlockerBridge.compileBinary(d, k, binFile.absolutePath)) {
                        NativeBlockerBridge.load(binFile)
                    }
                } else {
                    if (binFile.exists()) runCatching { binFile.delete() }
                    NativeBlockerBridge.unload()
                }
            } catch (_: Throwable) {}
        }
    }

    /** Apps blocked out of the box. Mirrored by DEFAULT_BLOCKED_APPS in ProtectionManager.ts. */
    val DEFAULT_BLOCKED_APPS = setOf("com.streamdev.aiostreamer", "org.xbmc.kodi")

    private const val ASSET_BLOCKLIST_VERSION = 147

    /** Adds the default blocks exactly once, so a later (delayed) unblock is not undone. Safe to call repeatedly. */
    fun seedDefaultApps(c: Context) {
        val p = prefs(c)
        if (p.getBoolean("default_apps_seeded_v1", false)) return
        p.edit().putStringSet("apps", set(c, "apps") + DEFAULT_BLOCKED_APPS).putBoolean("default_apps_seeded_v1", true).apply()
    }

    /** Removes any legacy unencrypted asset blocklist binary on upgrade while preserving custom rules. */
    fun seedDefaultKeywordsMigration(c: Context) {
        val p = prefs(c)
        if (p.getInt("asset_blocklist_ver", 0) < ASSET_BLOCKLIST_VERSION) {
            if (set(c, "domains").isEmpty() && set(c, "keywords").isEmpty()) {
                runCatching { File(c.filesDir, "blocklist.bin").delete() }
                runCatching { NativeBlockerBridge.unload() }
            }
            p.edit().putInt("asset_blocklist_ver", ASSET_BLOCKLIST_VERSION).apply()
        }
    }

    val DEFAULT_FOCUS_APPS = setOf("com.whatsapp", "com.facebook.orca", "com.google.android.apps.translate")
    fun focusApps(c: Context): Set<String> =
        (prefs(c).getStringSet("focus_apps", DEFAULT_FOCUS_APPS)?.toSet() ?: DEFAULT_FOCUS_APPS)
            .filterNotTo(LinkedHashSet()) { SystemExemptions.isFocusLockedSettingsPackagePure(it) }

    // ---- Focus mode: a one-off countdown (focus_end_time_millis / focus_until) plus any number of named daily schedules ----
    const val KEY_FOCUS_END_TIME_MILLIS = "focus_end_time_millis"

    fun normalizeEpochMillis(raw: Long): Long {
        if (raw <= 0L) return 0L
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    fun computeRemainingMs(focusEndTimeMillis: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val normEnd = normalizeEpochMillis(focusEndTimeMillis)
        if (normEnd <= 0L) return 0L
        return (normEnd - nowMs).coerceAtLeast(0L)
    }

    fun focusEndTimeMillis(c: Context): Long {
        val p = prefs(c)
        val raw = p.getLong(KEY_FOCUS_END_TIME_MILLIS, 0L)
        if (raw > 0L) return normalizeEpochMillis(raw)
        return normalizeEpochMillis(p.getLong("focus_until", 0L))
    }

    fun focusUntil(c: Context) = focusEndTimeMillis(c)

    fun schedules(c: Context): List<FocusSchedule> = runCatching {
        val arr = JSONArray(prefs(c).getString("schedules_json", "[]"))
        (0 until arr.length()).map { FocusSchedule.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun putSchedules(c: Context, list: List<FocusSchedule>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(c).edit().putString("schedules_json", arr.toString()).apply()
    }

    fun minuteOfDay(c: Context? = null): Int {
        val cal = Calendar.getInstance()
        if (c != null) {
            cal.timeInMillis = SecureTime.now(c)
        }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    private fun inWindow(start: Int, end: Int, now: Int): Boolean =
        if (start == end) false else if (start < end) now in start until end else now >= start || now < end

    fun scheduleIsActiveNow(s: FocusSchedule, c: Context? = null): Boolean =
        s.isRunningAt() && (c == null || !FocusStopController.isScheduleSkippedNow(c, s.id))
    fun anyScheduleActiveNow(c: Context) = schedules(c).any { scheduleIsActiveNow(it, c) }

    // ---- Prayer Time (Salah) Focus Mode: 5 daily prayers + Friday Jumu'ah override ----
    fun prayerSlots(c: Context): List<PrayerSlot> = runCatching {
        val raw = prefs(c).getString("prayer_slots_json", null)
        val defaults = PrayerSlot.defaultSlots()
        if (raw.isNullOrBlank()) return defaults
        val arr = JSONArray(raw)
        val parsed = (0 until arr.length()).map { PrayerSlot.fromJson(arr.getJSONObject(it)) }
            .associateBy { it.id }
        defaults.map { def -> parsed[def.id] ?: def }
    }.getOrDefault(PrayerSlot.defaultSlots())

    fun putPrayerSlots(c: Context, list: List<PrayerSlot>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(c).edit().putString("prayer_slots_json", arr.toString()).apply()
    }

    fun hasEnabledJumuah(slots: List<PrayerSlot>): Boolean =
        slots.any { it.id == "JUMUAH" && it.isEnabled }

    fun activePrayerSlot(c: Context): PrayerSlot? {
        val slots = prayerSlots(c)
        val jumuahEnabled = hasEnabledJumuah(slots)
        val nowDt = java.time.LocalDateTime.now()
        return slots.firstOrNull { it.isRunningAt(nowDt, jumuahEnabled) }
    }

    fun anyPrayerActiveNow(c: Context): Boolean = activePrayerSlot(c) != null

    fun prayerRemainingMs(c: Context): Long = runCatching {
        val slots = prayerSlots(c)
        val jumuahEnabled = hasEnabledJumuah(slots)
        val nowDt = java.time.LocalDateTime.now()
        slots.filter { it.isRunningAt(nowDt, jumuahEnabled) }
            .maxOfOrNull { it.getRemainingMillisNow(nowDt, jumuahEnabled) } ?: 0L
    }.getOrDefault(0L)

    fun pendingPrayerUnlockUntil(c: Context, slotId: String): Long =
        prefs(c).getLong("pending_prayer_unlock_$slotId", 0L)

    fun setPendingPrayerUnlock(c: Context, slotId: String, target: Long) {
        val key = "pending_prayer_unlock_$slotId"
        val current = prefs(c).getLong(key, 0L)
        if (getTimerRemainingMs(c, key, current) > 0L) return
        val dur = (target - SecureTime.now(c)).coerceAtLeast(1000L)
        val projected = MonotonicClockGuard.startTimer(c, key, dur)
        prefs(c).edit().putLong(key, projected).apply()
        updateIntegrityHmac(c)
    }

    fun startPendingPrayerUnlock(c: Context, slotId: String, durationMs: Long) {
        val key = "pending_prayer_unlock_$slotId"
        val current = prefs(c).getLong(key, 0L)
        if (getTimerRemainingMs(c, key, current) > 0L) return
        val projected = MonotonicClockGuard.startTimer(c, key, durationMs)
        prefs(c).edit().putLong(key, projected).apply()
        updateIntegrityHmac(c)
    }

    fun cancelPendingPrayerUnlock(c: Context, slotId: String) {
        MonotonicClockGuard.cancelTimer(c, "pending_prayer_unlock_$slotId")
        prefs(c).edit().remove("pending_prayer_unlock_$slotId").apply()
        updateIntegrityHmac(c)
    }

    private val prayerDndLock = Any()

    fun syncPrayerAutoDnd(c: Context) = synchronized(prayerDndLock) {
        val p = prefs(c)
        val studyOn = p.getBoolean("study_active", false)
        if (studyOn) {
            if (p.getBoolean("prayer_dnd_applied", false)) {
                p.edit()
                    .remove("prayer_dnd_applied")
                    .remove("prayer_prev_interruption_filter")
                    .apply()
            }
            return
        }
        val activeSlot = activePrayerSlot(c)
        val shouldApplyDnd = activeSlot != null && activeSlot.autoDnd
        val alreadyApplied = p.getBoolean("prayer_dnd_applied", false)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return

        if (shouldApplyDnd && !alreadyApplied) {
            if (nm.isNotificationPolicyAccessGranted) {
                p.edit()
                    .putInt("prayer_prev_interruption_filter", nm.currentInterruptionFilter)
                    .putBoolean("prayer_dnd_applied", true)
                    .apply()
                runCatching {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
                }
            }
        } else if (!shouldApplyDnd && alreadyApplied) {
            if (nm.isNotificationPolicyAccessGranted) {
                val prev = p.getInt("prayer_prev_interruption_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
                runCatching { nm.setInterruptionFilter(prev) }
            }
            p.edit()
                .remove("prayer_dnd_applied")
                .remove("prayer_prev_interruption_filter")
                .apply()
        }
    }

    fun startQuickFocusTimer(c: Context, durationMs: Long): Long {
        FocusStopController.reconcileIfExpired(c)
        if (focusActive(c) || focusRemainingMs(c) > 0L) {
            return focusUntil(c)
        }
        val endTimeMillis = System.currentTimeMillis() + durationMs.coerceAtLeast(0L)
        MonotonicClockGuard.startTimer(c, "focus_until", durationMs)
        prefs(c).edit()
            .putLong(KEY_FOCUS_END_TIME_MILLIS, endTimeMillis)
            .putLong("focus_until", endTimeMillis)
            .commit()
        DirectBootState.updateFocusEndTimeMillis(c, endTimeMillis)
        updateIntegrityHmac(c)
        return endTimeMillis
    }

    fun clearQuickFocusTimer(c: Context) {
        MonotonicClockGuard.cancelTimer(c, "focus_until")
        prefs(c).edit()
            .putLong(KEY_FOCUS_END_TIME_MILLIS, 0L)
            .putLong("focus_until", 0L)
            .commit()
        DirectBootState.updateFocusEndTimeMillis(c, 0L)
        updateIntegrityHmac(c)
    }

    fun isBatteryWarningDismissed(c: Context): Boolean =
        prefs(c).getBoolean("battery_autostart_warning_dismissed", false)

    fun setBatteryWarningDismissed(c: Context, dismissed: Boolean) {
        prefs(c).edit().putBoolean("battery_autostart_warning_dismissed", dismissed).apply()
    }

    fun isAutostartConfigured(c: Context): Boolean =
        prefs(c).getBoolean("oem_autostart_configured", false)

    fun setAutostartConfigured(c: Context, configured: Boolean) {
        prefs(c).edit().putBoolean("oem_autostart_configured", configured).apply()
    }

    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val THEME_SYSTEM = "system"

    fun appThemeMode(c: Context): String {
        val raw = prefs(c).getString("app_theme_mode", THEME_SYSTEM) ?: THEME_SYSTEM
        return when (raw) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> raw
            else -> THEME_SYSTEM
        }
    }

    fun setAppThemeMode(c: Context, mode: String) {
        val norm = when (mode) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> mode
            else -> THEME_SYSTEM
        }
        prefs(c).edit().putString("app_theme_mode", norm).apply()
        applyNightMode(c, norm)
    }

    fun applyNightMode(c: Context, mode: String = appThemeMode(c)) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val ui = c.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
                ui?.setApplicationNightMode(
                    when (mode) {
                        THEME_LIGHT -> UiModeManager.MODE_NIGHT_NO
                        THEME_DARK -> UiModeManager.MODE_NIGHT_YES
                        else -> UiModeManager.MODE_NIGHT_AUTO
                    }
                )
            }
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                when (mode) {
                    THEME_LIGHT -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                    THEME_DARK -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                    else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            )
        }
    }

    fun getAuthoritativeFocusEndTimeMillis(c: Context, nowMs: Long = System.currentTimeMillis()): Long {
        FocusStopController.reconcileIfExpired(c)
        val manualEnd = focusEndTimeMillis(c)
        val manualRem = computeRemainingMs(manualEnd, nowMs)
        val schedRem = schedules(c)
            .filter { scheduleIsActiveNow(it, c) }
            .map { it.getRemainingMillisNow() }
            .maxOrNull() ?: 0L
        val prayerRem = prayerRemainingMs(c)
        val penaltyRem = AccessibilityPenaltyController.getPenaltyFocusRemainingMs(c)
        val maxRem = maxOf(manualRem, schedRem, prayerRem, penaltyRem)
        if (maxRem <= 0L) return 0L
        return if (manualRem == maxRem && manualEnd > nowMs) manualEnd else nowMs + maxRem
    }

    fun focusActive(c: Context): Boolean {
        FocusStopController.reconcileIfExpired(c)
        val manualActive = computeRemainingMs(focusEndTimeMillis(c)) > 0L
        val schedActive = anyScheduleActiveNow(c)
        val prayerActive = anyPrayerActiveNow(c)
        return manualActive || schedActive || prayerActive
    }

    fun focusRemainingMs(c: Context): Long = runCatching {
        FocusStopController.reconcileIfExpired(c)
        val untilMs = computeRemainingMs(focusEndTimeMillis(c))
        val schedMs = schedules(c)
            .filter { scheduleIsActiveNow(it, c) }
            .map { it.getRemainingMillisNow() }
            .maxOrNull() ?: 0L
        val prayerMs = prayerRemainingMs(c)
        maxOf(untilMs, schedMs, prayerMs)
    }.getOrDefault(0L)

    /** Returns the union of allowed apps configured for all schedules currently active. */
    fun scheduleAllowedApps(c: Context): Set<String> {
        val active = schedules(c).filter { scheduleIsActiveNow(it, c) }
        val set = mutableSetOf<String>()
        for (s in active) {
            set.addAll(s.allowedPackages)
        }
        return set
    }

    fun pendingUntil(c: Context, key: String) = prefs(c).getLong("pending_$key", 0L)
    fun guardOpen(c: Context, key: String): Boolean {
        val openUntil = prefs(c).getLong("open_$key", 0L)
        return getTimerRemainingMs(c, "open_$key", openUntil, GUARD_WINDOW_MS) > 0L
    }
    fun consumeGuard(c: Context, key: String) {
        MonotonicClockGuard.cancelTimer(c, "open_$key")
        prefs(c).edit().remove("open_$key").apply()
        updateIntegrityHmac(c)
    }

    // ---- Study Mode (Aggressive Pomodoro Phone Lockout) ----
    fun studyActive(c: Context): Boolean {
        advanceStudyState(c)
        return prefs(c).getBoolean("study_active", false)
    }

    fun studyUntil(c: Context): Long {
        advanceStudyState(c)
        return prefs(c).getLong("study_until", 0L)
    }

    fun studyRemainingMs(c: Context): Long {
        advanceStudyState(c)
        val p = prefs(c)
        if (!p.getBoolean("study_active", false)) return 0L
        val until = p.getLong("study_until", 0L)
        return getTimerRemainingMs(c, "study_until", until, DAY_MS)
    }

    fun studyTotalRounds(c: Context): Int = prefs(c).getInt("study_total_rounds", 4)

    fun studyCurrentRound(c: Context): Int {
        advanceStudyState(c)
        return prefs(c).getInt("study_current_round", 1)
    }

    fun studyIsBreak(c: Context): Boolean {
        advanceStudyState(c)
        return prefs(c).getBoolean("study_is_break", false)
    }

    fun studyFocusMinutes(c: Context): Int = prefs(c).getInt("study_focus_minutes", 25)
    fun studyBreakMinutes(c: Context): Int = prefs(c).getInt("study_break_minutes", 5)

    fun startStudy(c: Context, focusMinutes: Int, breakMinutes: Int, totalRounds: Int) {
        StudyModeEmergencyState.resetOnStudyStart()
        val fm = focusMinutes.coerceIn(1, 180)
        val bm = breakMinutes.coerceIn(0, 60)
        val rounds = totalRounds.coerceIn(1, 12)
        val now = SecureTime.now(c)
        val projected = MonotonicClockGuard.startTimer(c, "study_until", fm * 60_000L)
        prefs(c).edit()
            .putBoolean("study_active", true)
            .putInt("study_focus_minutes", fm)
            .putInt("study_break_minutes", bm)
            .putInt("study_total_rounds", rounds)
            .putInt("study_current_round", 1)
            .putBoolean("study_is_break", false)
            .putLong("study_started_at", now)
            .putLong("study_until", projected)
            .apply()
        updateIntegrityHmac(c)
        muteNotifications(c)
        disableWifi(c)
    }

    fun endStudySession(c: Context) {
        StudyModeEmergencyState.resetOnStudyEnd()
        MonotonicClockGuard.cancelTimer(c, "study_until")
        prefs(c).edit()
            .putBoolean("study_active", false)
            .putLong("study_until", 0L)
            .putBoolean("study_is_break", false)
            .remove("study_started_at")
            .apply()
        updateIntegrityHmac(c)
        restoreNotifications(c)
        restoreWifi(c)
    }

    fun skipStudyBreak(c: Context) {
        val p = prefs(c)
        if (!p.getBoolean("study_active", false) || !p.getBoolean("study_is_break", false)) return
        val totalRounds = p.getInt("study_total_rounds", 4)
        val currentRound = p.getInt("study_current_round", 1)
        val focusMin = p.getInt("study_focus_minutes", 25)
        val nextRound = currentRound + 1
        if (nextRound <= totalRounds) {
            val projected = MonotonicClockGuard.startTimer(c, "study_until", focusMin * 60_000L)
            p.edit()
                .putBoolean("study_is_break", false)
                .putInt("study_current_round", nextRound)
                .putLong("study_until", projected)
                .apply()
            updateIntegrityHmac(c)
        } else {
            endStudySession(c)
        }
    }

    @Synchronized
    fun advanceStudyState(c: Context) {
        val p = prefs(c)
        if (!p.getBoolean("study_active", false)) return
        val until = p.getLong("study_until", 0L)
        if (until > 0L && getTimerRemainingMs(c, "study_until", until, DAY_MS) > 0L) return

        val totalRounds = p.getInt("study_total_rounds", 4)
        val currentRound = p.getInt("study_current_round", 1)
        val isBreak = p.getBoolean("study_is_break", false)
        val focusMin = p.getInt("study_focus_minutes", 25)
        val breakMin = p.getInt("study_break_minutes", 5)

        if (!isBreak) {
            if (currentRound < totalRounds && breakMin > 0) {
                val projected = MonotonicClockGuard.startTimer(c, "study_until", breakMin * 60_000L)
                p.edit()
                    .putBoolean("study_is_break", true)
                    .putLong("study_until", projected)
                    .apply()
                updateIntegrityHmac(c)
            } else {
                endStudySession(c)
            }
        } else {
            val nextRound = currentRound + 1
            if (nextRound <= totalRounds) {
                val projected = MonotonicClockGuard.startTimer(c, "study_until", focusMin * 60_000L)
                p.edit()
                    .putBoolean("study_is_break", false)
                    .putInt("study_current_round", nextRound)
                    .putLong("study_until", projected)
                    .apply()
                updateIntegrityHmac(c)
            } else {
                endStudySession(c)
            }
        }
    }

    fun muteNotifications(c: Context) {
        val p = prefs(c)
        val am = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            if (!p.contains("study_prev_vol_ring")) {
                p.edit()
                    .putInt("study_prev_vol_ring", am.getStreamVolume(AudioManager.STREAM_RING))
                    .putInt("study_prev_vol_notif", am.getStreamVolume(AudioManager.STREAM_NOTIFICATION))
                    .putInt("study_prev_vol_music", am.getStreamVolume(AudioManager.STREAM_MUSIC))
                    .putInt("study_prev_vol_sys", am.getStreamVolume(AudioManager.STREAM_SYSTEM))
                    .apply()
            }
            runCatching { am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0) }
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
            runCatching { am.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, 0) }
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0) }
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0) }
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0) }
        }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (nm.isNotificationPolicyAccessGranted) {
                if (!p.contains("study_prev_interruption_filter")) {
                    p.edit().putInt("study_prev_interruption_filter", nm.currentInterruptionFilter).apply()
                }
                runCatching {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
                }
            }
        }
        if (am != null) {
            runCatching {
                if (!p.contains("study_prev_ringer_mode")) {
                    p.edit().putInt("study_prev_ringer_mode", am.ringerMode).apply()
                }
                am.ringerMode = AudioManager.RINGER_MODE_SILENT
            }
        }
    }

    fun restoreNotifications(c: Context) {
        val p = prefs(c)
        val am = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            if (p.contains("study_prev_vol_notif")) {
                val vRing = p.getInt("study_prev_vol_ring", 5)
                val vNotif = p.getInt("study_prev_vol_notif", 5)
                val vMusic = p.getInt("study_prev_vol_music", 5)
                val vSys = p.getInt("study_prev_vol_sys", 5)
                runCatching { am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0) }
                runCatching { am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_UNMUTE, 0) }
                runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
                runCatching { am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0) }
                runCatching { am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, vNotif, 0) }
                runCatching { am.setStreamVolume(AudioManager.STREAM_RING, vRing, 0) }
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, vMusic, 0) }
                runCatching { am.setStreamVolume(AudioManager.STREAM_SYSTEM, vSys, 0) }
                p.edit()
                    .remove("study_prev_vol_ring")
                    .remove("study_prev_vol_notif")
                    .remove("study_prev_vol_music")
                    .remove("study_prev_vol_sys")
                    .apply()
            }
            if (p.contains("study_prev_ringer_mode")) {
                val prev = p.getInt("study_prev_ringer_mode", AudioManager.RINGER_MODE_NORMAL)
                runCatching { am.ringerMode = prev }
                p.edit().remove("study_prev_ringer_mode").apply()
            }
        }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && p.contains("study_prev_interruption_filter")) {
            if (nm.isNotificationPolicyAccessGranted) {
                val prev = p.getInt("study_prev_interruption_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
                runCatching { nm.setInterruptionFilter(prev) }
            }
            p.edit().remove("study_prev_interruption_filter").apply()
        }
    }

    fun disableWifi(c: Context) {
        val p = prefs(c)
        runCatching {
            val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                @Suppress("DEPRECATION")
                if (wm.isWifiEnabled) {
                    p.edit().putBoolean("study_prev_wifi_enabled", true).apply()
                    @Suppress("DEPRECATION")
                    wm.isWifiEnabled = false
                }
            }
        }
        runCatching {
            val cur = Settings.Global.getInt(c.contentResolver, "wifi_on", 1)
            if (cur != 0) {
                p.edit().putBoolean("study_prev_wifi_enabled", true).apply()
                Settings.Global.putInt(c.contentResolver, "wifi_on", 0)
            }
        }
    }

    fun isWifiEnabled(c: Context): Boolean = runCatching {
        val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        wm?.isWifiEnabled ?: (Settings.Global.getInt(c.contentResolver, "wifi_on", 0) != 0)
    }.getOrDefault(false)

    fun restoreWifi(c: Context) {
        val p = prefs(c)
        val wasEnabled = p.getBoolean("study_prev_wifi_enabled", false)
        if (wasEnabled) {
            p.edit().remove("study_prev_wifi_enabled").apply()
            runCatching {
                val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                wm?.isWifiEnabled = true
            }
            runCatching {
                Settings.Global.putInt(c.contentResolver, "wifi_on", 1)
            }
        }
    }

    private fun day() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private fun dayIso() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun incr(c: Context, kind: String) {
        val d = day()
        val dIso = dayIso()
        val k = "stat_${kind}_$d"
        val kTotal = "stat_daily_total_$dIso"
        val p = prefs(c)
        val editor = p.edit()
        editor.putInt(k, p.getInt(k, 0) + 1)
        if (kind != "tamper") {
            editor.putInt(kTotal, p.getInt(kTotal, 0) + 1)
        }
        editor.apply()
    }

    data class DailyBlockPoint(
        val dateIso: String,
        val dayLabel: String,
        val count: Int,
        val isToday: Boolean
    )

    fun get7DayBlockStats(c: Context): List<DailyBlockPoint> {
        val p = prefs(c)
        val result = mutableListOf<DailyBlockPoint>()
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayNameFmt = SimpleDateFormat("EEE", Locale.US)
        val dayKeyFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

        val dates = mutableListOf<Calendar>()
        for (i in 6 downTo 0) {
            val d = Calendar.getInstance().apply {
                timeInMillis = SecureTime.now(c)
                add(Calendar.DAY_OF_YEAR, -i)
            }
            dates.add(d)
        }

        for (i in dates.indices) {
            val d = dates[i]
            val iso = isoFmt.format(d.time)
            val dKey = dayKeyFmt.format(d.time)
            val isToday = (i == dates.size - 1)
            val label = if (isToday) "Today" else dayNameFmt.format(d.time)

            var total = p.getInt("stat_daily_total_$iso", -1)
            if (total < 0) {
                val nsfw = p.getInt("stat_nsfw_$dKey", 0)
                val apps = p.getInt("stat_app_block_$dKey", 0)
                val reels = p.getInt("stat_reels_$dKey", 0)
                total = nsfw + apps + reels
            }
            result.add(DailyBlockPoint(dateIso = iso, dayLabel = label, count = total.coerceAtLeast(0), isToday = isToday))
        }
        return result
    }
    fun stat(c: Context, kind: String): Int {
        val k = "stat_${kind}_${day()}"
        val p = prefs(c)
        val v = p.getInt(k, 0)
        if (kind == "tamper" && v > 500) {
            p.edit().putInt(k, 0).apply()
            return 0
        }
        return v
    }

    fun granularToggle(c: Context, key: String, defaultVal: Boolean = false): Boolean {
        val effectiveKey = if (key == "block_facebook_reels") "block_fb_reels" else key
        return prefs(c).getBoolean(effectiveKey, defaultVal)
    }

    fun setGranularToggle(c: Context, key: String, enabled: Boolean) {
        val effectiveKey = if (key == "block_facebook_reels") "block_fb_reels" else key
        prefs(c).edit()
            .putBoolean(effectiveKey, enabled)
            .remove("block_facebook_reels")
            .apply()
    }

    // Incognito/Private browsing blocking is removed; ignore any legacy persisted preference safely.
    @Suppress("UNUSED_PARAMETER")
    fun blockIncognitoMode(c: Context): Boolean = false
    @Suppress("UNUSED_PARAMETER")
    fun setBlockIncognitoMode(c: Context, enabled: Boolean) = Unit

    fun enforceSafeSearchGuard(c: Context): Boolean = prefs(c).getBoolean("enforce_safesearch_guard", true)
    fun setEnforceSafeSearchGuard(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("enforce_safesearch_guard", enabled).apply()

    fun suppressNotificationsInFocus(c: Context): Boolean =
        prefs(c).getBoolean("suppress_notifications_in_focus", true)
    fun setSuppressNotificationsInFocus(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("suppress_notifications_in_focus", enabled).apply()

    fun enforceBrowserWhitelist(c: Context): Boolean =
        prefs(c).getBoolean("enforce_browser_whitelist", true)

    fun setEnforceBrowserWhitelist(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("enforce_browser_whitelist", enabled).apply()
        updateIntegrityHmac(c)
    }

    fun approvedBrowsers(c: Context): Set<String> {
        val p = prefs(c)
        if (!p.getBoolean("approved_browsers_seeded_v1", false)) {
            val defaults = BrowserRegistry.DEFAULT_APPROVED_BROWSER_PACKAGES.toHashSet()
            p.edit()
                .putStringSet("approved_browsers", defaults)
                .putBoolean("approved_browsers_seeded_v1", true)
                .apply()
            return defaults
        }
        return p.getStringSet("approved_browsers", emptySet())
            ?.map { it.lowercase() }
            ?.toSet()
            ?: emptySet()
    }

    fun isBrowserApproved(c: Context, pkg: String): Boolean =
        pkg.trim().lowercase() in approvedBrowsers(c)

    fun setBrowserApproved(c: Context, pkg: String, approved: Boolean) {
        val lower = pkg.trim().lowercase()
        if (lower.isEmpty()) return
        val next = approvedBrowsers(c).toMutableSet()
        if (approved) next.add(lower) else next.remove(lower)
        prefs(c).edit()
            .putStringSet("approved_browsers", HashSet(next))
            .putBoolean("approved_browsers_seeded_v1", true)
            .apply()
        updateIntegrityHmac(c)
    }

    fun appLimits(c: Context): Map<String, Int> = runCatching {
        val json = prefs(c).getString("app_limits", "{}") ?: "{}"
        val obj = JSONObject(json)
        val map = mutableMapOf<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val v = obj.optInt(key, 0)
            if (v > 0) map[key] = v
        }
        map
    }.getOrDefault(emptyMap())

    fun putAppLimits(c: Context, limits: Map<String, Int>) {
        val obj = JSONObject()
        limits.forEach { (k, v) ->
            if (v > 0) obj.put(k, v)
        }
        prefs(c).edit().putString("app_limits", obj.toString()).apply()
    }

    fun setAppLimit(c: Context, pkg: String, limitMinutes: Int) {
        val m = appLimits(c).toMutableMap()
        if (limitMinutes > 0) {
            m[pkg] = limitMinutes
        } else {
            m.remove(pkg)
        }
        putAppLimits(c, m)
    }

    fun addAppUsageMillis(c: Context, pkg: String, deltaMs: Long) {
        if (deltaMs <= 0L) return
        val k = "usage_${day()}_$pkg"
        val p = prefs(c)
        val cur = p.getLong(k, 0L)
        p.edit().putLong(k, cur + deltaMs).apply()
    }

    fun getStoredTodayUsageMillis(c: Context, pkg: String): Long {
        val k = "usage_${day()}_$pkg"
        return prefs(c).getLong(k, 0L)
    }

    fun getAllStoredTodayUsageMillis(c: Context): Map<String, Long> {
        val prefix = "usage_${day()}_"
        val all = prefs(c).all
        val res = mutableMapOf<String, Long>()
        all.forEach { (k, v) ->
            if (k.startsWith(prefix)) {
                val value = (v as? Number)?.toLong() ?: 0L
                if (value > 0L) {
                    val pkg = k.removePrefix(prefix)
                    res[pkg] = value
                }
            }
        }
        return res
    }

    fun getTodayUsageMillis(c: Context, pkg: String): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()
        val elapsedToday = (now - startOfDay).coerceAtLeast(0L)

        var usmTotal = 0L
        runCatching {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usm != null) {
                val list = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, startOfDay, now)
                if (!list.isNullOrEmpty()) {
                    val pkgStats = list.filter { it.packageName == pkg && it.lastTimeStamp >= startOfDay }
                    val maxFg = pkgStats.maxOfOrNull { it.totalTimeInForeground } ?: 0L
                    usmTotal = minOf(maxFg, elapsedToday)
                }
            }
        }
        val stored = getStoredTodayUsageMillis(c, pkg)
        return minOf(maxOf(usmTotal, stored), elapsedToday)
    }

    fun getAllTodayUsageMillis(c: Context): Map<String, Long> {
        val res = getAllStoredTodayUsageMillis(c).toMutableMap()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()
        val elapsedToday = (now - startOfDay).coerceAtLeast(0L)

        runCatching {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usm != null) {
                val list = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, startOfDay, now)
                if (!list.isNullOrEmpty()) {
                    for (s in list) {
                        if (s.lastTimeStamp >= startOfDay && s.totalTimeInForeground > 0) {
                            val prev = res[s.packageName] ?: 0L
                            val bounded = minOf(s.totalTimeInForeground, elapsedToday)
                            res[s.packageName] = maxOf(prev, bounded)
                        }
                    }
                }
            }
        }
        res.keys.forEach { k ->
            res[k] = minOf(res[k] ?: 0L, elapsedToday)
        }
        return res
    }

    // ---------- Custom URL Daily Usage Limits ----------

    private const val KEY_SITE_USAGE_LIMITS = "site_usage_limits_json"
    const val SITE_LIMIT_DELETE_DELAY_MS = 24L * 60L * 60L * 1000L

    fun todayLocalDateString(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    fun parseNormalizedHostAndPath(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || ' ' in trimmed || '\n' in trimmed || '\t' in trimmed) return null
        val noScheme = trimmed
            .removePrefix("https://").removePrefix("HTTPS://")
            .removePrefix("http://").removePrefix("HTTP://")
        val hostPartCheck = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('.' !in hostPartCheck) return null

        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val parsed = runCatching { android.net.Uri.parse(withScheme) }.getOrNull()
        val rawHost = (parsed?.host ?: hostPartCheck.substringBefore(':'))
            .trim()
            .lowercase(java.util.Locale.ROOT)
            .removePrefix("www.")
            .substringBefore(':')
        if (rawHost.isEmpty() || '.' !in rawHost) return null

        val rawPath = (parsed?.encodedPath ?: noScheme.substringAfter('/', "").substringBefore('?').substringBefore('#'))
            .trim()
            .lowercase(java.util.Locale.ROOT)
            .trim('/')
        return rawHost to rawPath
    }

    fun normalizeSiteLimitPattern(raw: String): String {
        val (host, path) = parseNormalizedHostAndPath(raw) ?: return ""
        return if (path.isEmpty()) host else "$host/$path"
    }

    fun matchesSiteLimitPattern(rawUrl: String, pattern: String): Boolean {
        val (urlHost, urlPath) = parseNormalizedHostAndPath(rawUrl) ?: return false
        val (patHost, patPath) = parseNormalizedHostAndPath(pattern) ?: return false
        val hostMatches = urlHost == patHost || urlHost.endsWith(".$patHost")
        if (!hostMatches) return false
        if (patPath.isEmpty()) return true
        return urlPath == patPath || urlPath.startsWith("$patPath/")
    }

    private fun hostsOverlap(hostA: String, hostB: String): Boolean {
        return hostA == hostB || hostA.endsWith(".$hostB") || hostB.endsWith(".$hostA")
    }

    @Synchronized
    fun getSiteUsageLimits(c: Context, nowEpochMs: Long = System.currentTimeMillis()): List<SiteUsageLimit> {
        val today = todayLocalDateString()
        val raw = prefs(c).getString(KEY_SITE_USAGE_LIMITS, "[]") ?: "[]"
        val out = mutableListOf<SiteUsageLimit>()
        var needsSave = false
        runCatching {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pattern = normalizeSiteLimitPattern(obj.optString("pattern", ""))
                if (pattern.isEmpty()) continue
                val pendingDel = if (obj.has("pendingDeleteAtMillis") && !obj.isNull("pendingDeleteAtMillis")) {
                    obj.optLong("pendingDeleteAtMillis", -1L).takeIf { it > 0L }
                } else {
                    null
                }
                if (pendingDel != null && nowEpochMs >= pendingDel) {
                    needsSave = true
                    continue
                }
                val limitMin = obj.optInt("dailyLimitMinutes", 1).coerceIn(1, 1440)
                val storedDate = obj.optString("lastResetDate", "")
                val usedSec: Long
                val halfwayNotified: Boolean
                val seventyFiveNotified: Boolean
                if (storedDate == today) {
                    usedSec = obj.optLong("usedSecondsToday", 0L).coerceAtLeast(0L)
                    halfwayNotified = obj.optBoolean("halfwayNotifiedToday", false)
                    seventyFiveNotified = obj.optBoolean("seventyFiveNotifiedToday", false)
                } else {
                    needsSave = true
                    usedSec = 0L
                    halfwayNotified = false
                    seventyFiveNotified = false
                }
                val createdAt = obj.optLong("createdAt", 0L)
                out.add(
                    SiteUsageLimit(
                        pattern = pattern,
                        dailyLimitMinutes = limitMin,
                        usedSecondsToday = usedSec,
                        lastResetDate = today,
                        createdAt = createdAt,
                        pendingDeleteAtMillis = pendingDel,
                        halfwayNotifiedToday = halfwayNotified,
                        seventyFiveNotifiedToday = seventyFiveNotified
                    )
                )
            }
        }
        val sorted = out.sortedByDescending { it.createdAt }
        if (needsSave) {
            saveSiteUsageLimits(c, sorted)
        }
        return sorted
    }

    @Synchronized
    fun saveSiteUsageLimits(c: Context, limits: List<SiteUsageLimit>) {
        runCatching {
            val arr = org.json.JSONArray()
            for (l in limits) {
                arr.put(
                    org.json.JSONObject().apply {
                        put("pattern", l.pattern)
                        put("dailyLimitMinutes", l.dailyLimitMinutes.coerceIn(1, 1440))
                        put("usedSecondsToday", l.usedSecondsToday.coerceAtLeast(0L))
                        put("lastResetDate", l.lastResetDate.ifBlank { todayLocalDateString() })
                        put("createdAt", l.createdAt)
                        put("halfwayNotifiedToday", l.halfwayNotifiedToday)
                        put("seventyFiveNotifiedToday", l.seventyFiveNotifiedToday)
                        if (l.pendingDeleteAtMillis != null && l.pendingDeleteAtMillis > 0L) {
                            put("pendingDeleteAtMillis", l.pendingDeleteAtMillis)
                        }
                    }
                )
            }
            prefs(c).edit().putString(KEY_SITE_USAGE_LIMITS, arr.toString()).commit()
        }
    }

    @Synchronized
    fun addSiteUsageLimit(c: Context, rawPattern: String, dailyLimitMinutes: Int): Pair<SiteLimitMutationResult, List<SiteUsageLimit>> {
        val parsedNew = parseNormalizedHostAndPath(rawPattern)
            ?: return SiteLimitMutationResult.INVALID_PATTERN to getSiteUsageLimits(c)
        if (dailyLimitMinutes < 1 || dailyLimitMinutes > 1440) {
            return SiteLimitMutationResult.INVALID_MINUTES to getSiteUsageLimits(c)
        }
        val (newHost, newPath) = parsedNew
        val norm = if (newPath.isEmpty()) newHost else "$newHost/$newPath"
        val current = getSiteUsageLimits(c).toMutableList()
        val hasConflict = current.any { existing ->
            val (exHost, exPath) = parseNormalizedHostAndPath(existing.pattern) ?: return@any false
            if (existing.pattern == norm) return@any true
            if (newPath.isEmpty() && exPath.isEmpty()) {
                hostsOverlap(newHost, exHost)
            } else {
                (newPath.isEmpty() && hostsOverlap(newHost, exHost)) ||
                    (exPath.isEmpty() && hostsOverlap(newHost, exHost)) ||
                    (newHost == exHost && (newPath == exPath || newPath.startsWith("$exPath/") || exPath.startsWith("$newPath/")))
            }
        }
        if (hasConflict) {
            return SiteLimitMutationResult.DUPLICATE_OR_CONFLICT to current
        }
        val today = todayLocalDateString()
        current.add(
            SiteUsageLimit(
                pattern = norm,
                dailyLimitMinutes = dailyLimitMinutes,
                usedSecondsToday = 0L,
                lastResetDate = today,
                createdAt = System.currentTimeMillis()
            )
        )
        val sorted = current.sortedByDescending { it.createdAt }
        saveSiteUsageLimits(c, sorted)
        return SiteLimitMutationResult.ADDED to sorted
    }

    @Synchronized
    fun requestDeleteSiteUsageLimit(
        c: Context,
        pattern: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<SiteUsageLimit> {
        val norm = normalizeSiteLimitPattern(pattern)
        val current = getSiteUsageLimits(c, nowEpochMs).map {
            if (it.pattern == norm && it.pendingDeleteAtMillis == null) {
                it.copy(pendingDeleteAtMillis = nowEpochMs + SITE_LIMIT_DELETE_DELAY_MS)
            } else {
                it
            }
        }
        saveSiteUsageLimits(c, current)
        return current
    }

    @Synchronized
    fun cancelDeleteSiteUsageLimit(c: Context, pattern: String): List<SiteUsageLimit> {
        val norm = normalizeSiteLimitPattern(pattern)
        val current = getSiteUsageLimits(c).map {
            if (it.pattern == norm) {
                it.copy(pendingDeleteAtMillis = null)
            } else {
                it
            }
        }
        saveSiteUsageLimits(c, current)
        return current
    }

    @Synchronized
    fun removeSiteUsageLimit(c: Context, pattern: String): Pair<SiteLimitMutationResult, List<SiteUsageLimit>> {
        // Active site usage limits are locked against instant deletion to prevent timer bypass
        val current = getSiteUsageLimits(c)
        val norm = normalizeSiteLimitPattern(pattern)
        if (current.any { it.pattern == norm }) {
            return SiteLimitMutationResult.LOCKED to current
        }
        return SiteLimitMutationResult.LOCKED to current
    }

    @Synchronized
    fun addSiteUsageSeconds(c: Context, pattern: String, deltaSeconds: Long): SiteUsageLimit? {
        if (deltaSeconds <= 0L) return getSiteUsageLimits(c).firstOrNull { it.pattern == normalizeSiteLimitPattern(pattern) }
        val norm = normalizeSiteLimitPattern(pattern)
        val current = getSiteUsageLimits(c).toMutableList()
        val idx = current.indexOfFirst { it.pattern == norm }
        if (idx < 0) return null
        val prev = current[idx]
        val nextUsed = (prev.usedSecondsToday + deltaSeconds).coerceAtMost(prev.limitSeconds)
        val updated = prev.copy(usedSecondsToday = nextUsed, lastResetDate = todayLocalDateString())
        current[idx] = updated
        saveSiteUsageLimits(c, current)
        return updated
    }

    fun evaluateSiteLimitThresholdWarning(
        limit: SiteUsageLimit,
        totalUsedSeconds: Long
    ): SiteLimitThresholdWarning {
        val limitSec = limit.limitSeconds
        val halfSec = limitSec / 2L
        val threeQSec = (limitSec * 3L) / 4L
        if (totalUsedSeconds >= limitSec) return SiteLimitThresholdWarning.NONE
        if (!limit.seventyFiveNotifiedToday && totalUsedSeconds >= threeQSec) {
            return SiteLimitThresholdWarning.WARNING_75
        }
        if (!limit.halfwayNotifiedToday && totalUsedSeconds >= halfSec && totalUsedSeconds < threeQSec) {
            return SiteLimitThresholdWarning.HALFWAY_50
        }
        return SiteLimitThresholdWarning.NONE
    }

    fun shouldTriggerHalfwayToast(limit: SiteUsageLimit, totalUsedSeconds: Long): Boolean {
        return evaluateSiteLimitThresholdWarning(limit, totalUsedSeconds) != SiteLimitThresholdWarning.NONE
    }

    fun formatHalfwayRemainingTime(remainingSeconds: Long): String {
        val clamped = remainingSeconds.coerceAtLeast(1L)
        return when {
            clamped >= 3600L -> {
                val hrs = clamped / 3600L
                val mins = (clamped % 3600L) / 60L
                if (mins > 0L) "${hrs}h ${mins}m" else "${hrs}h"
            }
            clamped >= 60L -> "${clamped / 60L}m"
            else -> "${clamped}s"
        }
    }

    @Synchronized
    fun markSiteUsageThresholdNotified(
        c: Context,
        pattern: String,
        isSeventyFive: Boolean
    ): SiteUsageLimit? {
        val norm = normalizeSiteLimitPattern(pattern)
        val current = getSiteUsageLimits(c).toMutableList()
        val idx = current.indexOfFirst { it.pattern == norm }
        if (idx < 0) return null
        val prev = current[idx]
        val updated = prev.copy(
            halfwayNotifiedToday = true,
            seventyFiveNotifiedToday = prev.seventyFiveNotifiedToday || isSeventyFive,
            lastResetDate = todayLocalDateString()
        )
        current[idx] = updated
        saveSiteUsageLimits(c, current)
        return updated
    }

    @Synchronized
    fun markSiteUsageHalfwayNotified(c: Context, pattern: String): SiteUsageLimit? =
        markSiteUsageThresholdNotified(c, pattern, isSeventyFive = false)
}

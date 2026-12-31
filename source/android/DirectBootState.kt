package com.prachir

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager

/**
 * Device-Protected Storage mirror for the minimal boot-time lock flags.
 * Readable before first device unlock (Direct Boot) without touching credential-encrypted storage.
 */
object DirectBootState {

    private const val PREF_NAME = "blocker_direct_boot_state"
    private const val KEY_PROTECTION_ENABLED = "protection_enabled"
    private const val KEY_STRICT_MODE_ENABLED = "strict_mode_enabled"
    private const val KEY_FOCUS_END_TIME_MILLIS = "focus_end_time_millis"

    data class Snapshot(
        val protectionEnabled: Boolean = false,
        val strictModeEnabled: Boolean = false,
        val focusEndTimeMillis: Long = 0L
    )

    @Volatile
    private var cachedSnapshot: Snapshot? = null

    fun isUserUnlocked(context: Context): Boolean = runCatching {
        val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
        um?.isUserUnlocked != false
    }.getOrDefault(true)

    private fun dpPrefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        return dpCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun load(context: Context): Snapshot {
        cachedSnapshot?.let { return it }
        val snap = runCatching {
            val p = dpPrefs(context)
            Snapshot(
                protectionEnabled = p.getBoolean(KEY_PROTECTION_ENABLED, false),
                strictModeEnabled = p.getBoolean(KEY_STRICT_MODE_ENABLED, false),
                focusEndTimeMillis = p.getLong(KEY_FOCUS_END_TIME_MILLIS, 0L)
            )
        }.getOrDefault(Snapshot())
        cachedSnapshot = snap
        return snap
    }

    fun updateProtectionEnabled(context: Context, enabled: Boolean) {
        val cur = load(context)
        val next = cur.copy(protectionEnabled = enabled)
        cachedSnapshot = next
        runCatching {
            dpPrefs(context).edit().putBoolean(KEY_PROTECTION_ENABLED, enabled).commit()
        }
    }

    fun updateStrictModeEnabled(context: Context, enabled: Boolean) {
        val cur = load(context)
        val next = cur.copy(strictModeEnabled = enabled)
        cachedSnapshot = next
        runCatching {
            dpPrefs(context).edit().putBoolean(KEY_STRICT_MODE_ENABLED, enabled).commit()
        }
    }

    fun updateFocusEndTimeMillis(context: Context, endTimeMillis: Long) {
        val cur = load(context)
        val next = cur.copy(focusEndTimeMillis = endTimeMillis.coerceAtLeast(0L))
        cachedSnapshot = next
        runCatching {
            dpPrefs(context).edit().putLong(KEY_FOCUS_END_TIME_MILLIS, next.focusEndTimeMillis).commit()
        }
    }

    fun syncFromCredentialProtected(context: Context) {
        if (!isUserUnlocked(context)) return
        runCatching {
            val prot = ProtectionStateCache.isProtectionActiveNow(context)
            val strict = AccessibilityPenaltyController.isStrictPenaltyFocusActive(context) ||
                BlockerStore.studyActive(context)
            val focusEnd = BlockerStore.getAuthoritativeFocusEndTimeMillis(context)
            val next = Snapshot(
                protectionEnabled = prot,
                strictModeEnabled = strict,
                focusEndTimeMillis = focusEnd
            )
            cachedSnapshot = next
            dpPrefs(context).edit()
                .putBoolean(KEY_PROTECTION_ENABLED, prot)
                .putBoolean(KEY_STRICT_MODE_ENABLED, strict)
                .putLong(KEY_FOCUS_END_TIME_MILLIS, focusEnd)
                .commit()
        }
    }
}

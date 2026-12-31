package com.prachir

import android.content.Context
import android.content.SharedPreferences

/**
 * Single synchronous source of truth + atomic in-memory cache for Protection Mode state,
 * filtering pause deadline, and 15-minute ADB setup window deadline.
 *
 * Mirrored directly to dedicated SharedPreferences("blocker_guard_state", MODE_PRIVATE)
 * using synchronous commit() so AccessibilityService, ScopedTamperGuard, ForegroundWatchdog,
 * MainActivity, DeviceOwnerController, and BootReceiver never observe stale or uncollected state.
 */
object ProtectionStateCache {

    private const val GUARD_PREF_NAME = "blocker_guard_state"
    private const val KEY_INITIALIZED = "guard_state_initialized"
    private const val KEY_HAS_COMPLETED_PERMISSIONS = "has_completed_permissions"
    private const val KEY_IS_PROTECTION_ACTIVE = "is_protection_active"
    private const val KEY_FILTERING_PAUSE_DEADLINE = "filtering_pause_deadline"
    private const val KEY_ADB_SETUP_DEADLINE = "adb_setup_deadline"
    private const val KEY_ADB_UNLOCK_MODE = "adb_unlock_mode"

    private val lock = Any()

    @Volatile
    private var loaded = false

    @Volatile
    var hasCompletedPermissions: Boolean = false
        private set

    @Volatile
    var isProtectionActive: Boolean = false
        private set

    @Volatile
    var filteringPauseDeadlineMs: Long = 0L
        private set

    @Volatile
    var adbSetupDeadlineMs: Long = 0L
        private set

    @Volatile
    var adbUnlockMode: DebuggingUnlockMode = DebuggingUnlockMode.NONE
        private set

    private fun guardPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(GUARD_PREF_NAME, Context.MODE_PRIVATE)

    private fun legacyPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("blocker_store", Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        if (!DirectBootState.isUserUnlocked(context)) {
            val dp = DirectBootState.load(context)
            hasCompletedPermissions = dp.protectionEnabled
            isProtectionActive = dp.protectionEnabled
            return
        }
        synchronized(lock) {
            if (loaded) return
            val gp = guardPrefs(context)
            if (!gp.getBoolean(KEY_INITIALIZED, false)) {
                val lp = legacyPrefs(context)
                val legacyInitial = lp.getBoolean("initial_setup_activated", false)
                val legacyOnboarding = lp.getBoolean("onboarding_completed", false)
                val legacyHasPerm = lp.getBoolean("has_completed_permissions", false)
                val legacyActive = lp.getBoolean("active", false)

                val migratedActive = legacyInitial || (legacyOnboarding && legacyActive) || legacyActive
                val migratedPerms = if (migratedActive) true else (legacyHasPerm || legacyOnboarding)

                val pauseDeadline = context.applicationContext
                    .getSharedPreferences("blocker_accessibility_pause_state", Context.MODE_PRIVATE)
                    .getLong("pause_until_epoch_ms", 0L)
                val adbAnchor = context.applicationContext
                    .getSharedPreferences("blocker_adb_setup_window", Context.MODE_PRIVATE)
                    .getLong("adb_setup_window_anchor_ms", 0L)
                val storedModeRaw = context.applicationContext
                    .getSharedPreferences("blocker_adb_setup_window", Context.MODE_PRIVATE)
                    .getString("adb_setup_window_mode", null)
                val adbDeadline = if (adbAnchor > 0L) {
                    MonotonicClockGuard.getProjectedTargetWallMs(context, TamperGuardPolicy.ADB_SETUP_TIMER_ID)
                } else 0L
                val migratedAdbMode = if (adbDeadline > 0L) {
                    DebuggingUnlockGate.parseMode(storedModeRaw)
                } else DebuggingUnlockMode.NONE

                gp.edit()
                    .putBoolean(KEY_INITIALIZED, true)
                    .putBoolean(KEY_HAS_COMPLETED_PERMISSIONS, migratedPerms)
                    .putBoolean(KEY_IS_PROTECTION_ACTIVE, migratedActive)
                    .putLong(KEY_FILTERING_PAUSE_DEADLINE, pauseDeadline)
                    .putLong(KEY_ADB_SETUP_DEADLINE, adbDeadline)
                    .putString(KEY_ADB_UNLOCK_MODE, migratedAdbMode.name)
                    .commit()

                lp.edit()
                    .putBoolean("has_completed_permissions", migratedPerms)
                    .putBoolean("onboarding_completed", migratedPerms)
                    .putBoolean("active", migratedActive)
                    .commit()
            }

            hasCompletedPermissions = gp.getBoolean(KEY_HAS_COMPLETED_PERMISSIONS, false)
            isProtectionActive = gp.getBoolean(KEY_IS_PROTECTION_ACTIVE, false)
            filteringPauseDeadlineMs = gp.getLong(KEY_FILTERING_PAUSE_DEADLINE, 0L)
            adbSetupDeadlineMs = gp.getLong(KEY_ADB_SETUP_DEADLINE, 0L)
            adbUnlockMode = DebuggingUnlockGate.parseMode(gp.getString(KEY_ADB_UNLOCK_MODE, null))
            loaded = true
        }
    }

    fun hasCompletedPermissionsNow(context: Context): Boolean {
        ensureLoaded(context)
        return hasCompletedPermissions
    }

    fun isProtectionActiveNow(context: Context): Boolean {
        ensureLoaded(context)
        return isProtectionActive
    }

    fun setHasCompletedPermissions(context: Context, completed: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            hasCompletedPermissions = completed
            guardPrefs(context).edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_HAS_COMPLETED_PERMISSIONS, completed)
                .commit()
            legacyPrefs(context).edit()
                .putBoolean("has_completed_permissions", completed)
                .putBoolean("onboarding_completed", completed)
                .commit()
        }
    }

    fun setProtectionActive(context: Context, active: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            isProtectionActive = active
            if (active && !hasCompletedPermissions) {
                hasCompletedPermissions = true
            }
            guardPrefs(context).edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_HAS_COMPLETED_PERMISSIONS, hasCompletedPermissions)
                .putBoolean(KEY_IS_PROTECTION_ACTIVE, active)
                .commit()
            legacyPrefs(context).edit()
                .putBoolean("has_completed_permissions", hasCompletedPermissions)
                .putBoolean("onboarding_completed", hasCompletedPermissions)
                .putBoolean("active", active)
                .commit()
        }
        DirectBootState.updateProtectionEnabled(context, active)
        if (!active) {
            runCatching { AccessibilityPenaltyController.clearAll(context) }
        }
    }

    fun setFilteringPauseDeadline(context: Context, deadlineEpochMs: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            filteringPauseDeadlineMs = deadlineEpochMs
            guardPrefs(context).edit()
                .putLong(KEY_FILTERING_PAUSE_DEADLINE, deadlineEpochMs)
                .commit()
        }
    }

    fun setAdbSetupDeadline(
        context: Context,
        deadlineEpochMs: Long,
        mode: DebuggingUnlockMode = if (deadlineEpochMs > 0L) adbUnlockMode else DebuggingUnlockMode.NONE
    ) {
        ensureLoaded(context)
        synchronized(lock) {
            adbSetupDeadlineMs = deadlineEpochMs
            adbUnlockMode = if (deadlineEpochMs > 0L) mode else DebuggingUnlockMode.NONE
            guardPrefs(context).edit()
                .putLong(KEY_ADB_SETUP_DEADLINE, deadlineEpochMs)
                .putString(KEY_ADB_UNLOCK_MODE, adbUnlockMode.name)
                .commit()
        }
    }
}

package com.prachir

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat

/**
 * Escalating Accessibility Tamper Penalty Engine (Release & Debug strictness active).
 *
 * Persists state synchronously to `blocker_sync_state` (with `.commit()`) and anchors
 * active countdowns in `MonotonicClockGuard` (`settingsLockEndElapsedMs`, `phoneLockEndElapsedMs`,
 * `penaltyFocusEndElapsedMs`) so Stage 0-4 penalties survive process kills and reboots.
 */
object AccessibilityPenaltyController {

    private const val PREF_NAME = "blocker_sync_state"
    private const val KEY_SETTINGS_LOCK_END_ELAPSED = "penalty_settings_lock_end_elapsed"
    private const val KEY_SETTINGS_LOCK_END_ELAPSED_ALIAS = "settings_lock_end_elapsed_ms"
    private const val KEY_PHONE_LOCK_END_ELAPSED = "penalty_phone_lock_end_elapsed"
    private const val KEY_PENALTY_FOCUS_END_ELAPSED = "penalty_focus_lock_end_elapsed"
    private const val KEY_WARNING_COUNT = "penalty_warning_count"
    private const val KEY_HAS_SERVED_INITIAL_LOCK = "penalty_has_served_initial_lock"
    private const val KEY_LAST_STRIKE_RECORDED_ELAPSED = "penalty_last_strike_elapsed"
    private const val KEY_HAS_LEFT_TAMPER_TARGET = "penalty_has_left_tamper_target"
    private const val KEY_PENDING_UNLOCK_TITLE = "penalty_pending_unlock_title"
    private const val KEY_PENDING_UNLOCK_MSG = "penalty_pending_unlock_msg"
    private const val KEY_PENDING_UNLOCK_ELAPSED = "penalty_pending_unlock_elapsed"

    const val TIMER_SETTINGS_LOCK = "a11y_penalty_settings_15m"
    const val TIMER_STAGE4_PHONE_LOCK = "a11y_penalty_phone_lock_15m"
    const val TIMER_STRICT_FOCUS = "a11y_penalty_focus_1h"

    const val SETTINGS_LOCK_DURATION_MS = BuildPolicyConfig.RELEASE_SETTINGS_LOCK_DURATION_MS
    const val STAGE4_PHONE_LOCK_DURATION_MS = BuildPolicyConfig.RELEASE_STAGE4_PHONE_LOCK_DURATION_MS
    const val PENALTY_FOCUS_DURATION_MS = BuildPolicyConfig.RELEASE_STAGE4_TOTAL_FOCUS_DURATION_MS
    const val STRIKE_DEBOUNCE_MS = 15_000L
    const val PANIC_LOCK_COOLDOWN_MS = 4_000L
    const val STAGE4_RELOCK_DEBOUNCE_MS = 1_500L

    const val CHANNEL_STAGE4_LOCKOUT = "blocker_stage4_lockout"
    const val NOTIFICATION_ID_STAGE4_LOCKOUT = 1094

    sealed class PenaltyOutcome {
        object INERT : PenaltyOutcome()
        object DEBOUNCED : PenaltyOutcome()
        data class SETTINGS_ALREADY_LOCKED(val remainingMs: Long) : PenaltyOutcome()
        object INITIAL_LOCK_15M : PenaltyOutcome()
        object WARNING_1_OF_3 : PenaltyOutcome()
        object WARNING_2_OF_3 : PenaltyOutcome()
        object WARNING_3_OF_3 : PenaltyOutcome()
        object ACTIVATE_STRICT_FOCUS_1H : PenaltyOutcome()
    }

    enum class Stage4RelockDecision {
        NONE_EXPIRED,
        SUPPRESS_KEYGUARD_LOCKED,
        ALLOW_EMERGENCY_OR_CALL,
        DEBOUNCED_KICK_ONLY,
        RELOCK_NOW
    }

    data class PenaltyState(
        val settingsLockEndElapsedMs: Long = 0L,
        val phoneLockEndElapsedMs: Long = 0L,
        val penaltyFocusEndElapsedMs: Long = 0L,
        val warningCount: Int = 0,
        val hasServedInitialLock: Boolean = false,
        val lastStrikeRecordedElapsedMs: Long = 0L,
        val hasLeftTamperTargetSinceStrike: Boolean = true
    )

    interface StateStore {
        fun load(): PenaltyState
        fun save(state: PenaltyState)
        fun clear()
        fun onStartSettingsLock(durationMs: Long) {}
        fun onStartPhoneLockout(durationMs: Long) {}
        fun onStartPenaltyFocusLock(durationMs: Long) {}
        fun onCancelSettingsLock() {}
        fun onCancelPhoneLockout() {}
        fun onCancelPenaltyFocusLock() {}
        fun getMonotonicRemainingSettingsMs(): Long? = null
        fun getMonotonicRemainingPhoneLockMs(): Long? = null
        fun getMonotonicRemainingFocusMs(): Long? = null
    }

    class InMemoryStateStore : StateStore {
        private var state = PenaltyState()
        override fun load(): PenaltyState = state
        override fun save(state: PenaltyState) {
            this.state = state
        }
        override fun clear() {
            this.state = PenaltyState()
        }
    }

    private class PrefsStateStore(private val appCtx: Context) : StateStore {
        private val p: SharedPreferences
            get() = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        override fun load(): PenaltyState {
            val prefs = p
            val primaryEnd = prefs.getLong(KEY_SETTINGS_LOCK_END_ELAPSED, 0L)
            val aliasEnd = prefs.getLong(KEY_SETTINGS_LOCK_END_ELAPSED_ALIAS, 0L)
            return PenaltyState(
                settingsLockEndElapsedMs = if (primaryEnd > 0L) primaryEnd else aliasEnd,
                phoneLockEndElapsedMs = prefs.getLong(KEY_PHONE_LOCK_END_ELAPSED, 0L),
                penaltyFocusEndElapsedMs = prefs.getLong(KEY_PENALTY_FOCUS_END_ELAPSED, 0L),
                warningCount = prefs.getInt(KEY_WARNING_COUNT, 0),
                hasServedInitialLock = prefs.getBoolean(KEY_HAS_SERVED_INITIAL_LOCK, false),
                lastStrikeRecordedElapsedMs = prefs.getLong(KEY_LAST_STRIKE_RECORDED_ELAPSED, 0L),
                hasLeftTamperTargetSinceStrike = prefs.getBoolean(KEY_HAS_LEFT_TAMPER_TARGET, true)
            )
        }

        override fun save(state: PenaltyState) {
            p.edit()
                .putLong(KEY_SETTINGS_LOCK_END_ELAPSED, state.settingsLockEndElapsedMs)
                .putLong(KEY_SETTINGS_LOCK_END_ELAPSED_ALIAS, state.settingsLockEndElapsedMs)
                .putLong(KEY_PHONE_LOCK_END_ELAPSED, state.phoneLockEndElapsedMs)
                .putLong(KEY_PENALTY_FOCUS_END_ELAPSED, state.penaltyFocusEndElapsedMs)
                .putInt(KEY_WARNING_COUNT, state.warningCount)
                .putBoolean(KEY_HAS_SERVED_INITIAL_LOCK, state.hasServedInitialLock)
                .putLong(KEY_LAST_STRIKE_RECORDED_ELAPSED, state.lastStrikeRecordedElapsedMs)
                .putBoolean(KEY_HAS_LEFT_TAMPER_TARGET, state.hasLeftTamperTargetSinceStrike)
                .commit()
        }

        override fun clear() {
            p.edit()
                .remove(KEY_SETTINGS_LOCK_END_ELAPSED)
                .remove(KEY_SETTINGS_LOCK_END_ELAPSED_ALIAS)
                .remove(KEY_PHONE_LOCK_END_ELAPSED)
                .remove(KEY_PENALTY_FOCUS_END_ELAPSED)
                .remove(KEY_WARNING_COUNT)
                .remove(KEY_HAS_SERVED_INITIAL_LOCK)
                .remove(KEY_LAST_STRIKE_RECORDED_ELAPSED)
                .remove(KEY_HAS_LEFT_TAMPER_TARGET)
                .remove(KEY_PENDING_UNLOCK_TITLE)
                .remove(KEY_PENDING_UNLOCK_MSG)
                .remove(KEY_PENDING_UNLOCK_ELAPSED)
                .commit()
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_SETTINGS_LOCK)
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_STAGE4_PHONE_LOCK)
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_STRICT_FOCUS)
        }

        override fun onStartSettingsLock(durationMs: Long) {
            MonotonicClockGuard.startTimer(appCtx, TIMER_SETTINGS_LOCK, durationMs)
        }

        override fun onStartPhoneLockout(durationMs: Long) {
            MonotonicClockGuard.startTimer(appCtx, TIMER_STAGE4_PHONE_LOCK, durationMs)
        }

        override fun onStartPenaltyFocusLock(durationMs: Long) {
            MonotonicClockGuard.startTimer(appCtx, TIMER_STRICT_FOCUS, durationMs)
        }

        override fun onCancelSettingsLock() {
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_SETTINGS_LOCK)
        }

        override fun onCancelPhoneLockout() {
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_STAGE4_PHONE_LOCK)
        }

        override fun onCancelPenaltyFocusLock() {
            MonotonicClockGuard.cancelTimer(appCtx, TIMER_STRICT_FOCUS)
        }

        override fun getMonotonicRemainingSettingsMs(): Long? {
            if (!MonotonicClockGuard.hasTimer(appCtx, TIMER_SETTINGS_LOCK)) return null
            return MonotonicClockGuard.getRemainingMs(appCtx, TIMER_SETTINGS_LOCK)
        }

        override fun getMonotonicRemainingPhoneLockMs(): Long? {
            if (!MonotonicClockGuard.hasTimer(appCtx, TIMER_STAGE4_PHONE_LOCK)) return null
            return MonotonicClockGuard.getRemainingMs(appCtx, TIMER_STAGE4_PHONE_LOCK)
        }

        override fun getMonotonicRemainingFocusMs(): Long? {
            if (!MonotonicClockGuard.hasTimer(appCtx, TIMER_STRICT_FOCUS)) return null
            return MonotonicClockGuard.getRemainingMs(appCtx, TIMER_STRICT_FOCUS)
        }
    }

    /**
     * Pure JVM-testable engine encapsulating Stages 0-4 escalation, monotonic reconciliation,
     * Stage 4 phone lockout timing, and Stage 4 Total Focus expiration reset.
     */
    class Engine(private val store: StateStore) {
        private val lock = Any()

        fun reconcile(nowElapsedMs: Long): PenaltyState = synchronized(lock) {
            var cur = store.load()
            var changed = false

            if (cur.settingsLockEndElapsedMs > 0L) {
                val monRem = store.getMonotonicRemainingSettingsMs()
                val rem = if (monRem != null) {
                    val syncedEnd = if (monRem > 0L) nowElapsedMs + monRem else 0L
                    if (syncedEnd != cur.settingsLockEndElapsedMs) {
                        cur = cur.copy(settingsLockEndElapsedMs = syncedEnd)
                        changed = true
                    }
                    monRem
                } else {
                    (cur.settingsLockEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
                }
                if (rem <= 0L) {
                    cur = cur.copy(settingsLockEndElapsedMs = 0L)
                    store.onCancelSettingsLock()
                    changed = true
                }
            }

            if (cur.phoneLockEndElapsedMs > 0L) {
                val monRem = store.getMonotonicRemainingPhoneLockMs()
                val rem = if (monRem != null) {
                    val syncedEnd = if (monRem > 0L) nowElapsedMs + monRem else 0L
                    if (syncedEnd != cur.phoneLockEndElapsedMs) {
                        cur = cur.copy(phoneLockEndElapsedMs = syncedEnd)
                        changed = true
                    }
                    monRem
                } else {
                    (cur.phoneLockEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
                }
                if (rem <= 0L) {
                    cur = cur.copy(phoneLockEndElapsedMs = 0L)
                    store.onCancelPhoneLockout()
                    changed = true
                }
            }

            if (cur.penaltyFocusEndElapsedMs > 0L) {
                val monRem = store.getMonotonicRemainingFocusMs()
                val rem = if (monRem != null) {
                    val syncedEnd = if (monRem > 0L) nowElapsedMs + monRem else 0L
                    if (syncedEnd != cur.penaltyFocusEndElapsedMs) {
                        cur = cur.copy(penaltyFocusEndElapsedMs = syncedEnd)
                        changed = true
                    }
                    monRem
                } else {
                    (cur.penaltyFocusEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
                }
                if (rem <= 0L && cur.phoneLockEndElapsedMs <= 0L) {
                    // Clean expiration reset after serving the complete Stage 4 penalty
                    cur = cur.copy(
                        penaltyFocusEndElapsedMs = 0L,
                        warningCount = 0,
                        hasServedInitialLock = false
                    )
                    store.onCancelPenaltyFocusLock()
                    changed = true
                }
            }

            if (changed) {
                store.save(cur)
            }
            cur
        }

        fun getSettingsLockRemainingMs(nowElapsedMs: Long): Long {
            val st = reconcile(nowElapsedMs)
            if (st.settingsLockEndElapsedMs <= 0L) return 0L
            return (st.settingsLockEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
        }

        fun getPhoneLockRemainingMs(nowElapsedMs: Long): Long {
            val st = reconcile(nowElapsedMs)
            if (st.phoneLockEndElapsedMs <= 0L) return 0L
            return (st.phoneLockEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
        }

        fun getPenaltyFocusRemainingMs(nowElapsedMs: Long): Long {
            val st = reconcile(nowElapsedMs)
            if (st.penaltyFocusEndElapsedMs <= 0L) return 0L
            return (st.penaltyFocusEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
        }

        fun isSettingsLockActive(nowElapsedMs: Long): Boolean = getSettingsLockRemainingMs(nowElapsedMs) > 0L

        fun isPhoneLockoutActive(nowElapsedMs: Long): Boolean = getPhoneLockRemainingMs(nowElapsedMs) > 0L

        fun isStrictPenaltyFocusActive(nowElapsedMs: Long): Boolean = getPenaltyFocusRemainingMs(nowElapsedMs) > 0L

        fun getStateSnapshot(nowElapsedMs: Long): PenaltyState = reconcile(nowElapsedMs)

        fun markLeftTamperTarget() = synchronized(lock) {
            val cur = store.load()
            if (!cur.hasLeftTamperTargetSinceStrike) {
                store.save(cur.copy(hasLeftTamperTargetSinceStrike = true))
            }
        }

        fun clearAll() = synchronized(lock) {
            store.clear()
        }

        fun onAccessibilityTamperDetected(
            isDebugBuild: Boolean,
            isProtectionActive: Boolean,
            nowElapsedMs: Long
        ): PenaltyOutcome = synchronized(lock) {
            // Full strictness is active in BOTH Debug and Release; only Protection OFF makes engine inert.
            if (!isProtectionActive) {
                return PenaltyOutcome.INERT
            }

            val cur = reconcile(nowElapsedMs)

            if (cur.settingsLockEndElapsedMs > nowElapsedMs) {
                val rem = (cur.settingsLockEndElapsedMs - nowElapsedMs).coerceAtLeast(0L)
                return PenaltyOutcome.SETTINGS_ALREADY_LOCKED(rem)
            }

            if (cur.lastStrikeRecordedElapsedMs > 0L &&
                nowElapsedMs >= cur.lastStrikeRecordedElapsedMs &&
                (nowElapsedMs - cur.lastStrikeRecordedElapsedMs) < STRIKE_DEBOUNCE_MS
            ) {
                return PenaltyOutcome.DEBOUNCED
            }

            if (!cur.hasLeftTamperTargetSinceStrike) {
                return PenaltyOutcome.DEBOUNCED
            }

            val settingsDur = BuildPolicyConfig.settingsLockDurationMs(isDebugBuild)
            val nextSettingsEnd = nowElapsedMs + settingsDur
            store.onStartSettingsLock(settingsDur)

            val (nextState, outcome) = when {
                !cur.hasServedInitialLock -> {
                    cur.copy(
                        settingsLockEndElapsedMs = nextSettingsEnd,
                        phoneLockEndElapsedMs = 0L,
                        hasServedInitialLock = true,
                        warningCount = 0,
                        lastStrikeRecordedElapsedMs = nowElapsedMs,
                        hasLeftTamperTargetSinceStrike = false
                    ) to PenaltyOutcome.INITIAL_LOCK_15M
                }
                cur.warningCount == 0 -> {
                    cur.copy(
                        settingsLockEndElapsedMs = nextSettingsEnd,
                        phoneLockEndElapsedMs = 0L,
                        warningCount = 1,
                        lastStrikeRecordedElapsedMs = nowElapsedMs,
                        hasLeftTamperTargetSinceStrike = false
                    ) to PenaltyOutcome.WARNING_1_OF_3
                }
                cur.warningCount == 1 -> {
                    cur.copy(
                        settingsLockEndElapsedMs = nextSettingsEnd,
                        phoneLockEndElapsedMs = 0L,
                        warningCount = 2,
                        lastStrikeRecordedElapsedMs = nowElapsedMs,
                        hasLeftTamperTargetSinceStrike = false
                    ) to PenaltyOutcome.WARNING_2_OF_3
                }
                cur.warningCount == 2 -> {
                    cur.copy(
                        settingsLockEndElapsedMs = nextSettingsEnd,
                        phoneLockEndElapsedMs = 0L,
                        warningCount = 3,
                        lastStrikeRecordedElapsedMs = nowElapsedMs,
                        hasLeftTamperTargetSinceStrike = false
                    ) to PenaltyOutcome.WARNING_3_OF_3
                }
                else -> {
                    val phoneLockDur = BuildPolicyConfig.stage4PhoneLockDurationMs(isDebugBuild)
                    val focusSpan = BuildPolicyConfig.stage4TotalFocusSpanFromStartMs(isDebugBuild)
                    store.onStartPhoneLockout(phoneLockDur)
                    store.onStartPenaltyFocusLock(focusSpan)
                    cur.copy(
                        settingsLockEndElapsedMs = nextSettingsEnd,
                        phoneLockEndElapsedMs = nowElapsedMs + phoneLockDur,
                        penaltyFocusEndElapsedMs = nowElapsedMs + focusSpan,
                        lastStrikeRecordedElapsedMs = nowElapsedMs,
                        hasLeftTamperTargetSinceStrike = false
                    ) to PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H
                }
            }

            store.save(nextState)
            return outcome
        }
    }

    /**
     * Pure JVM-testable coordinator for Stage 4 unlock prevention across all OEM Keyguards.
     */
    class Stage4RelockCoordinator {
        private val lock = Any()
        var lastRelockElapsedMs: Long = 0L
            private set

        fun evaluateRelock(
            isScreenInteractive: Boolean,
            isKeyguardLocked: Boolean,
            isPhoneLockoutActive: Boolean,
            isCallOrEmergencyInProgress: Boolean,
            isHomeOrSystemUiPkg: Boolean,
            isAdminActive: Boolean,
            nowElapsedMs: Long,
            performHomeKick: () -> Unit = {},
            performLockNow: () -> Boolean = { true },
            updateLockNotification: () -> Unit = {},
            cancelLockNotification: () -> Unit = {}
        ): Stage4RelockDecision {
            if (!isPhoneLockoutActive) {
                cancelLockNotification()
                return Stage4RelockDecision.NONE_EXPIRED
            }
            if (!isScreenInteractive || isKeyguardLocked) {
                return Stage4RelockDecision.SUPPRESS_KEYGUARD_LOCKED
            }
            if (isCallOrEmergencyInProgress) {
                return Stage4RelockDecision.ALLOW_EMERGENCY_OR_CALL
            }
            synchronized(lock) {
                if (lastRelockElapsedMs > 0L &&
                    nowElapsedMs >= lastRelockElapsedMs &&
                    (nowElapsedMs - lastRelockElapsedMs) < STAGE4_RELOCK_DEBOUNCE_MS
                ) {
                    if (!isHomeOrSystemUiPkg) {
                        performHomeKick()
                    }
                    return Stage4RelockDecision.DEBOUNCED_KICK_ONLY
                }
                lastRelockElapsedMs = nowElapsedMs
            }
            if (!isHomeOrSystemUiPkg) {
                performHomeKick()
            }
            updateLockNotification()
            if (isAdminActive) {
                performLockNow()
            }
            return Stage4RelockDecision.RELOCK_NOW
        }
    }

    private val runtimeLock = Any()
    @Volatile
    private var lastPanicLockNowElapsedMs: Long = 0L
    @Volatile
    private var lastLockNotifUpdateElapsedMs: Long = 0L
    private val runtimeStage4Coordinator = Stage4RelockCoordinator()

    private fun isGuardActiveAndNotUnlocked(context: Context): Boolean {
        val appCtx = context.applicationContext
        return ProtectionStateCache.hasCompletedPermissionsNow(appCtx) &&
            ProtectionStateCache.isProtectionActiveNow(appCtx) &&
            BlockerStore.active(appCtx) &&
            !BlockerStore.guardOpen(appCtx, "protection")
    }

    private fun engineFor(context: Context): Engine = Engine(PrefsStateStore(context.applicationContext))

    fun onAccessibilityTamperDetected(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): PenaltyOutcome {
        val appCtx = context.applicationContext
        val active = isGuardActiveAndNotUnlocked(appCtx)
        val outcome = engineFor(appCtx).onAccessibilityTamperDetected(
            isDebugBuild = BuildConfig.DEBUG,
            isProtectionActive = active,
            nowElapsedMs = nowElapsedMs
        )
        if (outcome == PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H) {
            DirectBootState.updateStrictModeEnabled(appCtx, true)
            syncStage4LockoutNotification(appCtx, forceUpdate = true, nowElapsedMs = nowElapsedMs)
        }
        return outcome
    }

    /**
     * Directly activates and persists the System Settings lock for `maxOf(focusRemainingMs, 15 * 60_000L)`
     * without incrementing tamper warning counters (used by Vivo/iQOO Play Store Focus guard).
     */
    fun activateSettingsLock15Min(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        minDurationMs: Long = 15L * 60_000L
    ): Long {
        val appCtx = context.applicationContext
        val store = PrefsStateStore(appCtx)
        val cur = store.load()
        val durationMs = maxOf(15L * 60_000L, minDurationMs)
        val targetEnd = maxOf(cur.settingsLockEndElapsedMs, nowElapsedMs + durationMs)
        store.save(cur.copy(settingsLockEndElapsedMs = targetEnd))
        runCatching { MonotonicClockGuard.startTimer(appCtx, TIMER_SETTINGS_LOCK, targetEnd - nowElapsedMs) }
        return targetEnd
    }

    fun reconcile(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): PenaltyState {
        val appCtx = context.applicationContext
        if (!ProtectionStateCache.isProtectionActiveNow(appCtx) || BlockerStore.guardOpen(appCtx, "protection")) {
            engineFor(appCtx).clearAll()
            cancelStage4LockoutNotification(appCtx)
            return PenaltyState()
        }
        val state = engineFor(appCtx).reconcile(nowElapsedMs)
        if (state.phoneLockEndElapsedMs <= nowElapsedMs) {
            cancelStage4LockoutNotification(appCtx)
        } else {
            syncStage4LockoutNotification(appCtx, forceUpdate = false, nowElapsedMs = nowElapsedMs)
        }
        DirectBootState.updateStrictModeEnabled(appCtx, state.penaltyFocusEndElapsedMs > nowElapsedMs)
        return state
    }

    fun isSettingsLockActive(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return false
        return engineFor(appCtx).isSettingsLockActive(nowElapsedMs)
    }

    fun getSettingsLockRemainingMs(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return 0L
        return engineFor(appCtx).getSettingsLockRemainingMs(nowElapsedMs)
    }

    fun isPhoneLockoutActive(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return false
        return engineFor(appCtx).isPhoneLockoutActive(nowElapsedMs)
    }

    fun remainingPhoneLockoutMs(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return 0L
        return engineFor(appCtx).getPhoneLockRemainingMs(nowElapsedMs)
    }

    fun getPhoneLockRemainingMs(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
        remainingPhoneLockoutMs(context, nowElapsedMs)

    fun isStrictPenaltyFocusActive(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return false
        return engineFor(appCtx).isStrictPenaltyFocusActive(nowElapsedMs)
    }

    fun getPenaltyFocusRemainingMs(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return 0L
        return engineFor(appCtx).getPenaltyFocusRemainingMs(nowElapsedMs)
    }

    fun getWarningCount(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Int {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return 0
        return engineFor(appCtx).getStateSnapshot(nowElapsedMs).warningCount
    }

    fun clearAll(context: Context) {
        val appCtx = context.applicationContext
        engineFor(appCtx).clearAll()
        cancelStage4LockoutNotification(appCtx)
    }

    /**
     * Enforces Stage 4 forced phone lockout when unlocked (`!keyguardLocked`) and no emergency
     * or active voice call is in progress, subject to a strict 1500 ms monotonic debounce.
     */
    fun enforceStage4PhoneLockoutIfNeeded(
        context: Context,
        isScreenInteractive: Boolean,
        isKeyguardLocked: Boolean,
        foregroundPkg: String?,
        performHomeKick: () -> Unit,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Stage4RelockDecision {
        val appCtx = context.applicationContext
        val phoneLockActive = isPhoneLockoutActive(appCtx, nowElapsedMs)
        val inCallOrEmergency = if (phoneLockActive) {
            OemPackageResolver.isCallOrEmergencyInProgress(appCtx, foregroundPkg) ||
                OemPackageResolver.isEmergencyAndCommsAllowlisted(appCtx, foregroundPkg)
        } else false
        val pkgLower = foregroundPkg?.trim()?.lowercase().orEmpty()
        val isHomeOrSysUi = pkgLower == "com.android.systemui" ||
            pkgLower == "android" ||
            (pkgLower.isNotEmpty() && OemPackageResolver.isLauncherPackage(appCtx, pkgLower))

        val dpm = appCtx.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val admin = DeviceOwnerHelper.getAdminComponent(appCtx)
        val isAdminActive = runCatching { dpm?.isAdminActive(admin) == true }.getOrDefault(false)

        return runtimeStage4Coordinator.evaluateRelock(
            isScreenInteractive = isScreenInteractive,
            isKeyguardLocked = isKeyguardLocked,
            isPhoneLockoutActive = phoneLockActive,
            isCallOrEmergencyInProgress = inCallOrEmergency,
            isHomeOrSystemUiPkg = isHomeOrSysUi,
            isAdminActive = isAdminActive,
            nowElapsedMs = nowElapsedMs,
            performHomeKick = performHomeKick,
            performLockNow = {
                runCatching {
                    dpm?.lockNow()
                    true
                }.getOrDefault(false)
            },
            updateLockNotification = {
                syncStage4LockoutNotification(appCtx, forceUpdate = true, nowElapsedMs = nowElapsedMs)
            },
            cancelLockNotification = {
                cancelStage4LockoutNotification(appCtx)
            }
        )
    }

    fun syncStage4LockoutNotification(
        context: Context,
        forceUpdate: Boolean = false,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val appCtx = context.applicationContext
        val remMs = remainingPhoneLockoutMs(appCtx, nowElapsedMs)
        if (remMs <= 0L) {
            cancelStage4LockoutNotification(appCtx)
            return
        }
        if (!forceUpdate && lastLockNotifUpdateElapsedMs > 0L && (nowElapsedMs - lastLockNotifUpdateElapsedMs) < 10_000L) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appCtx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        lastLockNotifUpdateElapsedMs = nowElapsedMs
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = nm.getNotificationChannel(CHANNEL_STAGE4_LOCKOUT)
            if (existing == null) {
                val ch = NotificationChannel(
                    CHANNEL_STAGE4_LOCKOUT,
                    "Stage 4 Lockout Timer",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows Stage 4 lockout remaining time on lock screen"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                    enableVibration(false)
                }
                runCatching { nm.createNotificationChannel(ch) }
            }
        }
        val remCompact = formatRemainingMinutesCompact(remMs)
        val notif = NotificationCompat.Builder(appCtx, CHANNEL_STAGE4_LOCKOUT)
            .setSmallIcon(R.drawable.ic_lock_cyber)
            .setContentTitle("Stage 4 Phone Lockout Active — $remCompact remaining")
            .setContentText("Emergency calls remain accessible while phone lockout is active.")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID_STAGE4_LOCKOUT, notif) }
    }

    fun cancelStage4LockoutNotification(context: Context) {
        lastLockNotifUpdateElapsedMs = 0L
        runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID_STAGE4_LOCKOUT)
        }
    }

    /**
     * Locks screen immediately via DevicePolicyManager.lockNow() in both Standard Mode
     * and Device Owner Mode whenever Device Admin is active, subject to a strict 4-second
     * monotonic cooldown so it can never cause a lock loop.
     */
    fun lockScreenNowIfAdminActive(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val appCtx = context.applicationContext
        if (!isGuardActiveAndNotUnlocked(appCtx)) return false
        val dpm = appCtx.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        val admin = DeviceOwnerHelper.getAdminComponent(appCtx)
        val isAdminActive = runCatching { dpm.isAdminActive(admin) }.getOrDefault(false)
        if (!isAdminActive) return false

        synchronized(runtimeLock) {
            if (lastPanicLockNowElapsedMs > 0L &&
                nowElapsedMs >= lastPanicLockNowElapsedMs &&
                (nowElapsedMs - lastPanicLockNowElapsedMs) < PANIC_LOCK_COOLDOWN_MS
            ) {
                return false
            }
            lastPanicLockNowElapsedMs = nowElapsedMs
        }
        return runCatching {
            dpm.lockNow()
            true
        }.getOrDefault(false)
    }

    fun bannerForOutcome(outcome: PenaltyOutcome): Pair<String, String>? {
        val settingsFmt = if (BuildConfig.DEBUG) "1 minute" else "15 minutes"
        val phoneFmt = if (BuildConfig.DEBUG) "1 minute" else "15 minutes"
        val focusFmt = if (BuildConfig.DEBUG) "1 minute" else "1 hour"
        return when (outcome) {
            PenaltyOutcome.INITIAL_LOCK_15M ->
                "Settings Locked for $settingsFmt" to
                    "Accessibility tamper detected. Your phone was locked and Settings is blocked for $settingsFmt."
            PenaltyOutcome.WARNING_1_OF_3 ->
                "Warning 1 of 3 — Settings Locked" to
                    "Repeated Accessibility tamper attempt. After 3 warnings, Stage 4 lockout & Total Focus Mode will activate."
            PenaltyOutcome.WARNING_2_OF_3 ->
                "Warning 2 of 3 — Settings Locked" to
                    "Second warning. One more warning remains before Stage 4 lockout & Total Focus Mode activate."
            PenaltyOutcome.WARNING_3_OF_3 ->
                "Final Warning (3 of 3) — Settings Locked" to
                    "Next Accessibility tamper attempt after this lock ends triggers Stage 4 ($phoneFmt phone lockout + $focusFmt Total Focus)."
            PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H ->
                "Stage 4 Lockout & Total Focus Activated" to
                    "Phone locked for $phoneFmt with Total Focus Mode blocking ALL apps including system apps ($focusFmt). Only emergency calls remain available."
            else -> null
        }
    }

    fun savePendingPostUnlockBanner(context: Context, outcome: PenaltyOutcome) {
        val (title, message) = bannerForOutcome(outcome) ?: return
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PENDING_UNLOCK_TITLE, title)
            .putString(KEY_PENDING_UNLOCK_MSG, message)
            .putLong(KEY_PENDING_UNLOCK_ELAPSED, SystemClock.elapsedRealtime())
            .commit()
    }

    fun consumePendingPostUnlockBanner(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Pair<String, String>? {
        val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val title = p.getString(KEY_PENDING_UNLOCK_TITLE, null)?.takeIf { it.isNotBlank() } ?: return null
        val msg = p.getString(KEY_PENDING_UNLOCK_MSG, null)?.takeIf { it.isNotBlank() } ?: return null
        val savedAt = p.getLong(KEY_PENDING_UNLOCK_ELAPSED, 0L)
        p.edit()
            .remove(KEY_PENDING_UNLOCK_TITLE)
            .remove(KEY_PENDING_UNLOCK_MSG)
            .remove(KEY_PENDING_UNLOCK_ELAPSED)
            .commit()
        if (savedAt > 0L && nowElapsedMs >= savedAt && (nowElapsedMs - savedAt) > 30L * 60_000L) {
            return null
        }
        return title to msg
    }

    fun formatRemainingTime(remainingMs: Long): String {
        val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return if (mins > 0L) {
            "${mins}m ${secs}s"
        } else {
            "${secs}s"
        }
    }

    fun markLeftTamperTarget(context: Context) {
        engineFor(context.applicationContext).markLeftTamperTarget()
    }

    data class TamperDiagnosticEntry(
        val timestamp: Long,
        val packageName: String,
        val windowClass: String,
        val windowType: Int,
        val eventType: Int,
        val detectionRule: String,
        val reason: String,
        val strikeBefore: Int,
        val strikeAfter: Int,
        val actionTaken: String
    )

    private const val DIAG_PREF_NAME = "blocker_tamper_diagnostics"
    private const val DIAG_KEY_ENTRIES = "entries_json"
    private const val DIAG_MAX_ENTRIES = 50
    private val diagLock = Any()

    fun recordDiagnostic(context: Context, entry: TamperDiagnosticEntry) {
        synchronized(diagLock) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(DIAG_PREF_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(DIAG_KEY_ENTRIES, "[]") ?: "[]"
                val arr = org.json.JSONArray(raw)
                val list = ArrayList<org.json.JSONObject>(arr.length() + 1)
                val obj = org.json.JSONObject().apply {
                    put("timestamp", entry.timestamp)
                    put("packageName", entry.packageName)
                    put("windowClass", entry.windowClass)
                    put("windowType", entry.windowType)
                    put("eventType", entry.eventType)
                    put("detectionRule", entry.detectionRule)
                    put("reason", entry.reason)
                    put("strikeBefore", entry.strikeBefore)
                    put("strikeAfter", entry.strikeAfter)
                    put("actionTaken", entry.actionTaken)
                }
                list.add(obj)
                for (i in 0 until arr.length()) {
                    if (list.size >= DIAG_MAX_ENTRIES) break
                    arr.optJSONObject(i)?.let { list.add(it) }
                }
                val outArr = org.json.JSONArray()
                list.forEach { outArr.put(it) }
                prefs.edit().putString(DIAG_KEY_ENTRIES, outArr.toString()).commit()
            }
        }
    }

    fun getDiagnosticEntries(context: Context): List<TamperDiagnosticEntry> = synchronized(diagLock) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(DIAG_PREF_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(DIAG_KEY_ENTRIES, "[]") ?: "[]"
            val arr = org.json.JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        TamperDiagnosticEntry(
                            timestamp = o.optLong("timestamp", 0L),
                            packageName = o.optString("packageName", ""),
                            windowClass = o.optString("windowClass", ""),
                            windowType = o.optInt("windowType", -1),
                            eventType = o.optInt("eventType", 0),
                            detectionRule = o.optString("detectionRule", ""),
                            reason = o.optString("reason", ""),
                            strikeBefore = o.optInt("strikeBefore", 0),
                            strikeAfter = o.optInt("strikeAfter", 0),
                            actionTaken = o.optString("actionTaken", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun clearDiagnosticEntries(context: Context) = synchronized(diagLock) {
        runCatching {
            context.applicationContext.getSharedPreferences(DIAG_PREF_NAME, Context.MODE_PRIVATE)
                .edit().remove(DIAG_KEY_ENTRIES).commit()
        }
    }

    fun formatDiagnosticsForExport(context: Context): String {
        val entries = getDiagnosticEntries(context)
        val sb = StringBuilder()
        sb.appendLine("Blocker Tamper Diagnostics")
        sb.appendLine("Device: ${Build.BRAND} ${Build.MODEL}")
        sb.appendLine("Android SDK: ${Build.VERSION.SDK_INT}")
        sb.appendLine("App Version: v1.0.7.3")
        sb.appendLine("Entries: ${entries.size}")
        sb.appendLine("---")
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        for (e in entries) {
            val ts = fmt.format(java.util.Date(e.timestamp))
            sb.appendLine("[$ts] pkg=${e.packageName} cls=${e.windowClass} winType=${e.windowType} ev=${e.eventType} rule=${e.detectionRule} strike=${e.strikeBefore}->${e.strikeAfter} action=${e.actionTaken} reason=${e.reason}")
        }
        return sb.toString().trimEnd()
    }

    fun formatRemainingMinutesCompact(remainingMs: Long): String {
        val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        return if (mins > 0L) {
            "${mins}m"
        } else {
            "${totalSec}s"
        }
    }
}

package com.blocker.engine.tamper

import android.content.Context
import android.os.SystemClock
import com.blocker.MonotonicClockGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessibilityPauseSnapshot(
    val allowTempPauseOptIn: Boolean = false,
    val hasDecidedOptIn: Boolean = false,
    val pauseUntilEpochMs: Long = 0L,
    val isAwaitingReEnable: Boolean = false
) {
    fun isPausedNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        AccessibilityPauseState.isFilteringPausedMemory || pauseUntilEpochMs > nowMs

    fun isGuardRequired(nowMs: Long = System.currentTimeMillis()): Boolean =
        isPausedNow(nowMs) || isAwaitingReEnable
}

object AccessibilityPauseState {
    private const val PREF_NAME = "blocker_accessibility_pause_state"
    private const val KEY_OPT_IN = "allow_temp_pause_opt_in"
    private const val KEY_HAS_DECIDED = "has_decided_temp_pause_opt_in"
    private const val KEY_PAUSE_UNTIL = "pause_until_epoch_ms"
    private const val KEY_AWAITING_REENABLE = "is_awaiting_reenable"

    const val FILTERING_PAUSE_TIMER_ID = "filtering_pause_10m"
    const val PAUSE_DURATION_MS = 10L * 60L * 1000L // Exactly 10 minutes
    private const val REENABLE_SETTINGS_WINDOW_MS = 30_000L

    @Volatile
    var isFilteringPausedMemory: Boolean = false
        private set

    @Volatile
    private var reEnableFlowGraceUntilElapsedMs: Long = 0L

    private val _stateFlow = MutableStateFlow(AccessibilityPauseSnapshot())
    val stateFlow: StateFlow<AccessibilityPauseSnapshot> = _stateFlow.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): AccessibilityPauseSnapshot {
        val remMs = MonotonicClockGuard.getRemainingMs(context, FILTERING_PAUSE_TIMER_ID)
        val p = prefs(context)
        val storedUntil = p.getLong(KEY_PAUSE_UNTIL, 0L)
        val effectiveUntil = if (remMs > 0L) System.currentTimeMillis() + remMs else 0L
        if (remMs <= 0L && storedUntil > 0L) {
            p.edit().putLong(KEY_PAUSE_UNTIL, 0L).commit()
        }
        isFilteringPausedMemory = remMs > 0L
        val snap = AccessibilityPauseSnapshot(
            allowTempPauseOptIn = p.getBoolean(KEY_OPT_IN, false),
            hasDecidedOptIn = p.getBoolean(KEY_HAS_DECIDED, false),
            pauseUntilEpochMs = effectiveUntil,
            isAwaitingReEnable = p.getBoolean(KEY_AWAITING_REENABLE, false)
        )
        _stateFlow.value = snap
        return snap
    }

    fun isPausedNow(context: Context): Boolean {
        val remMs = MonotonicClockGuard.getRemainingMs(context, FILTERING_PAUSE_TIMER_ID)
        val active = remMs > 0L
        if (isFilteringPausedMemory != active) {
            isFilteringPausedMemory = active
            load(context)
        }
        return active
    }

    fun getRemainingPauseMs(context: Context): Long {
        val remMs = MonotonicClockGuard.getRemainingMs(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = remMs > 0L
        return remMs
    }

    fun setOptIn(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_OPT_IN, enabled).commit()
        load(context)
    }

    fun finalizeOptInDecision(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_OPT_IN, enabled)
            .putBoolean(KEY_HAS_DECIDED, true)
            .commit()
        load(context)
    }

    fun startTenMinutePause(context: Context): Long {
        val projectedWallMs = MonotonicClockGuard.startTimer(
            context,
            FILTERING_PAUSE_TIMER_ID,
            PAUSE_DURATION_MS
        )
        isFilteringPausedMemory = true
        reEnableFlowGraceUntilElapsedMs = 0L
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, projectedWallMs)
            .putBoolean(KEY_AWAITING_REENABLE, false)
            .commit()
        load(context)
        return projectedWallMs
    }

    fun markPauseExpiredAwaitingReEnable(context: Context) {
        MonotonicClockGuard.cancelTimer(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = false
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, 0L)
            .putBoolean(KEY_AWAITING_REENABLE, false)
            .commit()
        load(context)
    }

    fun clearAllOnAccessibilityReconnected(context: Context) {
        MonotonicClockGuard.cancelTimer(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = false
        reEnableFlowGraceUntilElapsedMs = 0L
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, 0L)
            .putBoolean(KEY_AWAITING_REENABLE, false)
            .commit()
        load(context)
    }

    fun beginReEnableSettingsWindow() {
        reEnableFlowGraceUntilElapsedMs =
            SystemClock.elapsedRealtime() + REENABLE_SETTINGS_WINDOW_MS
    }

    fun isInsideReEnableSettingsWindow(): Boolean =
        SystemClock.elapsedRealtime() < reEnableFlowGraceUntilElapsedMs
}

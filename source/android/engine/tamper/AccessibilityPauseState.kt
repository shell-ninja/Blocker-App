package com.blocker.engine.tamper

import android.content.Context
import android.os.SystemClock
import com.blocker.MonotonicClockGuard
import com.blocker.ProtectionStateCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessibilityPauseSnapshot(
    val allowTempPauseOptIn: Boolean = false,
    val hasDecidedOptIn: Boolean = false,
    val pauseUntilEpochMs: Long = 0L,
    val filteringPauseAnchor: Long = 0L,
    val isAwaitingReEnable: Boolean = false
) {
    fun isPausedNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        filteringPauseAnchor > 0L && pauseUntilEpochMs > nowMs && AccessibilityPauseState.isFilteringPausedMemory

    fun isGuardRequired(nowMs: Long = System.currentTimeMillis()): Boolean =
        isPausedNow(nowMs) || isAwaitingReEnable
}

object AccessibilityPauseState {
    private const val PREF_NAME = "blocker_accessibility_pause_state"
    private const val KEY_OPT_IN = "allow_temp_pause_opt_in"
    private const val KEY_HAS_DECIDED = "has_decided_temp_pause_opt_in"
    private const val KEY_PAUSE_UNTIL = "pause_until_epoch_ms"
    private const val KEY_PAUSE_ANCHOR = "filtering_pause_anchor_ms"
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

    private fun resolveExplicitAnchorMs(context: Context, storedAnchor: Long): Long {
        if (!MonotonicClockGuard.hasExplicitPauseAnchor(context, FILTERING_PAUSE_TIMER_ID)) {
            return 0L
        }
        val guardAnchor = MonotonicClockGuard.getTimerAnchorMs(context, FILTERING_PAUSE_TIMER_ID)
        return if (storedAnchor > 0L) storedAnchor else guardAnchor
    }

    fun load(context: Context): AccessibilityPauseSnapshot {
        val p = prefs(context)
        val storedAnchor = p.getLong(KEY_PAUSE_ANCHOR, 0L)
        val filteringPauseAnchor = resolveExplicitAnchorMs(context, storedAnchor)
        val remMs = if (filteringPauseAnchor > 0L) {
            MonotonicClockGuard.remainingPauseMs(context, FILTERING_PAUSE_TIMER_ID)
        } else {
            0L
        }
        val isPaused = filteringPauseAnchor > 0L && remMs > 0L
        val storedUntil = p.getLong(KEY_PAUSE_UNTIL, 0L)
        val effectiveUntil = if (isPaused) System.currentTimeMillis() + remMs else 0L
        if (!isPaused && (storedUntil > 0L || storedAnchor > 0L)) {
            p.edit().putLong(KEY_PAUSE_UNTIL, 0L).putLong(KEY_PAUSE_ANCHOR, 0L).commit()
            ProtectionStateCache.setFilteringPauseDeadline(context, 0L)
        } else if (isPaused) {
            ProtectionStateCache.setFilteringPauseDeadline(context, effectiveUntil)
        }
        isFilteringPausedMemory = isPaused
        val snap = AccessibilityPauseSnapshot(
            allowTempPauseOptIn = p.getBoolean(KEY_OPT_IN, false),
            hasDecidedOptIn = p.getBoolean(KEY_HAS_DECIDED, false),
            pauseUntilEpochMs = effectiveUntil,
            filteringPauseAnchor = if (isPaused) filteringPauseAnchor else 0L,
            isAwaitingReEnable = p.getBoolean(KEY_AWAITING_REENABLE, false)
        )
        _stateFlow.value = snap
        return snap
    }

    fun isPausedNow(context: Context): Boolean {
        val filteringPauseAnchor = resolveExplicitAnchorMs(
            context,
            prefs(context).getLong(KEY_PAUSE_ANCHOR, 0L)
        )
        val remMs = if (filteringPauseAnchor > 0L) {
            MonotonicClockGuard.remainingPauseMs(context, FILTERING_PAUSE_TIMER_ID)
        } else {
            0L
        }
        val active = filteringPauseAnchor > 0L && remMs > 0L
        if (isFilteringPausedMemory != active || (!active && filteringPauseAnchor > 0L)) {
            isFilteringPausedMemory = active
            load(context)
        }
        return active
    }

    fun getRemainingPauseMs(context: Context): Long {
        val filteringPauseAnchor = resolveExplicitAnchorMs(
            context,
            prefs(context).getLong(KEY_PAUSE_ANCHOR, 0L)
        )
        if (filteringPauseAnchor <= 0L) {
            isFilteringPausedMemory = false
            return 0L
        }
        val remMs = MonotonicClockGuard.remainingPauseMs(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = remMs > 0L
        if (remMs <= 0L) {
            prefs(context).edit().putLong(KEY_PAUSE_ANCHOR, 0L).putLong(KEY_PAUSE_UNTIL, 0L).apply()
            ProtectionStateCache.setFilteringPauseDeadline(context, 0L)
        }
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
        val anchorMs = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        isFilteringPausedMemory = true
        reEnableFlowGraceUntilElapsedMs = 0L
        ProtectionStateCache.setFilteringPauseDeadline(context, projectedWallMs)
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, projectedWallMs)
            .putLong(KEY_PAUSE_ANCHOR, anchorMs)
            .putBoolean(KEY_AWAITING_REENABLE, false)
            .commit()
        load(context)
        return projectedWallMs
    }

    fun markPauseExpiredAwaitingReEnable(context: Context) {
        MonotonicClockGuard.cancelTimer(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = false
        ProtectionStateCache.setFilteringPauseDeadline(context, 0L)
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, 0L)
            .putLong(KEY_PAUSE_ANCHOR, 0L)
            .putBoolean(KEY_AWAITING_REENABLE, false)
            .commit()
        load(context)
    }

    fun clearAllOnAccessibilityReconnected(context: Context) {
        MonotonicClockGuard.cancelTimer(context, FILTERING_PAUSE_TIMER_ID)
        isFilteringPausedMemory = false
        reEnableFlowGraceUntilElapsedMs = 0L
        ProtectionStateCache.setFilteringPauseDeadline(context, 0L)
        prefs(context).edit()
            .putLong(KEY_PAUSE_UNTIL, 0L)
            .putLong(KEY_PAUSE_ANCHOR, 0L)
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

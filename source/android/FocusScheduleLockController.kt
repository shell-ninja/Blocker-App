package com.blocker

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/**
 * Enforces an on-demand per-schedule monotonic unlock cooldown (24 hours in Release,
 * 5 seconds in Debug) that begins ONLY when the user attempts to edit, pause/toggle OFF,
 * or remove a protected Focus schedule, while always allowing multiple schedules to be added
 * and kept active independently.
 */
object FocusScheduleLockController {

    private const val PREF_NAME = "blocker_sync_state"
    private const val LEGACY_GLOBAL_LOCK_KEY = "focus_schedule_lock_end_elapsed_ms"
    private const val LEGACY_GLOBAL_TIMER_ID = "focus_schedule_schedule_24h"
    private const val KEY_PREFIX_READY_ELAPSED = "schedule_unlock_ready_elapsed_ms_"
    private const val MONOTONIC_TIMER_PREFIX = "sched_unlock_cd_"

    enum class ScheduleLockState {
        PROTECTED,
        UNLOCK_PENDING,
        UNLOCKED_FOR_CHANGE
    }

    data class ScheduleUnlockStatus(
        val state: ScheduleLockState,
        val remainingMs: Long,
        val unlockReadyElapsedMs: Long
    )

    enum class MutationOutcome {
        STARTED_UNLOCK_COOLDOWN,
        REJECTED_PENDING,
        REJECTED_ACTIVE_SESSION,
        ALLOWED
    }

    interface PerScheduleLockStore {
        fun loadReadyElapsedMs(scheduleId: String): Long
        fun saveReadyElapsedMs(scheduleId: String, readyElapsedMs: Long)
        fun clear(scheduleId: String)
        fun onStartMonotonic(scheduleId: String, durationMs: Long) {}
        fun onCancelMonotonic(scheduleId: String) {}
        fun getMonotonicRemainingMs(scheduleId: String): Long? = null
    }

    class InMemoryPerScheduleLockStore : PerScheduleLockStore {
        private val readyMap = mutableMapOf<String, Long>()
        override fun loadReadyElapsedMs(scheduleId: String): Long = readyMap[scheduleId] ?: 0L
        override fun saveReadyElapsedMs(scheduleId: String, readyElapsedMs: Long) {
            readyMap[scheduleId] = readyElapsedMs
        }
        override fun clear(scheduleId: String) {
            readyMap.remove(scheduleId)
        }
    }

    private class PrefsPerScheduleLockStore(private val appCtx: Context) : PerScheduleLockStore {
        private val prefs: SharedPreferences
            get() = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        override fun loadReadyElapsedMs(scheduleId: String): Long =
            prefs.getLong("$KEY_PREFIX_READY_ELAPSED$scheduleId", 0L)

        override fun saveReadyElapsedMs(scheduleId: String, readyElapsedMs: Long) {
            prefs.edit().putLong("$KEY_PREFIX_READY_ELAPSED$scheduleId", readyElapsedMs).commit()
        }

        override fun clear(scheduleId: String) {
            prefs.edit().remove("$KEY_PREFIX_READY_ELAPSED$scheduleId").commit()
            MonotonicClockGuard.cancelTimer(appCtx, "$MONOTONIC_TIMER_PREFIX$scheduleId")
        }

        override fun onStartMonotonic(scheduleId: String, durationMs: Long) {
            MonotonicClockGuard.startTimer(appCtx, "$MONOTONIC_TIMER_PREFIX$scheduleId", durationMs)
        }

        override fun onCancelMonotonic(scheduleId: String) {
            MonotonicClockGuard.cancelTimer(appCtx, "$MONOTONIC_TIMER_PREFIX$scheduleId")
        }

        override fun getMonotonicRemainingMs(scheduleId: String): Long? {
            val timerId = "$MONOTONIC_TIMER_PREFIX$scheduleId"
            if (!MonotonicClockGuard.hasTimer(appCtx, timerId)) return null
            return MonotonicClockGuard.getRemainingMs(appCtx, timerId)
        }
    }

    class Engine(private val store: PerScheduleLockStore) {
        private val lock = Any()

        fun scheduleStatus(scheduleId: String, nowElapsedMs: Long): ScheduleUnlockStatus = synchronized(lock) {
            val storedReady = store.loadReadyElapsedMs(scheduleId)
            if (storedReady <= 0L) {
                return@synchronized ScheduleUnlockStatus(
                    state = ScheduleLockState.PROTECTED,
                    remainingMs = 0L,
                    unlockReadyElapsedMs = 0L
                )
            }
            val monRem = store.getMonotonicRemainingMs(scheduleId)
            if (monRem != null) {
                if (monRem > 0L) {
                    val syncedReady = nowElapsedMs + monRem
                    if (syncedReady != storedReady) {
                        store.saveReadyElapsedMs(scheduleId, syncedReady)
                    }
                    return@synchronized ScheduleUnlockStatus(
                        state = ScheduleLockState.UNLOCK_PENDING,
                        remainingMs = monRem,
                        unlockReadyElapsedMs = syncedReady
                    )
                }
                return@synchronized ScheduleUnlockStatus(
                    state = ScheduleLockState.UNLOCKED_FOR_CHANGE,
                    remainingMs = 0L,
                    unlockReadyElapsedMs = storedReady
                )
            }
            val rem = (storedReady - nowElapsedMs).coerceAtLeast(0L)
            if (rem > 0L) {
                ScheduleUnlockStatus(
                    state = ScheduleLockState.UNLOCK_PENDING,
                    remainingMs = rem,
                    unlockReadyElapsedMs = storedReady
                )
            } else {
                ScheduleUnlockStatus(
                    state = ScheduleLockState.UNLOCKED_FOR_CHANGE,
                    remainingMs = 0L,
                    unlockReadyElapsedMs = storedReady
                )
            }
        }

        /**
         * Enters UNLOCK_PENDING if the schedule is currently PROTECTED. Does NOT reset an already
         * running timer or clear an already UNLOCKED_FOR_CHANGE state.
         */
        fun requestUnlockIfProtected(
            scheduleId: String,
            isDebugBuild: Boolean,
            nowElapsedMs: Long
        ): ScheduleUnlockStatus = synchronized(lock) {
            val current = scheduleStatus(scheduleId, nowElapsedMs)
            if (current.state != ScheduleLockState.PROTECTED) {
                return@synchronized current
            }
            val durMs = BuildPolicyConfig.focusScheduleLockDurationMs(isDebugBuild)
            val readyMs = nowElapsedMs + durMs
            store.saveReadyElapsedMs(scheduleId, readyMs)
            store.onStartMonotonic(scheduleId, durMs)
            ScheduleUnlockStatus(
                state = ScheduleLockState.UNLOCK_PENDING,
                remainingMs = durMs,
                unlockReadyElapsedMs = readyMs
            )
        }

        /**
         * Guards any attempt to edit, pause/disable, or delete an existing schedule:
         * - PROTECTED -> starts UNLOCK_PENDING timer and rejects the immediate change.
         * - UNLOCK_PENDING -> rejects without resetting the timer.
         * - UNLOCKED_FOR_CHANGE -> allows ONLY when this schedule's Focus session is not actively running.
         */
        fun attemptMutation(
            scheduleId: String,
            isDebugBuild: Boolean,
            nowElapsedMs: Long,
            isThisScheduleActiveNow: Boolean = false
        ): MutationOutcome = synchronized(lock) {
            val current = scheduleStatus(scheduleId, nowElapsedMs)
            when (current.state) {
                ScheduleLockState.PROTECTED -> {
                    val durMs = BuildPolicyConfig.focusScheduleLockDurationMs(isDebugBuild)
                    val readyMs = nowElapsedMs + durMs
                    store.saveReadyElapsedMs(scheduleId, readyMs)
                    store.onStartMonotonic(scheduleId, durMs)
                    MutationOutcome.STARTED_UNLOCK_COOLDOWN
                }
                ScheduleLockState.UNLOCK_PENDING -> MutationOutcome.REJECTED_PENDING
                ScheduleLockState.UNLOCKED_FOR_CHANGE -> {
                    if (isThisScheduleActiveNow) {
                        MutationOutcome.REJECTED_ACTIVE_SESSION
                    } else {
                        MutationOutcome.ALLOWED
                    }
                }
            }
        }

        fun cancelUnlockRequest(scheduleId: String) = synchronized(lock) {
            store.clear(scheduleId)
            store.onCancelMonotonic(scheduleId)
        }

        fun clearAfterCompletedChange(scheduleId: String) = synchronized(lock) {
            store.clear(scheduleId)
            store.onCancelMonotonic(scheduleId)
        }
    }

    fun getScheduleStatus(
        context: Context,
        scheduleId: String,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): ScheduleUnlockStatus = Engine(PrefsPerScheduleLockStore(context.applicationContext))
        .scheduleStatus(scheduleId, nowElapsedMs)

    fun requestUnlockIfProtected(
        context: Context,
        scheduleId: String,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): ScheduleUnlockStatus = Engine(PrefsPerScheduleLockStore(context.applicationContext))
        .requestUnlockIfProtected(
            scheduleId = scheduleId,
            isDebugBuild = BuildConfig.DEBUG,
            nowElapsedMs = nowElapsedMs
        )

    fun attemptMutation(
        context: Context,
        scheduleId: String,
        isThisScheduleActiveNow: Boolean = false,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): MutationOutcome = Engine(PrefsPerScheduleLockStore(context.applicationContext))
        .attemptMutation(
            scheduleId = scheduleId,
            isDebugBuild = BuildConfig.DEBUG,
            nowElapsedMs = nowElapsedMs,
            isThisScheduleActiveNow = isThisScheduleActiveNow
        )

    fun cancelUnlockRequest(context: Context, scheduleId: String) {
        Engine(PrefsPerScheduleLockStore(context.applicationContext)).cancelUnlockRequest(scheduleId)
    }

    fun clearAfterCompletedChange(context: Context, scheduleId: String) {
        Engine(PrefsPerScheduleLockStore(context.applicationContext)).clearAfterCompletedChange(scheduleId)
    }

    fun clearLegacyGlobalLock(context: Context) {
        val appCtx = context.applicationContext
        val p = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (p.contains(LEGACY_GLOBAL_LOCK_KEY)) {
            p.edit().remove(LEGACY_GLOBAL_LOCK_KEY).commit()
        }
        MonotonicClockGuard.cancelTimer(appCtx, LEGACY_GLOBAL_TIMER_ID)
    }
}

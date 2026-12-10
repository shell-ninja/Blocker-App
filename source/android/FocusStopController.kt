package com.blocker

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.time.LocalDateTime

/**
 * Coordinates the "Stop Focus Mode" waiting timer and guarantees synchronous, automatic
 * termination the instant the monotonic deadline completes, including recording per-window
 * schedule skips so a stopped schedule never restarts Focus Mode seconds later while staying
 * enabled for all future occurrences and leaving Stage 4 Penalty Focus untouched.
 */
object FocusStopController {

    private const val PREF_NAME = "blocker_sync_state"
    private const val KEY_STOP_WAIT_DEADLINE_ELAPSED = "focus_stop_wait_deadline_elapsed_ms"
    private const val KEY_GLOBAL_SCHED_SKIP_UNTIL_ELAPSED = "focus_schedule_skipped_until_ms"
    private const val KEY_PREFIX_SCHED_SKIP_ELAPSED = "focus_sched_skip_elapsed_"
    const val MONOTONIC_STOP_WAIT_TIMER_ID = "pending_focus_unlock"

    interface StopStore {
        fun loadStopWaitDeadlineElapsedMs(): Long
        fun saveStopWaitDeadlineElapsedMs(deadlineElapsedMs: Long)
        fun loadManualFocusActiveNow(): Boolean
        fun clearManualFocusNow()
        fun saveGlobalScheduleSkippedUntilMs(untilElapsedMs: Long)
        fun loadGlobalScheduleSkippedUntilMs(): Long
        fun loadScheduleSkippedUntilElapsedMs(scheduleId: String): Long
        fun saveScheduleSkippedUntilElapsedMs(scheduleId: String, untilElapsedMs: Long)
        fun clearScheduleSkip(scheduleId: String)
        fun onStartStopWaitMonotonic(durationMs: Long) {}
        fun onCancelStopWaitMonotonic() {}
        fun getStopWaitMonotonicRemainingMs(): Long? = null
    }

    class InMemoryStopStore(
        var manualFocusActive: Boolean = false
    ) : StopStore {
        private var deadlineElapsedMs: Long = 0L
        private var globalSkipUntilElapsedMs: Long = 0L
        private val schedSkips = mutableMapOf<String, Long>()

        override fun loadStopWaitDeadlineElapsedMs(): Long = deadlineElapsedMs
        override fun saveStopWaitDeadlineElapsedMs(deadlineElapsedMs: Long) {
            this.deadlineElapsedMs = deadlineElapsedMs
        }
        override fun loadManualFocusActiveNow(): Boolean = manualFocusActive
        override fun clearManualFocusNow() {
            manualFocusActive = false
        }
        override fun saveGlobalScheduleSkippedUntilMs(untilElapsedMs: Long) {
            globalSkipUntilElapsedMs = untilElapsedMs
        }
        override fun loadGlobalScheduleSkippedUntilMs(): Long = globalSkipUntilElapsedMs
        override fun loadScheduleSkippedUntilElapsedMs(scheduleId: String): Long =
            schedSkips[scheduleId] ?: 0L
        override fun saveScheduleSkippedUntilElapsedMs(scheduleId: String, untilElapsedMs: Long) {
            schedSkips[scheduleId] = untilElapsedMs
        }
        override fun clearScheduleSkip(scheduleId: String) {
            schedSkips.remove(scheduleId)
        }
    }

    private class PrefsStopStore(private val appCtx: Context) : StopStore {
        private val syncPrefs: SharedPreferences
            get() = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        override fun loadStopWaitDeadlineElapsedMs(): Long =
            syncPrefs.getLong(KEY_STOP_WAIT_DEADLINE_ELAPSED, 0L)

        override fun saveStopWaitDeadlineElapsedMs(deadlineElapsedMs: Long) {
            val ed = syncPrefs.edit()
            if (deadlineElapsedMs <= 0L) {
                ed.remove(KEY_STOP_WAIT_DEADLINE_ELAPSED)
            } else {
                ed.putLong(KEY_STOP_WAIT_DEADLINE_ELAPSED, deadlineElapsedMs)
            }
            ed.commit()
        }

        override fun loadManualFocusActiveNow(): Boolean {
            val fUntil = BlockerStore.focusUntil(appCtx)
            return fUntil > 0L && BlockerStore.getTimerRemainingMs(appCtx, "focus_until", fUntil, 30L * BlockerStore.DAY_MS) > 0L
        }

        override fun clearManualFocusNow() {
            MonotonicClockGuard.cancelTimer(appCtx, "focus_until")
            BlockerStore.prefs(appCtx).edit().putLong("focus_until", 0L).commit()
            MonotonicClockGuard.cancelTimer(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID)
            BlockerStore.prefs(appCtx).edit().remove(MONOTONIC_STOP_WAIT_TIMER_ID).commit()
            BlockerStore.updateIntegrityHmac(appCtx)
        }

        override fun saveGlobalScheduleSkippedUntilMs(untilElapsedMs: Long) {
            val ed = syncPrefs.edit()
            if (untilElapsedMs <= 0L) {
                ed.remove(KEY_GLOBAL_SCHED_SKIP_UNTIL_ELAPSED)
            } else {
                ed.putLong(KEY_GLOBAL_SCHED_SKIP_UNTIL_ELAPSED, untilElapsedMs)
            }
            ed.commit()
        }

        override fun loadGlobalScheduleSkippedUntilMs(): Long =
            syncPrefs.getLong(KEY_GLOBAL_SCHED_SKIP_UNTIL_ELAPSED, 0L)

        override fun loadScheduleSkippedUntilElapsedMs(scheduleId: String): Long =
            syncPrefs.getLong("$KEY_PREFIX_SCHED_SKIP_ELAPSED$scheduleId", 0L)

        override fun saveScheduleSkippedUntilElapsedMs(scheduleId: String, untilElapsedMs: Long) {
            syncPrefs.edit().putLong("$KEY_PREFIX_SCHED_SKIP_ELAPSED$scheduleId", untilElapsedMs).commit()
        }

        override fun clearScheduleSkip(scheduleId: String) {
            syncPrefs.edit().remove("$KEY_PREFIX_SCHED_SKIP_ELAPSED$scheduleId").commit()
        }

        override fun onStartStopWaitMonotonic(durationMs: Long) {
            val projected = MonotonicClockGuard.startTimer(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID, durationMs)
            BlockerStore.prefs(appCtx).edit().putLong(MONOTONIC_STOP_WAIT_TIMER_ID, projected).commit()
            BlockerStore.updateIntegrityHmac(appCtx)
        }

        override fun onCancelStopWaitMonotonic() {
            MonotonicClockGuard.cancelTimer(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID)
            BlockerStore.prefs(appCtx).edit().remove(MONOTONIC_STOP_WAIT_TIMER_ID).commit()
            BlockerStore.updateIntegrityHmac(appCtx)
        }

        override fun getStopWaitMonotonicRemainingMs(): Long? {
            if (!MonotonicClockGuard.hasTimer(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID)) return null
            return MonotonicClockGuard.getRemainingMs(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID)
        }
    }

    class Engine(private val store: StopStore) {
        private val lock = Any()

        fun startStopWait(nowElapsedMs: Long, waitDurationMs: Long): Long = synchronized(lock) {
            val existingRem = stopWaitRemainingMs(nowElapsedMs)
            if (existingRem > 0L) {
                return@synchronized existingRem
            }
            val safeDur = waitDurationMs.coerceAtLeast(1_000L)
            val deadline = nowElapsedMs + safeDur
            store.saveStopWaitDeadlineElapsedMs(deadline)
            store.onStartStopWaitMonotonic(safeDur)
            safeDur
        }

        fun isStopWaitPending(nowElapsedMs: Long): Boolean = stopWaitRemainingMs(nowElapsedMs) > 0L

        fun stopWaitRemainingMs(nowElapsedMs: Long): Long = synchronized(lock) {
            val deadline = store.loadStopWaitDeadlineElapsedMs()
            if (deadline <= 0L) return@synchronized 0L
            val monRem = store.getStopWaitMonotonicRemainingMs()
            if (monRem != null) {
                if (monRem > 0L) {
                    val synced = nowElapsedMs + monRem
                    if (synced != deadline) {
                        store.saveStopWaitDeadlineElapsedMs(synced)
                    }
                }
                return@synchronized monRem.coerceAtLeast(0L)
            }
            return@synchronized (deadline - nowElapsedMs).coerceAtLeast(0L)
        }

        fun cancelStopWait() = synchronized(lock) {
            store.saveStopWaitDeadlineElapsedMs(0L)
            store.onCancelStopWaitMonotonic()
        }

        /**
         * Immediately terminates normal Focus Mode (manual timer + skipping currently matching
         * schedule windows until their end time) without ever affecting Stage 4 Penalty Focus.
         */
        fun completeStopFocusNow(
            nowElapsedMs: Long,
            matchingActiveSchedulesRemainingMs: Map<String, Long> = emptyMap()
        ) = synchronized(lock) {
            store.saveStopWaitDeadlineElapsedMs(0L)
            store.onCancelStopWaitMonotonic()
            store.clearManualFocusNow()

            var maxWindowSkipUntil = store.loadGlobalScheduleSkippedUntilMs()
            for ((schedId, remMs) in matchingActiveSchedulesRemainingMs) {
                if (remMs > 0L) {
                    val skipUntil = nowElapsedMs + remMs
                    val prev = store.loadScheduleSkippedUntilElapsedMs(schedId)
                    if (skipUntil > prev) {
                        store.saveScheduleSkippedUntilElapsedMs(schedId, skipUntil)
                    }
                    if (skipUntil > maxWindowSkipUntil) {
                        maxWindowSkipUntil = skipUntil
                    }
                }
            }
            if (maxWindowSkipUntil > nowElapsedMs) {
                store.saveGlobalScheduleSkippedUntilMs(maxWindowSkipUntil)
            }
        }

        /**
         * If a pending "Stop focus mode" wait deadline has been reached, synchronously ends
         * Focus Mode and returns true. Never expires while still inside the waiting period.
         */
        fun reconcileIfExpired(
            nowElapsedMs: Long,
            matchingActiveSchedulesRemainingMsProvider: () -> Map<String, Long> = { emptyMap() }
        ): Boolean = synchronized(lock) {
            val deadline = store.loadStopWaitDeadlineElapsedMs()
            if (deadline <= 0L) return@synchronized false
            val rem = stopWaitRemainingMs(nowElapsedMs)
            if (rem > 0L) return@synchronized false

            completeStopFocusNow(
                nowElapsedMs = nowElapsedMs,
                matchingActiveSchedulesRemainingMs = matchingActiveSchedulesRemainingMsProvider()
            )
            true
        }

        fun isScheduleSkippedNow(scheduleId: String, nowElapsedMs: Long): Boolean = synchronized(lock) {
            val skipUntil = store.loadScheduleSkippedUntilElapsedMs(scheduleId)
            if (skipUntil <= 0L) return@synchronized false
            if (nowElapsedMs >= skipUntil) {
                store.clearScheduleSkip(scheduleId)
                val globalUntil = store.loadGlobalScheduleSkippedUntilMs()
                if (globalUntil > 0L && nowElapsedMs >= globalUntil) {
                    store.saveGlobalScheduleSkippedUntilMs(0L)
                }
                return@synchronized false
            }
            true
        }

        fun isNormalFocusActive(
            nowElapsedMs: Long,
            matchingActiveSchedulesRemainingMs: Map<String, Long>,
            isPrayerActiveNow: Boolean = false
        ): Boolean = synchronized(lock) {
            reconcileIfExpired(nowElapsedMs) { matchingActiveSchedulesRemainingMs }
            if (store.loadManualFocusActiveNow()) return@synchronized true
            for ((schedId, remMs) in matchingActiveSchedulesRemainingMs) {
                if (remMs > 0L && !isScheduleSkippedNow(schedId, nowElapsedMs)) {
                    return@synchronized true
                }
            }
            isPrayerActiveNow
        }
    }

    private fun currentRunningSchedulesRemainingMap(
        context: Context,
        nowDateTime: LocalDateTime = LocalDateTime.now()
    ): Map<String, Long> {
        val schedules = BlockerStore.schedules(context)
        val map = LinkedHashMap<String, Long>()
        for (s in schedules) {
            if (s.enabled && s.isRunningAt(nowDateTime)) {
                val rem = s.getRemainingMillisNow(nowDateTime).coerceAtLeast(1_000L)
                map[s.id] = rem
            }
        }
        return map
    }

    fun startStopWait(
        context: Context,
        waitDurationMs: Long = BlockerStore.delayMs(context),
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Long = Engine(PrefsStopStore(context.applicationContext)).startStopWait(nowElapsedMs, waitDurationMs)

    fun getStopWaitRemainingMs(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Long {
        val appCtx = context.applicationContext
        val store = PrefsStopStore(appCtx)
        val engine = Engine(store)
        val rem = engine.stopWaitRemainingMs(nowElapsedMs)
        if (rem > 0L) return rem
        // Fallback for any legacy pending_focus_unlock key present before upgrade
        val legacy = BlockerStore.pendingFocusUnlockUntil(appCtx)
        if (legacy > 0L) {
            val legRem = BlockerStore.getTimerRemainingMs(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID, legacy)
            if (legRem > 0L) {
                store.saveStopWaitDeadlineElapsedMs(nowElapsedMs + legRem)
                return legRem
            }
        }
        return 0L
    }

    fun isStopWaitPending(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean = getStopWaitRemainingMs(context, nowElapsedMs) > 0L

    fun cancelStopWait(context: Context) {
        Engine(PrefsStopStore(context.applicationContext)).cancelStopWait()
    }

    fun completeStopFocusNow(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val appCtx = context.applicationContext
        val map = currentRunningSchedulesRemainingMap(appCtx)
        Engine(PrefsStopStore(appCtx)).completeStopFocusNow(nowElapsedMs, map)
        FocusNotificationManager.onSessionCancelled(appCtx)
    }

    fun reconcileIfExpired(
        context: Context,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val appCtx = context.applicationContext
        val store = PrefsStopStore(appCtx)
        val engine = Engine(store)
        // Migrate legacy pending_focus_unlock into sync deadline if needed
        if (store.loadStopWaitDeadlineElapsedMs() <= 0L) {
            val legacy = BlockerStore.pendingFocusUnlockUntil(appCtx)
            if (legacy > 0L) {
                val rem = BlockerStore.getTimerRemainingMs(appCtx, MONOTONIC_STOP_WAIT_TIMER_ID, legacy)
                store.saveStopWaitDeadlineElapsedMs(nowElapsedMs + rem)
            }
        }
        val didExpire = engine.reconcileIfExpired(nowElapsedMs) {
            currentRunningSchedulesRemainingMap(appCtx)
        }
        if (didExpire) {
            FocusNotificationManager.onSessionCancelled(appCtx)
        }
        return didExpire
    }

    fun isScheduleSkippedNow(
        context: Context,
        scheduleId: String,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean = Engine(PrefsStopStore(context.applicationContext))
        .isScheduleSkippedNow(scheduleId, nowElapsedMs)

    fun clearScheduleSkip(context: Context, scheduleId: String) {
        PrefsStopStore(context.applicationContext).clearScheduleSkip(scheduleId)
    }
}

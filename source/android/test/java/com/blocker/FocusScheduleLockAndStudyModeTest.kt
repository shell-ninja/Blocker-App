package com.blocker

import com.blocker.FocusScheduleLockController.MutationOutcome
import com.blocker.FocusScheduleLockController.ScheduleLockState
import com.blocker.StudyModeEmergencyState.HOLD_TO_END_STUDY_DURATION_MS
import com.blocker.StudyModeEmergencyState.StudyForegroundDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusScheduleLockAndStudyModeTest {

    private data class SimFocusEnv(
        val schedules: MutableList<FocusSchedule> = mutableListOf(),
        var activeManualFocusEndMs: Long = 0L,
        val lockEngine: FocusScheduleLockController.Engine =
            FocusScheduleLockController.Engine(FocusScheduleLockController.InMemoryPerScheduleLockStore())
    ) {
        fun addSchedule(id: String, label: String, startMin: Int = 60, endMin: Int = 180) {
            schedules.add(
                FocusSchedule(
                    id = id,
                    label = label,
                    startMin = startMin,
                    endMin = endMin,
                    enabled = true
                )
            )
        }

        fun tryEdit(id: String, newLabel: String, isDebug: Boolean, nowMs: Long, isRunning: Boolean = false): MutationOutcome {
            val outcome = lockEngine.attemptMutation(id, isDebug, nowMs, isRunning)
            if (outcome == MutationOutcome.ALLOWED) {
                val idx = schedules.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    schedules[idx] = schedules[idx].copy(label = newLabel)
                    lockEngine.clearAfterCompletedChange(id)
                }
            }
            return outcome
        }

        fun tryPause(id: String, isDebug: Boolean, nowMs: Long, isRunning: Boolean = false): MutationOutcome {
            val outcome = lockEngine.attemptMutation(id, isDebug, nowMs, isRunning)
            if (outcome == MutationOutcome.ALLOWED) {
                val idx = schedules.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    schedules[idx] = schedules[idx].copy(enabled = false)
                    lockEngine.clearAfterCompletedChange(id)
                }
            }
            return outcome
        }

        fun tryDelete(id: String, isDebug: Boolean, nowMs: Long, isRunning: Boolean = false): MutationOutcome {
            val outcome = lockEngine.attemptMutation(id, isDebug, nowMs, isRunning)
            if (outcome == MutationOutcome.ALLOWED) {
                schedules.removeAll { it.id == id }
                lockEngine.clearAfterCompletedChange(id)
            }
            return outcome
        }

        fun reEnable(id: String) {
            val idx = schedules.indexOfFirst { it.id == id }
            if (idx >= 0) {
                schedules[idx] = schedules[idx].copy(enabled = true)
                lockEngine.clearAfterCompletedChange(id)
            }
        }
    }

    @Test
    fun multipleSchedulesCanBeAddedFreelyAndStartProtectedWithNoCountdown() {
        val env = SimFocusEnv()
        val t0 = 100_000L

        env.addSchedule("s1", "Morning Deep Work")
        env.addSchedule("s2", "Afternoon Reading")
        env.addSchedule("s3", "Night Detox")

        assertEquals(3, env.schedules.size)
        assertTrue(env.schedules.all { it.enabled })

        for (s in env.schedules) {
            val status = env.lockEngine.scheduleStatus(s.id, t0)
            assertEquals(ScheduleLockState.PROTECTED, status.state)
            assertEquals(0L, status.remainingMs)
        }
    }

    @Test
    fun editPauseOrDeleteOnProtectedStartsPerScheduleCooldownWithoutAffectingOthers() {
        val env = SimFocusEnv()
        env.addSchedule("s1", "Schedule 1")
        env.addSchedule("s2", "Schedule 2")
        env.addSchedule("s3", "Schedule 3")

        val t0 = 200_000L
        // Release build: attempting to pause s1 starts 24h cooldown without pausing s1
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryPause("s1", isDebug = false, nowMs = t0))
        assertTrue(env.schedules.first { it.id == "s1" }.enabled)

        val s1Pending = env.lockEngine.scheduleStatus("s1", t0)
        assertEquals(ScheduleLockState.UNLOCK_PENDING, s1Pending.state)
        assertEquals(24L * 60L * 60_000L, s1Pending.remainingMs)

        // s2 and s3 stay PROTECTED, and adding s4 while s1 is UNLOCK_PENDING still works
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s2", t0).state)
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s3", t0).state)
        env.addSchedule("s4", "Schedule 4")
        assertEquals(4, env.schedules.size)

        // Cancel returns s1 cleanly to PROTECTED
        env.lockEngine.cancelUnlockRequest("s1")
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s1", t0 + 1_000L).state)

        // Debug build: attempting edit on s2 starts 5s cooldown; deleting s3 starts 5s cooldown
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryEdit("s2", "Changed", isDebug = true, nowMs = t0))
        assertEquals("Schedule 2", env.schedules.first { it.id == "s2" }.label)
        assertEquals(BuildPolicyConfig.DEBUG_FOCUS_SCHEDULE_LOCK_DURATION_MS, env.lockEngine.scheduleStatus("s2", t0).remainingMs)

        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryDelete("s3", isDebug = true, nowMs = t0))
        assertNotNull(env.schedules.find { it.id == "s3" })
    }

    @Test
    fun rejectsDuringPendingCooldownAndUnlocksOnCompletionThenResetsState() {
        val env = SimFocusEnv()
        env.addSchedule("s1", "Morning")
        env.addSchedule("s2", "Evening")
        env.addSchedule("s3", "Late")

        val t0 = 50_000L
        val releaseDay = 24L * 60L * 60_000L

        // Enter UNLOCK_PENDING via delete request on s1
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryDelete("s1", isDebug = false, nowMs = t0))
        // Repeated attempts mid-window reject and never reset timer
        assertEquals(MutationOutcome.REJECTED_PENDING, env.tryEdit("s1", "Edited", isDebug = false, nowMs = t0 + 10_000L))
        assertEquals(MutationOutcome.REJECTED_PENDING, env.tryPause("s1", isDebug = false, nowMs = t0 + releaseDay - 1L))
        assertEquals(releaseDay - (t0 + releaseDay - 1L - t0), env.lockEngine.scheduleStatus("s1", t0 + releaseDay - 1L).remainingMs)

        // Once 24h finishes -> UNLOCKED_FOR_CHANGE
        val unlockedAt = t0 + releaseDay
        assertEquals(ScheduleLockState.UNLOCKED_FOR_CHANGE, env.lockEngine.scheduleStatus("s1", unlockedAt).state)

        // 1) Edit succeeds and resets state to PROTECTED
        assertEquals(MutationOutcome.ALLOWED, env.tryEdit("s1", "Morning Updated", isDebug = false, nowMs = unlockedAt))
        assertEquals("Morning Updated", env.schedules.first { it.id == "s1" }.label)
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s1", unlockedAt).state)

        // 2) Debug 5s flow for Pause -> Allowed -> Re-enable resets to PROTECTED
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryPause("s2", isDebug = true, nowMs = unlockedAt))
        assertEquals(MutationOutcome.REJECTED_PENDING, env.tryPause("s2", isDebug = true, nowMs = unlockedAt + 4_999L))
        assertEquals(MutationOutcome.ALLOWED, env.tryPause("s2", isDebug = true, nowMs = unlockedAt + 5_000L))
        assertFalse(env.schedules.first { it.id == "s2" }.enabled)
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s2", unlockedAt + 5_000L).state)
        env.reEnable("s2")
        assertTrue(env.schedules.first { it.id == "s2" }.enabled)
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s2", unlockedAt + 5_100L).state)

        // 3) Debug 5s flow for Delete -> removes s3 cleanly and clears key
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryDelete("s3", isDebug = true, nowMs = unlockedAt))
        assertEquals(MutationOutcome.ALLOWED, env.tryDelete("s3", isDebug = true, nowMs = unlockedAt + 5_000L))
        assertNull(env.schedules.find { it.id == "s3" })
        assertEquals(ScheduleLockState.PROTECTED, env.lockEngine.scheduleStatus("s3", unlockedAt + 5_000L).state)
    }

    @Test
    fun scheduleOperationsNeverTerminateOrShortenActiveFocusSession() {
        val env = SimFocusEnv(activeManualFocusEndMs = 999_999L)
        env.addSchedule("s1", "Work Block")

        val t0 = 10_000L
        // Starting unlock cooldown on active s1 does NOT end active Focus session
        assertEquals(MutationOutcome.STARTED_UNLOCK_COOLDOWN, env.tryPause("s1", isDebug = true, nowMs = t0, isRunning = true))
        assertEquals(999_999L, env.activeManualFocusEndMs)

        // Even once s1 reaches UNLOCKED_FOR_CHANGE, mutating s1 while s1 itself is actively running is REJECTED
        val tUnlocked = t0 + 5_000L
        assertEquals(ScheduleLockState.UNLOCKED_FOR_CHANGE, env.lockEngine.scheduleStatus("s1", tUnlocked).state)
        assertEquals(MutationOutcome.REJECTED_ACTIVE_SESSION, env.tryPause("s1", isDebug = true, nowMs = tUnlocked, isRunning = true))
        assertEquals(MutationOutcome.REJECTED_ACTIVE_SESSION, env.tryDelete("s1", isDebug = true, nowMs = tUnlocked, isRunning = true))
        assertTrue(env.schedules.first { it.id == "s1" }.enabled)

        // Adding another schedule during active Focus also keeps active session intact
        env.addSchedule("s2", "Extra Window")
        assertEquals(999_999L, env.activeManualFocusEndMs)

        // Once s1's own running window ends, UNLOCKED_FOR_CHANGE mutation completes without shortening manual Focus
        assertEquals(MutationOutcome.ALLOWED, env.tryPause("s1", isDebug = true, nowMs = tUnlocked + 1_000L, isRunning = false))
        assertFalse(env.schedules.first { it.id == "s1" }.enabled)
        assertEquals(999_999L, env.activeManualFocusEndMs)
    }

    @Test
    fun stopFocusWaitCompletion_autoEndsManualAndScheduledFocusWithoutEndingStage4Penalty() {
        val stopStore = FocusStopController.InMemoryStopStore(manualFocusActive = true)
        val stopEngine = FocusStopController.Engine(stopStore)

        val penaltyStore = AccessibilityPenaltyController.InMemoryStateStore()
        val penaltyEngine = AccessibilityPenaltyController.Engine(penaltyStore)

        var clockMs = 100_000L
        val debugSettingsLockMs = BuildPolicyConfig.settingsLockDurationMs(isDebug = true) // 60_000L
        // Escalate to Stage 4 Total Focus Mode in Debug (Initial -> W1 -> W2 -> W3 -> Stage 4)
        repeat(4) {
            penaltyEngine.markLeftTamperTarget()
            penaltyEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
            clockMs += debugSettingsLockMs + 1_000L
        }
        penaltyEngine.markLeftTamperTarget()
        val stage4 = penaltyEngine.onAccessibilityTamperDetected(isDebugBuild = true, isProtectionActive = true, nowElapsedMs = clockMs)
        assertEquals(AccessibilityPenaltyController.PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H, stage4)
        assertTrue(penaltyEngine.isStrictPenaltyFocusActive(clockMs))

        val t0 = clockMs + 1_000L
        val currentSchedId = "sched_morning"
        val futureSchedId = "sched_evening"
        val matchingWindowRemainingMs = 30L * 60_000L // 30m left in current matching window
        val activeSchedules = mapOf(currentSchedId to matchingWindowRemainingMs)

        // 1. User clicks "Stop focus mode" (Debug 5s wait) while manual Focus + active matching schedule run
        val waitMs = BuildPolicyConfig.unlockCooldownMs(isDebug = true) // 5_000L
        stopEngine.startStopWait(nowElapsedMs = t0, waitDurationMs = waitMs)
        assertTrue(stopEngine.isStopWaitPending(t0 + 4_999L))
        assertTrue(stopEngine.isNormalFocusActive(t0 + 4_999L, activeSchedules))

        // 2. Right when monotonic time reaches the 5s wait deadline, Focus auto-terminates & skips current schedule window
        val tExpired = t0 + waitMs
        assertFalse(stopEngine.isStopWaitPending(tExpired))
        assertFalse(stopEngine.isNormalFocusActive(tExpired, activeSchedules))
        assertFalse(stopStore.manualFocusActive)
        assertTrue(stopEngine.isScheduleSkippedNow(currentSchedId, tExpired))
        assertEquals(tExpired + matchingWindowRemainingMs, stopStore.loadGlobalScheduleSkippedUntilMs())

        // Other schedules (e.g. evening occurrence) remain untouched
        assertFalse(stopEngine.isScheduleSkippedNow(futureSchedId, tExpired))

        // Future occurrence after the current schedule window ends is NOT skipped
        val afterWindow = tExpired + matchingWindowRemainingMs
        assertFalse(stopEngine.isScheduleSkippedNow(currentSchedId, afterWindow))
        assertTrue(stopEngine.isNormalFocusActive(afterWindow, mapOf(currentSchedId to 60_000L)))

        // Stage 4 Strict Penalty Focus remains strictly active & unaffected by normal "Stop focus mode"
        assertTrue(penaltyEngine.isStrictPenaltyFocusActive(tExpired))

        // 3. Verify Release 24h wait deadline behaves identically
        val releaseStore = FocusStopController.InMemoryStopStore(manualFocusActive = true)
        val releaseEngine = FocusStopController.Engine(releaseStore)
        val releaseWaitMs = BuildPolicyConfig.unlockCooldownMs(isDebug = false)
        assertEquals(24L * 60L * 60_000L, releaseWaitMs)
        releaseEngine.startStopWait(nowElapsedMs = t0, waitDurationMs = releaseWaitMs)
        assertTrue(releaseEngine.isNormalFocusActive(t0 + releaseWaitMs - 1L, emptyMap()))
        assertFalse(releaseEngine.isNormalFocusActive(t0 + releaseWaitMs, emptyMap()))
    }

    @Test
    fun studyModeEmergencyCallAndLockIn_allowsDialerOnlyWhenRequestedAndRequires5sHoldToExit() {
        StudyModeEmergencyState.resetOnStudyStart()
        assertFalse(StudyModeEmergencyState.studyModeEmergencyPhoneAllowed)

        // Default launcher, browsers, or unauthorized dialer before tapping Emergency Call -> blocked & returns to Blocker
        assertEquals(
            StudyForegroundDecision.BLOCK_AND_BRING_BLOCKER_TO_FRONT,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.transsion.XOSLauncher",
                ownPackage = "com.blocker"
            )
        )
        assertEquals(
            StudyForegroundDecision.BLOCK_AND_BRING_BLOCKER_TO_FRONT,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.google.android.dialer",
                ownPackage = "com.blocker",
                isDialerApp = true,
                isVoiceCallInProgress = false
            )
        )

        // Tapping Emergency Call allows the resolved Phone/Dialer & Emergency/InCallUI packages
        StudyModeEmergencyState.onEmergencyCallButtonTapped()
        assertTrue(StudyModeEmergencyState.studyModeEmergencyPhoneAllowed)
        assertEquals(
            StudyForegroundDecision.ALLOW_EMERGENCY_PHONE,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.sh.smart.caller",
                ownPackage = "com.blocker",
                isDialerApp = true,
                isVoiceCallInProgress = false
            )
        )
        assertEquals(
            StudyForegroundDecision.ALLOW_EMERGENCY_OR_CALL_UI,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.android.incallui",
                ownPackage = "com.blocker",
                isEmergencyOrCallUi = true
            )
        )

        // Navigating to any non-Phone app (e.g., Contacts, Messages, Browser, Launcher) resets flag & brings Blocker front
        assertEquals(
            StudyForegroundDecision.BLOCK_AND_BRING_BLOCKER_TO_FRONT,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.android.contacts",
                ownPackage = "com.blocker",
                isDialerApp = false,
                isVoiceCallInProgress = false
            )
        )
        assertFalse(StudyModeEmergencyState.studyModeEmergencyPhoneAllowed)

        // Returning to Blocker without an active call also resets flag cleanly
        StudyModeEmergencyState.onEmergencyCallButtonTapped()
        assertTrue(StudyModeEmergencyState.studyModeEmergencyPhoneAllowed)
        assertEquals(
            StudyForegroundDecision.ALLOW_SELF,
            StudyModeEmergencyState.evaluateStudyForeground(
                rawPkg = "com.blocker",
                ownPackage = "com.blocker",
                isVoiceCallInProgress = false
            )
        )
        assertFalse(StudyModeEmergencyState.studyModeEmergencyPhoneAllowed)

        // 5-second continuous hold check: < 5000ms does NOT complete; >= 5000ms completes cleanly
        assertFalse(StudyModeEmergencyState.didCompleteEndStudyHold(0L))
        assertFalse(StudyModeEmergencyState.didCompleteEndStudyHold(4_999L))
        assertTrue(StudyModeEmergencyState.didCompleteEndStudyHold(HOLD_TO_END_STUDY_DURATION_MS))
        assertTrue(StudyModeEmergencyState.didCompleteEndStudyHold(5_250L))
    }
}

package com.blocker

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionAutoReturnMonitorTest {

    @After
    fun tearDown() {
        PermissionAutoReturnMonitor.cancel()
    }

    @Test
    fun grantingPendingPermission_triggersOnceAndClearsPendingState() {
        val startElapsed = 500_000L
        PermissionAutoReturnMonitor.armPending(
            type = PermissionType.OVERLAY,
            returnRoute = "onboarding",
            nowElapsedMs = startElapsed
        )

        // Not granted yet -> keep waiting
        assertEquals(
            PermissionAutoReturnMonitor.PollOutcome.ContinueWaiting,
            PermissionAutoReturnMonitor.evaluatePollStep(isGrantedNow = false, nowElapsedMs = startElapsed + 1_200L)
        )
        assertNotNull(PermissionAutoReturnMonitor.peekPending())

        // Transitions false -> true -> returns PendingPermissionReturn once and clears pending state
        val outcome = PermissionAutoReturnMonitor.evaluatePollStep(
            isGrantedNow = true,
            nowElapsedMs = startElapsed + 2_100L
        )
        assertTrue(outcome is PermissionAutoReturnMonitor.PollOutcome.Granted)
        val granted = (outcome as PermissionAutoReturnMonitor.PollOutcome.Granted).pending
        assertEquals(PermissionType.OVERLAY, granted.type)
        assertEquals("onboarding", granted.returnRoute)
        assertNull(PermissionAutoReturnMonitor.peekPending())

        // Subsequent poll ticks never double-fire
        assertEquals(
            PermissionAutoReturnMonitor.PollOutcome.None,
            PermissionAutoReturnMonitor.evaluatePollStep(isGrantedNow = true, nowElapsedMs = startElapsed + 2_400L)
        )
    }

    @Test
    fun consumeIfWaitingForAccessibility_returnsNullWhenNotPendingOrOnReboot_andFiresOnceWhenArmed() {
        val startElapsed = 100_000L

        // Reboot / background restart with no active request -> null (never auto-launches MainActivity)
        assertNull(PermissionAutoReturnMonitor.consumeIfWaitingFor(PermissionType.ACCESSIBILITY, startElapsed))

        // Waiting for a different permission (DND) -> null for ACCESSIBILITY
        PermissionAutoReturnMonitor.armPending(
            type = PermissionType.DND_ACCESS,
            returnRoute = "focus",
            nowElapsedMs = startElapsed
        )
        assertNull(PermissionAutoReturnMonitor.consumeIfWaitingFor(PermissionType.ACCESSIBILITY, startElapsed + 500L))
        assertNotNull(PermissionAutoReturnMonitor.peekPending())

        // Actively waiting for ACCESSIBILITY -> returns once, then null on second call
        PermissionAutoReturnMonitor.armPending(
            type = PermissionType.ACCESSIBILITY,
            returnRoute = "onboarding",
            nowElapsedMs = startElapsed + 1_000L
        )
        val consumed = PermissionAutoReturnMonitor.consumeIfWaitingFor(
            PermissionType.ACCESSIBILITY,
            nowElapsedMs = startElapsed + 3_000L
        )
        assertNotNull(consumed)
        assertEquals("onboarding", consumed?.returnRoute)
        assertNull(PermissionAutoReturnMonitor.peekPending())
        assertNull(PermissionAutoReturnMonitor.consumeIfWaitingFor(PermissionType.ACCESSIBILITY, startElapsed + 3_100L))
    }

    @Test
    fun manualCancelOrMonotonic90sTimeout_cancelsMonitoringCleanly() {
        val startElapsed = 250_000L

        // Manual return to MainActivity cancels active monitoring
        PermissionAutoReturnMonitor.armPending(
            type = PermissionType.USAGE_ACCESS,
            returnRoute = "apps",
            nowElapsedMs = startElapsed
        )
        PermissionAutoReturnMonitor.cancel()
        assertNull(PermissionAutoReturnMonitor.peekPending())
        assertEquals(
            PermissionAutoReturnMonitor.PollOutcome.None,
            PermissionAutoReturnMonitor.evaluatePollStep(isGrantedNow = true, nowElapsedMs = startElapsed + 1_000L)
        )

        // Exceeding 90s monotonic deadline expires and clears cleanly without firing return
        PermissionAutoReturnMonitor.armPending(
            type = PermissionType.NOTIFICATION_LISTENER,
            returnRoute = "focus",
            nowElapsedMs = startElapsed + 10_000L
        )
        assertEquals(
            PermissionAutoReturnMonitor.PollOutcome.Expired,
            PermissionAutoReturnMonitor.evaluatePollStep(
                isGrantedNow = true,
                nowElapsedMs = startElapsed + 10_000L + PermissionAutoReturnMonitor.WATCH_TIMEOUT_MS
            )
        )
        assertNull(PermissionAutoReturnMonitor.peekPending())
    }
}

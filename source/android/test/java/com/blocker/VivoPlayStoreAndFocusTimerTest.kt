package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VivoPlayStoreAndFocusTimerTest {

    @Test
    fun vivoIqooPlayStoreGuard_triggersOnlyWhenVivoOrIqooAndFocusActive() {
        assertTrue(FocusEnforcer.isVivoOrIqooDevice(manufacturer = "vivo", brand = "vivo"))
        assertTrue(FocusEnforcer.isVivoOrIqooDevice(manufacturer = "iQOO", brand = "vivo"))
        assertTrue(FocusEnforcer.isVivoOrIqooDevice(manufacturer = "Vivo", brand = "iQOO"))
        assertFalse(FocusEnforcer.isVivoOrIqooDevice(manufacturer = "Samsung", brand = "samsung"))
        assertFalse(FocusEnforcer.isVivoOrIqooDevice(manufacturer = "Google", brand = "Pixel"))

        // Triggers ONLY when Vivo/iQOO + Focus Mode active + com.android.vending
        assertTrue(
            FocusEnforcer.shouldTriggerVivoPlayStoreSettingsLock(
                isVivoOrIqoo = true,
                isFocusActive = true,
                pkg = "com.android.vending"
            )
        )
        // Must NOT trigger when Focus Mode is OFF
        assertFalse(
            FocusEnforcer.shouldTriggerVivoPlayStoreSettingsLock(
                isVivoOrIqoo = true,
                isFocusActive = false,
                pkg = "com.android.vending"
            )
        )
        // Must NOT trigger on non-Vivo/iQOO devices
        assertFalse(
            FocusEnforcer.shouldTriggerVivoPlayStoreSettingsLock(
                isVivoOrIqoo = false,
                isFocusActive = true,
                pkg = "com.android.vending"
            )
        )
        // Must NOT trigger on non-Play-Store packages
        assertFalse(
            FocusEnforcer.shouldTriggerVivoPlayStoreSettingsLock(
                isVivoOrIqoo = true,
                isFocusActive = true,
                pkg = "com.whatsapp"
            )
        )
    }

    @Test
    fun focusRemainingMs_computesAuthoritativeCountdownAndHandlesSecondsVsMillis() {
        val nowMs = 1_700_000_000_000L
        val endMs = nowMs + 25L * 60_000L
        assertEquals(25L * 60_000L, BlockerStore.computeRemainingMs(endMs, nowMs))

        // Handles accidental seconds timestamp seamlessly
        val endSec = endMs / 1000L
        assertEquals(25L * 60_000L, BlockerStore.computeRemainingMs(endSec, nowMs))

        // Handles 0L or expired timestamp safely
        assertEquals(0L, BlockerStore.computeRemainingMs(0L, nowMs))
        assertEquals(0L, BlockerStore.computeRemainingMs(nowMs - 5_000L, nowMs))

        // Migrated low-importance notification channel
        assertEquals("blocker_focus_timer_v2", FocusNotificationManager.CHANNEL_FOCUS_TIMER)
    }
}

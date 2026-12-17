package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusOemFallbackAndPopupSyncTest {

    @Test
    fun blockedPopupSlider_isSyncedToExact5SecondDismissDuration() {
        assertEquals(5_000L, BlockedFullPageOverlay.POPUP_DURATION_MS)
        assertEquals(5_000L, BlockedFullPageOverlay.STRICT_DURATION_MS)
        assertEquals(BlockedFullPageOverlay.POPUP_DURATION_MS, BlockedFullPageOverlay.progressSliderDurationMs)
    }

    @Test
    fun usageStatsFocusFallback_catchesPlayStoreAndRespects1500msCooldownAndIdleGates() {
        // Play Store blocked during active Focus Mode -> brings Blocker to front + heals Accessibility if disconnected
        val activeTrigger = BlockerForegroundService.evaluateUsageFocusFallbackPure(
            isProtectionActive = true,
            isFocusActive = true,
            isScreenInteractive = true,
            isKeyguardLocked = false,
            hasUsageStatsPermission = true,
            isPackageBlocked = FocusEnforcer.isPackageBlockedByFocusPure(
                pkg = "com.android.vending",
                isStrictPenaltyFocusActive = false,
                isNormalFocusActive = true,
                allowedUserPackages = setOf("com.whatsapp")
            ),
            isAccessibilityConnected = false,
            nowElapsedMs = 10_000L,
            lastBringToFrontElapsedMs = 0L
        )
        assertTrue(activeTrigger.shouldBringBlockerToFront)
        assertTrue(activeTrigger.shouldHealAccessibility)

        // Within 1_500L ms cooldown -> throttled
        val cooledTrigger = BlockerForegroundService.evaluateUsageFocusFallbackPure(
            isProtectionActive = true,
            isFocusActive = true,
            isScreenInteractive = true,
            isKeyguardLocked = false,
            hasUsageStatsPermission = true,
            isPackageBlocked = true,
            isAccessibilityConnected = true,
            nowElapsedMs = 10_800L,
            lastBringToFrontElapsedMs = 10_000L
        )
        assertFalse(cooledTrigger.shouldBringBlockerToFront)
        assertFalse(cooledTrigger.shouldHealAccessibility)

        // Off when Focus Mode ends or screen turns off
        val screenOff = BlockerForegroundService.evaluateUsageFocusFallbackPure(
            isProtectionActive = true,
            isFocusActive = true,
            isScreenInteractive = false,
            isKeyguardLocked = false,
            hasUsageStatsPermission = true,
            isPackageBlocked = true,
            isAccessibilityConnected = false,
            nowElapsedMs = 20_000L,
            lastBringToFrontElapsedMs = 0L
        )
        assertFalse(screenOff.shouldBringBlockerToFront)
        assertFalse(screenOff.shouldHealAccessibility)

        val focusOff = BlockerForegroundService.evaluateUsageFocusFallbackPure(
            isProtectionActive = true,
            isFocusActive = false,
            isScreenInteractive = true,
            isKeyguardLocked = false,
            hasUsageStatsPermission = true,
            isPackageBlocked = false,
            isAccessibilityConnected = false,
            nowElapsedMs = 20_000L,
            lastBringToFrontElapsedMs = 0L
        )
        assertFalse(focusOff.shouldBringBlockerToFront)
    }

    @Test
    fun applicationExitInfoFormatter_formatsKnownExitReasonsSafely() {
        val summary = BlockerForegroundService.formatExitReasonSummary(
            timestampMs = 1_700_000_000_000L,
            reason = 3,
            description = "lmkd kill"
        )
        assertEquals("1700000000000|REASON_LOW_MEMORY|lmkd kill", summary)
    }
}

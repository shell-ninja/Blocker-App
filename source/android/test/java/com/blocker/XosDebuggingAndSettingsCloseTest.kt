package com.blocker

import com.blocker.data.EncryptedBlocklistLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XosDebuggingAndSettingsCloseTest {

    @Test
    fun accessibilityKick_clicksCancelThenBackThenHomeThenKillsSettingsAfter180msWith350msCooldown() {
        val events = mutableListOf<String>()
        var delayedKillMs = -1L
        var delayedKillPkgs: List<String> = emptyList()

        val firstTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
            isStopDialog = true,
            settingsPkg = "com.transsion.settings",
            ownPackage = "com.blocker",
            nowElapsedMs = 1_000L,
            lastKickElapsedMs = 0L,
            clickStopDialogCancel = { events.add("cancel") },
            performBack = { events.add("back") },
            performHome = { events.add("home") },
            scheduleBackgroundKill = { delayMs, pkgs ->
                events.add("schedule_kill")
                delayedKillMs = delayMs
                delayedKillPkgs = pkgs
            }
        )

        assertEquals(1_000L, firstTs)
        assertEquals(listOf("cancel", "back", "home", "schedule_kill"), events)
        assertEquals(180L, delayedKillMs)
        assertEquals(listOf("com.transsion.settings", "com.android.settings"), delayedKillPkgs)
        assertFalse(delayedKillPkgs.contains("com.transsion.xoslauncher"))
        assertFalse(delayedKillPkgs.contains("com.android.systemui"))
        assertFalse(delayedKillPkgs.contains("com.blocker"))

        // Rapid retry within 350ms cooldown is suppressed
        val throttledEvents = mutableListOf<String>()
        val secondTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
            isStopDialog = false,
            settingsPkg = "com.android.settings",
            ownPackage = "com.blocker",
            nowElapsedMs = 1_250L,
            lastKickElapsedMs = firstTs,
            clickStopDialogCancel = { throttledEvents.add("cancel") },
            performBack = { throttledEvents.add("back") },
            performHome = { throttledEvents.add("home") },
            scheduleBackgroundKill = { _, _ -> throttledEvents.add("schedule_kill") }
        )
        assertEquals(firstTs, secondTs)
        assertTrue(throttledEvents.isEmpty())

        // After >= 350ms without stop dialog: skips Cancel, still calls BACK -> HOME -> 180ms kill
        val thirdEvents = mutableListOf<String>()
        val thirdTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
            isStopDialog = false,
            settingsPkg = "com.android.settings",
            ownPackage = "com.blocker",
            nowElapsedMs = 1_360L,
            lastKickElapsedMs = firstTs,
            clickStopDialogCancel = { thirdEvents.add("cancel") },
            performBack = { thirdEvents.add("back") },
            performHome = { thirdEvents.add("home") },
            scheduleBackgroundKill = { _, _ -> thirdEvents.add("schedule_kill") }
        )
        assertEquals(1_360L, thirdTs)
        assertEquals(listOf("back", "home", "schedule_kill"), thirdEvents)
    }

    @Test
    fun settingsProcessesToKill_neverIncludesLaunchersOrSystemUiOrSelf() {
        val fromXosLauncher = ScopedTamperGuard.settingsProcessesToKill(
            settingsPkg = "com.transsion.XOSLauncher",
            ownPackage = "com.blocker"
        )
        assertEquals(listOf("com.android.settings", "com.transsion.settings"), fromXosLauncher)

        val fromSystemUi = ScopedTamperGuard.settingsProcessesToKill(
            settingsPkg = "com.android.systemui",
            ownPackage = "com.blocker"
        )
        assertEquals(listOf("com.android.settings", "com.transsion.settings"), fromSystemUi)
    }

    @Test
    fun excludedDebuggingTerms_areNeverBlockedAsKeywordsOrSettingsSearch() {
        val excludedTerms = listOf(
            "usb debugging",
            "wireless debugging",
            "wireless adb",
            "usb debug",
            "wireless debug"
        )

        val pollutedCustomKeywords = excludedTerms.toSet() + setOf("badword")

        for (term in excludedTerms) {
            assertTrue(EncryptedBlocklistLoader.isExcludedKeyword(term))
            assertFalse(ScopedTamperGuard.isBlockedDevSettingsSearchQuery(term))
            assertNull(
                EncryptedBlocklistLoader.findBlockedKeywordInText(
                    textLower = term,
                    customKeywords = pollutedCustomKeywords,
                    whitelist = emptySet()
                )
            )
            assertNull(
                EncryptedBlocklistLoader.findBlockedKeywordInText(
                    textLower = "how to enable $term on android settings",
                    customKeywords = pollutedCustomKeywords,
                    whitelist = emptySet()
                )
            )
            assertNull(
                EncryptedBlocklistLoader.checkInputOrText(
                    rawInput = "https://www.google.com/search?q=${term.replace(' ', '+')}",
                    customDomains = emptySet(),
                    customKeywords = pollutedCustomKeywords,
                    whitelist = emptySet(),
                    tlds = emptySet()
                )
            )
            assertTrue(
                EncryptedBlocklistLoader.isCoveredOnlyByExcludedDebuggingPhrases(
                    fullTextLower = "developer options $term",
                    matchedRule = term
                )
            )
        }

        // Settings search for Developer Options stays guarded while real blocked words still match
        assertTrue(ScopedTamperGuard.isBlockedDevSettingsSearchQuery("developer option"))
        assertNotNull(
            EncryptedBlocklistLoader.findBlockedKeywordInText(
                textLower = "how to enable usb debugging and badword",
                customKeywords = pollutedCustomKeywords,
                whitelist = emptySet()
            )
        )
    }

    @Test
    fun debuggingAutoOffCooldownAndPassTimeout_follow400msAnd8sBounds() {
        assertEquals(400L, ScopedTamperGuard.DEBUGGING_SWITCH_CLICK_COOLDOWN_MS)
        assertEquals(8_000L, ScopedTamperGuard.AUTO_DISABLE_ADB_PASS_TIMEOUT_MS)

        assertFalse(ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowElapsedMs = 1_000L, lastClickElapsedMs = 0L))
        assertTrue(ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowElapsedMs = 1_200L, lastClickElapsedMs = 1_000L))
        assertTrue(ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowElapsedMs = 1_399L, lastClickElapsedMs = 1_000L))
        assertFalse(ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowElapsedMs = 1_400L, lastClickElapsedMs = 1_000L))
    }
}

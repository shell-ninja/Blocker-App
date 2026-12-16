package com.blocker

import com.blocker.data.EncryptedBlocklistLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeCompoundWhitelistTest {

    private val customRules = setOf("porn", "busty", "pornsite")

    @Test
    fun safeCompounds_areAllowedWithoutBypassingRealBlockedTerms() {
        // Allowed SFW compound terms
        assertNull(EncryptedBlocklistLoader.findBlockedKeywordInText("reddit.com/r/unixporn", customRules))
        assertNull(EncryptedBlocklistLoader.findBlockedKeywordInText("reddit.com/r/linuxporn", customRules))
        assertNull(EncryptedBlocklistLoader.findBlockedKeywordInText("unixporn hyprland", customRules))
        assertNull(EncryptedBlocklistLoader.findBlockedKeywordInText("reddit.com/r/cableporn", customRules))

        // Native whitelist shield also shields unixporn while keeping bypasses blocked
        assertTrue(EncryptedBlocklistLoader.isMatchShieldedByWhitelist("reddit.com/r/unixporn", "porn", emptySet()))
        assertFalse(EncryptedBlocklistLoader.isMatchShieldedByWhitelist("unixporn porn", "porn", emptySet()))

        // Blocked terms & bypass attempts MUST still be blocked
        assertNotNull(EncryptedBlocklistLoader.findBlockedKeywordInText("reddit.com/r/porn", customRules))
        assertNotNull(EncryptedBlocklistLoader.findBlockedKeywordInText("pornsite", customRules))
        assertNotNull(EncryptedBlocklistLoader.findBlockedKeywordInText("bustygirl", customRules))
        assertEquals("porn", EncryptedBlocklistLoader.findBlockedKeywordInText("unixporn porn", customRules))
    }

    @Test
    fun userAddedWhitelistKeywords_mergeIntoSafeWordSanitization() {
        val userWhitelist = setOf("mycustomsafe")
        val rules = setOf("safe", "porn")
        assertNull(EncryptedBlocklistLoader.findBlockedKeywordInText("mycustomsafe setup", rules, userWhitelist))
        assertNotNull(EncryptedBlocklistLoader.findBlockedKeywordInText("mycustomsafe porn", rules, userWhitelist))
    }
}

package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingChallengeEngineTest {

    @Test
    fun dictionaryContainsAtLeast120DistinctWords() {
        assertTrue(TypingChallengeEngine.WORD_POOL.size >= 120)
        assertEquals(TypingChallengeEngine.WORD_POOL.size, TypingChallengeEngine.WORD_POOL.distinct().size)
        assertTrue(TypingChallengeEngine.WORD_POOL.all { it.length in 5..11 })
    }

    @Test
    fun consecutiveChallengesAreShuffledDifferently_andMatchBuildPolicyWordCounts() {
        val c1 = TypingChallengeEngine.generateChallenge()
        val c2 = TypingChallengeEngine.generateChallenge()
        assertEquals(BuildPolicyConfig.typingChallengeWordCount(), c1.words.size)
        assertEquals(BuildPolicyConfig.typingChallengeWordCount(), c2.words.size)
        assertNotEquals(c1.paragraph, c2.paragraph)

        val releaseChallenge = TypingChallengeEngine.generateChallenge(
            wordCount = BuildPolicyConfig.typingChallengeWordCount(isDebug = false)
        )
        assertEquals(BuildPolicyConfig.RELEASE_TYPING_CHALLENGE_WORD_COUNT, releaseChallenge.words.size)
        val debugChallenge = TypingChallengeEngine.generateChallenge(
            wordCount = BuildPolicyConfig.typingChallengeWordCount(isDebug = true)
        )
        assertEquals(BuildPolicyConfig.DEBUG_TYPING_CHALLENGE_WORD_COUNT, debugChallenge.words.size)
    }

    @Test
    fun pasteAndMultiCharBurstsAreRejected_normalTypingAllowed() {
        assertFalse(TypingChallengeEngine.shouldRejectInputChange("anc", "anch"))
        assertFalse(TypingChallengeEngine.shouldRejectInputChange("anchor", "ancho"))
        assertFalse(TypingChallengeEngine.shouldRejectInputChange("", "ab"))
        assertTrue(TypingChallengeEngine.shouldRejectInputChange("", "anchor"))
        assertTrue(TypingChallengeEngine.shouldRejectInputChange("test ", "test clipboard paste"))
    }

    @Test
    fun monotonicTimerCountsDown90SecondsIndependentlyOfWallClock() {
        val start = 100_000L
        assertEquals(90_000L, TypingChallengeEngine.remainingMonotonicMs(0L, start))
        assertEquals(90_000L, TypingChallengeEngine.remainingMonotonicMs(start, start))
        assertEquals(45_000L, TypingChallengeEngine.remainingMonotonicMs(start, start + 45_000L))
        assertEquals(0L, TypingChallengeEngine.remainingMonotonicMs(start, start + 95_000L))
    }

    @Test
    fun evaluateProgressMarksExactCompletion() {
        val challenge = TypingChallengeEngine.generateChallenge()
        val partial = TypingChallengeEngine.evaluateProgress(challenge, challenge.words.first() + " ")
        assertFalse(partial.isExactMatch)
        assertEquals(1, partial.matchedWordCount)

        val done = TypingChallengeEngine.evaluateProgress(challenge, challenge.paragraph)
        assertTrue(done.isExactMatch)
        assertEquals(challenge.words.size, done.matchedWordCount)
    }

    @Test
    fun wordFocusAndCharacterStatesHandleSpacesDoubleSpacesAndMistypesWithoutOffByOne() {
        val challenge = TypingChallengeEngine.Challenge(
            words = listOf("anchor", "beacon", "canyon", "dolphin"),
            paragraph = "anchor beacon canyon dolphin"
        )

        // 1. Initial state: word 0 focused (0 red chars), words 1..3 upcoming
        val initial = TypingChallengeEngine.evaluateProgress(challenge, "")
        assertEquals(0, initial.activeWordIndex)
        assertEquals("", initial.currentWordInput)
        assertTrue(initial.wordVisualStates[0].isFocused)
        assertFalse(initial.wordVisualStates[0].hasMismatch)
        assertTrue(initial.wordVisualStates[0].charStates.all { it == TypingChallengeEngine.CharRenderState.ACTIVE_UNTYPED })
        assertTrue(initial.wordVisualStates[1].isUpcoming)
        assertTrue(initial.wordVisualStates[2].isUpcoming)
        assertEquals(TypingChallengeEngine.WordStatus.CURRENT, initial.wordStatuses[0])
        assertEquals(TypingChallengeEngine.WordStatus.PENDING, initial.wordStatuses[1])

        // 2. Typing word 0 correctly + trailing space ("anchor "):
        //    word 0 completed, word 1 focused with ZERO red chars, word 2 upcoming
        val afterSpace = TypingChallengeEngine.evaluateProgress(challenge, "anchor ")
        assertEquals(1, afterSpace.activeWordIndex)
        assertEquals("", afterSpace.currentWordInput)
        assertTrue(afterSpace.wordVisualStates[0].isCompleted)
        assertFalse(afterSpace.wordVisualStates[0].hasMismatch)
        assertTrue(afterSpace.wordVisualStates[0].charStates.all { it == TypingChallengeEngine.CharRenderState.COMPLETED_MATCH })
        assertTrue(afterSpace.wordVisualStates[1].isFocused)
        assertFalse(afterSpace.wordVisualStates[1].hasMismatch)
        assertTrue(afterSpace.wordVisualStates[1].charStates.none { it == TypingChallengeEngine.CharRenderState.ACTIVE_MISTYPED })
        assertTrue(afterSpace.wordVisualStates[2].isUpcoming)
        assertEquals(TypingChallengeEngine.WordStatus.MATCHED, afterSpace.wordStatuses[0])
        assertEquals(TypingChallengeEngine.WordStatus.CURRENT, afterSpace.wordStatuses[1])
        assertEquals(TypingChallengeEngine.WordStatus.PENDING, afterSpace.wordStatuses[2])

        // 3. Duplicate consecutive spaces ("anchor  ") never skip word 1 or turn it red
        val doubleSpace = TypingChallengeEngine.evaluateProgress(challenge, "anchor  ")
        assertEquals(1, doubleSpace.activeWordIndex)
        assertEquals("", doubleSpace.currentWordInput)
        assertTrue(doubleSpace.wordVisualStates[1].isFocused)
        assertFalse(doubleSpace.wordVisualStates[1].hasMismatch)
        assertTrue(doubleSpace.wordVisualStates[2].isUpcoming)

        // 4. Single mistyped letter inside word 1 marks ONLY that letter red; word 2 untouched
        val mistyped = TypingChallengeEngine.evaluateProgress(challenge, "anchor bex")
        assertEquals(1, mistyped.activeWordIndex)
        assertEquals("bex", mistyped.currentWordInput)
        assertTrue(mistyped.wordVisualStates[1].isFocused)
        assertTrue(mistyped.wordVisualStates[1].hasMismatch)
        assertEquals(TypingChallengeEngine.CharRenderState.ACTIVE_CORRECT, mistyped.wordVisualStates[1].charStates[0])
        assertEquals(TypingChallengeEngine.CharRenderState.ACTIVE_CORRECT, mistyped.wordVisualStates[1].charStates[1])
        assertEquals(TypingChallengeEngine.CharRenderState.ACTIVE_MISTYPED, mistyped.wordVisualStates[1].charStates[2])
        assertEquals(TypingChallengeEngine.CharRenderState.ACTIVE_UNTYPED, mistyped.wordVisualStates[1].charStates[3])
        assertTrue(mistyped.wordVisualStates[2].isUpcoming)
        assertFalse(mistyped.wordVisualStates[2].hasMismatch)

        // 5. Overflow characters on word 1 stay captured in word 1 without spilling into word 2
        val overflow = TypingChallengeEngine.evaluateProgress(challenge, "anchor beaconxyz")
        assertEquals(1, overflow.activeWordIndex)
        assertEquals("xyz", overflow.wordVisualStates[1].overflowTyped)
        assertTrue(overflow.wordVisualStates[2].isUpcoming)
        assertFalse(overflow.wordVisualStates[2].hasMismatch)
    }
}

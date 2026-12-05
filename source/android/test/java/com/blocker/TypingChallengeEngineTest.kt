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
    fun consecutiveChallengesAreShuffledDifferently() {
        val c1 = TypingChallengeEngine.generateChallenge()
        val c2 = TypingChallengeEngine.generateChallenge()
        assertTrue(c1.words.size in TypingChallengeEngine.MIN_WORDS..TypingChallengeEngine.MAX_WORDS)
        assertTrue(c2.words.size in TypingChallengeEngine.MIN_WORDS..TypingChallengeEngine.MAX_WORDS)
        assertNotEquals(c1.paragraph, c2.paragraph)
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
}

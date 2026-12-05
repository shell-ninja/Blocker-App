package com.blocker

import java.security.SecureRandom

/**
 * Pure, deterministic-interface timed typing challenge generator & anti-cheat validator
 * for temporarily unlocking USB / Wireless Debugging (15 monotonic minutes).
 */
object TypingChallengeEngine {

    const val CHALLENGE_TIME_LIMIT_MS = 90_000L // 90 seconds strict monotonic countdown
    const val MIN_WORDS = 38
    const val MAX_WORDS = 42

    // 132 distinct non-trivial English words (5-11 letters) for unpredictable shuffled paragraphs
    val WORD_POOL: List<String> = listOf(
        "anchor", "archive", "balance", "barrier", "beacon", "blanket", "border", "bravery",
        "bridge", "burden", "calendar", "canyon", "capsule", "caution", "chamber", "channel",
        "chapter", "cipher", "clarity", "compass", "conduit", "confirm", "control", "council",
        "courage", "crystal", "current", "custody", "defense", "deliver", "diamond", "dignity",
        "discard", "dolphin", "dynamic", "eclipse", "element", "emerald", "enforce", "evening",
        "fabric", "feather", "filter", "fortress", "forward", "freedom", "furnace", "gateway",
        "genuine", "glacier", "granite", "gravity", "guardian", "harbor", "harmony", "harvest",
        "heritage", "horizon", "impulse", "insight", "inspect", "install", "integrity", "journal",
        "journey", "justice", "keystone", "kingdom", "lantern", "liberty", "lineage", "measure",
        "mission", "monitor", "morning", "network", "neutral", "nucleus", "observe", "orchard",
        "outline", "paradox", "passage", "patient", "pattern", "penalty", "percent", "persist",
        "pioneer", "posture", "promise", "protect", "prudent", "purpose", "quantum", "quarter",
        "radiant", "rampart", "resolve", "respect", "restore", "restraint", "sanctum", "sandbox",
        "scanner", "scholar", "sentinel", "service", "shelter", "signal", "silence", "sincere",
        "solitude", "spectrum", "stability", "station", "steward", "storage", "summit", "surface",
        "sustain", "temple", "texture", "threshold", "thunder", "trigger", "trusted", "utility",
        "venture", "verdict", "vigilant", "virtue"
    )

    enum class WordStatus {
        MATCHED,
        CURRENT,
        MISMATCH,
        PENDING
    }

    data class Challenge(
        val words: List<String>,
        val paragraph: String,
        val timeLimitMs: Long = CHALLENGE_TIME_LIMIT_MS
    )

    data class ChallengeProgress(
        val wordStatuses: List<WordStatus>,
        val matchedWordCount: Int,
        val totalWordCount: Int,
        val isExactMatch: Boolean
    )

    private val secureRandom = SecureRandom()

    /**
     * Generates a fresh shuffled paragraph of 38-42 words (~260-310 chars) using SecureRandom.
     */
    fun generateChallenge(random: SecureRandom = secureRandom): Challenge {
        val wordCount = MIN_WORDS + random.nextInt(MAX_WORDS - MIN_WORDS + 1)
        val poolCopy = WORD_POOL.toMutableList()
        // Fisher-Yates shuffle using SecureRandom
        for (i in poolCopy.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = poolCopy[i]
            poolCopy[i] = poolCopy[j]
            poolCopy[j] = tmp
        }
        val selected = poolCopy.take(wordCount)
        return Challenge(
            words = selected,
            paragraph = selected.joinToString(" ")
        )
    }

    /**
     * Anti-cheat filter: rejects multi-character clipboard pastes or speech-to-text bursts
     * while allowing normal typing and deletions.
     */
    fun shouldRejectInputChange(currentValue: String, newValue: String): Boolean {
        val addedChars = newValue.length - currentValue.length
        return addedChars > 2
    }

    /**
     * Computes real-time word-level progress for visual green/violet/red rendering.
     */
    fun evaluateProgress(challenge: Challenge, typedInput: String): ChallengeProgress {
        val targetWords = challenge.words
        if (typedInput == challenge.paragraph) {
            return ChallengeProgress(
                wordStatuses = List(targetWords.size) { WordStatus.MATCHED },
                matchedWordCount = targetWords.size,
                totalWordCount = targetWords.size,
                isExactMatch = true
            )
        }

        val endsWithSpace = typedInput.endsWith(' ')
        val typedTokens = if (typedInput.isEmpty()) {
            emptyList()
        } else {
            typedInput.split(' ')
        }

        val statuses = MutableList(targetWords.size) { WordStatus.PENDING }
        var matched = 0

        for (i in targetWords.indices) {
            if (i >= typedTokens.size) {
                if (i == typedTokens.size && endsWithSpace) {
                    statuses[i] = WordStatus.CURRENT
                } else if (typedTokens.isEmpty() && i == 0) {
                    statuses[0] = WordStatus.CURRENT
                }
                continue
            }
            val token = typedTokens[i]
            val target = targetWords[i]
            val isCompletedWord = i < typedTokens.lastIndex || endsWithSpace
            if (isCompletedWord) {
                if (token == target) {
                    statuses[i] = WordStatus.MATCHED
                    matched++
                } else {
                    statuses[i] = WordStatus.MISMATCH
                }
            } else {
                // Currently typing word i
                if (target.startsWith(token)) {
                    statuses[i] = WordStatus.CURRENT
                } else {
                    statuses[i] = WordStatus.MISMATCH
                }
            }
        }

        return ChallengeProgress(
            wordStatuses = statuses,
            matchedWordCount = matched,
            totalWordCount = targetWords.size,
            isExactMatch = false
        )
    }

    fun remainingMonotonicMs(
        startedElapsedMs: Long,
        nowElapsedMs: Long,
        timeLimitMs: Long = CHALLENGE_TIME_LIMIT_MS
    ): Long {
        if (startedElapsedMs <= 0L) return timeLimitMs
        val elapsed = (nowElapsedMs - startedElapsedMs).coerceAtLeast(0L)
        return (timeLimitMs - elapsed).coerceAtLeast(0L)
    }
}

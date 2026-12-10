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

    enum class CharRenderState {
        COMPLETED_MATCH,
        ACTIVE_CORRECT,
        ACTIVE_MISTYPED,
        ACTIVE_UNTYPED,
        COMPLETED_MISMATCH,
        UPCOMING
    }

    data class WordVisualState(
        val index: Int,
        val targetWord: String,
        val typedSegment: String,
        val isCompleted: Boolean,
        val isFocused: Boolean,
        val isUpcoming: Boolean,
        val hasMismatch: Boolean,
        val charStates: List<CharRenderState>,
        val overflowTyped: String = ""
    )

    data class Challenge(
        val words: List<String>,
        val paragraph: String,
        val timeLimitMs: Long = CHALLENGE_TIME_LIMIT_MS
    )

    data class ChallengeProgress(
        val wordStatuses: List<WordStatus>,
        val matchedWordCount: Int,
        val totalWordCount: Int,
        val isExactMatch: Boolean,
        val activeWordIndex: Int = 0,
        val currentWordInput: String = "",
        val wordVisualStates: List<WordVisualState> = emptyList()
    )

    private val secureRandom = SecureRandom()

    /**
     * Generates a fresh shuffled paragraph using SecureRandom with word count controlled
     * by [BuildPolicyConfig.typingChallengeWordCount] (40 in Release, 10 in Debug).
     */
    fun generateChallenge(
        random: SecureRandom = secureRandom,
        wordCount: Int = BuildPolicyConfig.typingChallengeWordCount()
    ): Challenge {
        val safeCount = wordCount.coerceIn(1, WORD_POOL.size)
        val poolCopy = WORD_POOL.toMutableList()
        // Fisher-Yates shuffle using SecureRandom
        for (i in poolCopy.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = poolCopy[i]
            poolCopy[i] = poolCopy[j]
            poolCopy[j] = tmp
        }
        val selected = poolCopy.take(safeCount)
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

    private val MULTI_SPACE_REGEX = Regex(" +")

    /**
     * Computes deterministic word- and character-level progress for visual rendering.
     * Trailing spaces and duplicate consecutive spaces never evaluate an empty string as
     * a mismatch against the next word or advance focus past the word currently being typed.
     */
    fun evaluateProgress(challenge: Challenge, typedInput: String): ChallengeProgress {
        val targetWords = challenge.words
        if (targetWords.isEmpty()) {
            return ChallengeProgress(
                wordStatuses = emptyList(),
                matchedWordCount = 0,
                totalWordCount = 0,
                isExactMatch = typedInput.isBlank(),
                activeWordIndex = 0,
                currentWordInput = "",
                wordVisualStates = emptyList()
            )
        }

        val leadingTrimmed = typedInput.dropWhile { it == ' ' }
        val endsWithSpace = leadingTrimmed.endsWith(' ')
        val trimmedContent = leadingTrimmed.trimEnd(' ')
        val typedTokens = if (trimmedContent.isEmpty()) {
            emptyList()
        } else {
            trimmedContent.split(MULTI_SPACE_REGEX)
        }

        val isExactMatch = typedInput == challenge.paragraph || typedTokens == targetWords
        if (isExactMatch) {
            val allMatchedStates = targetWords.mapIndexed { idx, w ->
                WordVisualState(
                    index = idx,
                    targetWord = w,
                    typedSegment = w,
                    isCompleted = true,
                    isFocused = false,
                    isUpcoming = false,
                    hasMismatch = false,
                    charStates = List(w.length) { CharRenderState.COMPLETED_MATCH }
                )
            }
            return ChallengeProgress(
                wordStatuses = List(targetWords.size) { WordStatus.MATCHED },
                matchedWordCount = targetWords.size,
                totalWordCount = targetWords.size,
                isExactMatch = true,
                activeWordIndex = targetWords.lastIndex,
                currentWordInput = targetWords.last(),
                wordVisualStates = allMatchedStates
            )
        }

        val activeWordIndex: Int
        val currentWordInput: String
        if (typedTokens.isEmpty()) {
            activeWordIndex = 0
            currentWordInput = ""
        } else if (endsWithSpace) {
            activeWordIndex = typedTokens.size.coerceAtMost(targetWords.lastIndex)
            currentWordInput = if (typedTokens.size > targetWords.lastIndex) {
                typedTokens.getOrElse(activeWordIndex) { "" }
            } else {
                ""
            }
        } else {
            activeWordIndex = typedTokens.lastIndex.coerceAtMost(targetWords.lastIndex)
            currentWordInput = typedTokens.getOrElse(activeWordIndex) { "" }
        }

        val statuses = MutableList(targetWords.size) { WordStatus.PENDING }
        val visualStates = ArrayList<WordVisualState>(targetWords.size)
        var matched = 0

        for (i in targetWords.indices) {
            val target = targetWords[i]
            when {
                i < activeWordIndex -> {
                    val tok = typedTokens.getOrElse(i) { "" }
                    val exact = tok == target
                    if (exact) {
                        matched++
                        statuses[i] = WordStatus.MATCHED
                        visualStates.add(
                            WordVisualState(
                                index = i,
                                targetWord = target,
                                typedSegment = tok,
                                isCompleted = true,
                                isFocused = false,
                                isUpcoming = false,
                                hasMismatch = false,
                                charStates = List(target.length) { CharRenderState.COMPLETED_MATCH }
                            )
                        )
                    } else {
                        val charStates = List(target.length) { c ->
                            if (c < tok.length && tok[c] == target[c]) {
                                CharRenderState.COMPLETED_MATCH
                            } else {
                                CharRenderState.COMPLETED_MISMATCH
                            }
                        }
                        val overflow = if (tok.length > target.length) tok.substring(target.length) else ""
                        statuses[i] = WordStatus.MISMATCH
                        visualStates.add(
                            WordVisualState(
                                index = i,
                                targetWord = target,
                                typedSegment = tok,
                                isCompleted = true,
                                isFocused = false,
                                isUpcoming = false,
                                hasMismatch = true,
                                charStates = charStates,
                                overflowTyped = overflow
                            )
                        )
                    }
                }
                i == activeWordIndex -> {
                    val tok = currentWordInput
                    var anyMistyped = tok.length > target.length
                    val charStates = List(target.length) { c ->
                        if (c >= tok.length) {
                            CharRenderState.ACTIVE_UNTYPED
                        } else if (tok[c] == target[c]) {
                            CharRenderState.ACTIVE_CORRECT
                        } else {
                            anyMistyped = true
                            CharRenderState.ACTIVE_MISTYPED
                        }
                    }
                    val overflow = if (tok.length > target.length) tok.substring(target.length) else ""
                    statuses[i] = if (anyMistyped) WordStatus.MISMATCH else WordStatus.CURRENT
                    visualStates.add(
                        WordVisualState(
                            index = i,
                            targetWord = target,
                            typedSegment = tok,
                            isCompleted = false,
                            isFocused = true,
                            isUpcoming = false,
                            hasMismatch = anyMistyped,
                            charStates = charStates,
                            overflowTyped = overflow
                        )
                    )
                }
                else -> {
                    statuses[i] = WordStatus.PENDING
                    visualStates.add(
                        WordVisualState(
                            index = i,
                            targetWord = target,
                            typedSegment = "",
                            isCompleted = false,
                            isFocused = false,
                            isUpcoming = true,
                            hasMismatch = false,
                            charStates = List(target.length) { CharRenderState.UPCOMING }
                        )
                    )
                }
            }
        }

        return ChallengeProgress(
            wordStatuses = statuses,
            matchedWordCount = matched,
            totalWordCount = targetWords.size,
            isExactMatch = false,
            activeWordIndex = activeWordIndex,
            currentWordInput = currentWordInput,
            wordVisualStates = visualStates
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

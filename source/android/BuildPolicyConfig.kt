package com.blocker

/**
 * Single source of truth for Debug vs. Release strictness policy, cooldowns,
 * typing challenge word counts, and Stage 4 penalty durations.
 *
 * Full strictness is ALWAYS enabled in BOTH Debug and Release builds.
 * Only durations and typing-challenge word count differ so Debug builds stay rapidly testable.
 */
object BuildPolicyConfig {

    const val RELEASE_UNLOCK_COOLDOWN_MS = 24L * 60L * 60_000L // 24 hours
    const val DEBUG_UNLOCK_COOLDOWN_MS = 5_000L                  // 5 seconds

    const val RELEASE_TYPING_CHALLENGE_WORD_COUNT = 40
    const val DEBUG_TYPING_CHALLENGE_WORD_COUNT = 10

    const val RELEASE_SETTINGS_LOCK_DURATION_MS = 15L * 60_000L // 15 minutes
    const val DEBUG_SETTINGS_LOCK_DURATION_MS = 60_000L         // 1 minute

    const val RELEASE_STAGE4_PHONE_LOCK_DURATION_MS = 15L * 60_000L // 15 minutes
    const val DEBUG_STAGE4_PHONE_LOCK_DURATION_MS = 60_000L         // 1 minute

    const val RELEASE_STAGE4_TOTAL_FOCUS_DURATION_MS = 60L * 60_000L // 1 hour
    const val DEBUG_STAGE4_TOTAL_FOCUS_DURATION_MS = 60_000L         // 1 minute

    const val RELEASE_FOCUS_SCHEDULE_LOCK_DURATION_MS = 24L * 60L * 60_000L // 24 hours
    const val DEBUG_FOCUS_SCHEDULE_LOCK_DURATION_MS = DEBUG_UNLOCK_COOLDOWN_MS // 5 seconds

    fun isFullStrictnessEnabled(): Boolean = true

    fun focusScheduleLockDurationMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) DEBUG_FOCUS_SCHEDULE_LOCK_DURATION_MS else RELEASE_FOCUS_SCHEDULE_LOCK_DURATION_MS

    fun unlockCooldownMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) DEBUG_UNLOCK_COOLDOWN_MS else RELEASE_UNLOCK_COOLDOWN_MS

    fun typingChallengeWordCount(isDebug: Boolean = BuildConfig.DEBUG): Int =
        if (isDebug) DEBUG_TYPING_CHALLENGE_WORD_COUNT else RELEASE_TYPING_CHALLENGE_WORD_COUNT

    fun settingsLockDurationMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) DEBUG_SETTINGS_LOCK_DURATION_MS else RELEASE_SETTINGS_LOCK_DURATION_MS

    fun stage4PhoneLockDurationMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) DEBUG_STAGE4_PHONE_LOCK_DURATION_MS else RELEASE_STAGE4_PHONE_LOCK_DURATION_MS

    fun stage4TotalFocusDurationMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) DEBUG_STAGE4_TOTAL_FOCUS_DURATION_MS else RELEASE_STAGE4_TOTAL_FOCUS_DURATION_MS

    /**
     * Offset from Stage 4 start to when Stage 4 Total Focus Mode expires:
     * - Release: 1h total (15m phone locked + 45m unlocked Total Focus Mode).
     * - Debug: 1m phone lockout followed by 1 full testable minute of Total Focus Mode (2m total).
     */
    fun stage4TotalFocusSpanFromStartMs(isDebug: Boolean = BuildConfig.DEBUG): Long =
        if (isDebug) {
            DEBUG_STAGE4_PHONE_LOCK_DURATION_MS + DEBUG_STAGE4_TOTAL_FOCUS_DURATION_MS
        } else {
            RELEASE_STAGE4_TOTAL_FOCUS_DURATION_MS
        }
}

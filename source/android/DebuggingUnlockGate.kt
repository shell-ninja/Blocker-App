package com.blocker

import java.util.Locale

enum class DebuggingUnlockMode {
    NONE,
    PRE_DO_SETUP_5M,
    DO_CHALLENGE_15M
}

data class DebuggingGateDecision(
    val requiresTypingChallenge: Boolean,
    val unlockDurationMs: Long,
    val unlockMode: DebuggingUnlockMode,
    val shouldCloseActiveSetupWindowOnDeviceOwner: Boolean
)

/**
 * Pure policy gate for temporary USB / Wireless Debugging unlocks:
 * - Before Device Owner (!isDeviceOwner): allows direct 5-minute confirmation unlock (no typing challenge).
 * - After Device Owner (isDeviceOwner): closes any active 5-min setup window immediately and requires the
 *   shuffled-word timed typing challenge for a 15-minute unlock window.
 */
object DebuggingUnlockGate {

    const val SETUP_DURATION_5M_MS = 5L * 60L * 1000L
    const val CHALLENGE_DURATION_15M_MS = 15L * 60L * 1000L

    fun evaluateBranch(
        isDeviceOwner: Boolean,
        activeMode: DebuggingUnlockMode = DebuggingUnlockMode.NONE
    ): DebuggingGateDecision {
        return if (!isDeviceOwner) {
            DebuggingGateDecision(
                requiresTypingChallenge = false,
                unlockDurationMs = SETUP_DURATION_5M_MS,
                unlockMode = DebuggingUnlockMode.PRE_DO_SETUP_5M,
                shouldCloseActiveSetupWindowOnDeviceOwner = false
            )
        } else {
            DebuggingGateDecision(
                requiresTypingChallenge = true,
                unlockDurationMs = CHALLENGE_DURATION_15M_MS,
                unlockMode = DebuggingUnlockMode.DO_CHALLENGE_15M,
                shouldCloseActiveSetupWindowOnDeviceOwner = (activeMode == DebuggingUnlockMode.PRE_DO_SETUP_5M)
            )
        }
    }

    fun isWindowValidForDeviceOwnerState(
        isDeviceOwner: Boolean,
        activeMode: DebuggingUnlockMode,
        remainingMs: Long
    ): Boolean {
        if (remainingMs <= 0L || activeMode == DebuggingUnlockMode.NONE) return false
        if (isDeviceOwner && activeMode == DebuggingUnlockMode.PRE_DO_SETUP_5M) return false
        return true
    }

    fun parseMode(raw: String?): DebuggingUnlockMode {
        return when (raw) {
            DebuggingUnlockMode.PRE_DO_SETUP_5M.name -> DebuggingUnlockMode.PRE_DO_SETUP_5M
            DebuggingUnlockMode.DO_CHALLENGE_15M.name -> DebuggingUnlockMode.DO_CHALLENGE_15M
            else -> DebuggingUnlockMode.NONE
        }
    }

    fun formatCountdownMmSs(remainingMs: Long): String {
        val totalSec = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
    }
}

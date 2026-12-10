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
 * - While Protection Mode is OFF (!isProtectionActive): Developer Options is not locked for initial setup.
 * - Whenever Protection Mode is active (isProtectionActive == true):
 *   ALWAYS requires completing the shuffled-word timed typing challenge (NO one-tap bypass):
 *     - Non-Device-Owner (!isDeviceOwner): unlocks for 5 monotonic minutes (`PRE_DO_SETUP_5M`),
 *       closing immediately upon Device Owner provisioning.
 *     - Device Owner (isDeviceOwner): unlocks for 15 monotonic minutes (`DO_CHALLENGE_15M`) and
 *       temporarily lifts `DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY` for signed self-updates.
 */
object DebuggingUnlockGate {

    const val SETUP_DURATION_5M_MS = 5L * 60L * 1000L
    const val CHALLENGE_DURATION_15M_MS = 15L * 60L * 1000L

    fun evaluateBranch(
        isProtectionActive: Boolean = true,
        isDeviceOwner: Boolean,
        activeMode: DebuggingUnlockMode = DebuggingUnlockMode.NONE
    ): DebuggingGateDecision {
        if (!isProtectionActive) {
            return DebuggingGateDecision(
                requiresTypingChallenge = false,
                unlockDurationMs = if (isDeviceOwner) CHALLENGE_DURATION_15M_MS else SETUP_DURATION_5M_MS,
                unlockMode = DebuggingUnlockMode.NONE,
                shouldCloseActiveSetupWindowOnDeviceOwner = false
            )
        }
        return if (!isDeviceOwner) {
            DebuggingGateDecision(
                requiresTypingChallenge = true,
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

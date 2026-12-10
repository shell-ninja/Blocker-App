package com.blocker

import java.util.Locale

/**
 * Coordinates Study Mode Emergency Call phone allowlisting, app lock-in decisions,
 * and the 5-second continuous press-and-hold End Study Mode verification logic.
 */
object StudyModeEmergencyState {

    const val STUDY_RESUME_COOLDOWN_MS = 400L
    const val HOLD_TO_END_STUDY_DURATION_MS = 5_000L

    enum class StudyForegroundDecision {
        ALLOW_SELF,
        ALLOW_SYSTEM_UI_OR_IME,
        ALLOW_EMERGENCY_OR_CALL_UI,
        ALLOW_EMERGENCY_PHONE,
        BLOCK_AND_BRING_BLOCKER_TO_FRONT
    }

    @Volatile
    var studyModeEmergencyPhoneAllowed: Boolean = false
        private set

    fun isPhoneAllowedNow(): Boolean = studyModeEmergencyPhoneAllowed

    fun resetOnStudyStart() {
        studyModeEmergencyPhoneAllowed = false
    }

    fun resetOnStudyEnd() {
        studyModeEmergencyPhoneAllowed = false
    }

    fun onEmergencyCallButtonTapped() {
        studyModeEmergencyPhoneAllowed = true
    }

    fun onReturnedToBlocker(isVoiceCallInProgress: Boolean) {
        if (!isVoiceCallInProgress) {
            studyModeEmergencyPhoneAllowed = false
        }
    }

    fun evaluateStudyForeground(
        rawPkg: String?,
        ownPackage: String = "com.blocker",
        isSystemUiOrIme: Boolean = false,
        isEmergencyOrCallUi: Boolean = false,
        isDialerApp: Boolean = false,
        isVoiceCallInProgress: Boolean = false
    ): StudyForegroundDecision {
        val pkgLower = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT).ifEmpty { "com.blocker" }

        if (pkgLower == ownLower) {
            if (!isVoiceCallInProgress) {
                studyModeEmergencyPhoneAllowed = false
            }
            return StudyForegroundDecision.ALLOW_SELF
        }
        if (isSystemUiOrIme) {
            return StudyForegroundDecision.ALLOW_SYSTEM_UI_OR_IME
        }
        if (isEmergencyOrCallUi) {
            return StudyForegroundDecision.ALLOW_EMERGENCY_OR_CALL_UI
        }
        if (isDialerApp && (studyModeEmergencyPhoneAllowed || isVoiceCallInProgress)) {
            return StudyForegroundDecision.ALLOW_EMERGENCY_PHONE
        }

        // Any other app (including Launchers, Contacts, Messages, Browser, Settings)
        if (!isVoiceCallInProgress) {
            studyModeEmergencyPhoneAllowed = false
        }
        return StudyForegroundDecision.BLOCK_AND_BRING_BLOCKER_TO_FRONT
    }

    /**
     * Pure JVM-testable hold-duration evaluator for the 5-second continuous press-and-hold exit control.
     */
    fun didCompleteEndStudyHold(holdDurationElapsedMs: Long): Boolean =
        holdDurationElapsedMs >= HOLD_TO_END_STUDY_DURATION_MS

    fun holdProgressFraction(holdDurationElapsedMs: Long): Float =
        (holdDurationElapsedMs.toFloat() / HOLD_TO_END_STUDY_DURATION_MS.toFloat()).coerceIn(0f, 1f)
}

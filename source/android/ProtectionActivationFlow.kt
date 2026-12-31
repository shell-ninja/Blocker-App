package com.prachir

/**
 * Pure, framework-free state machine & persistence contract for the two-step
 * dedicated full-screen Protection Mode activation flow:
 * 1) Home -> tap "Review & Activate" -> `protection_briefing` (`isProtectionActive` stays false)
 * 2) Briefing -> tap "Continue" -> `protection_final_confirm` (`isProtectionActive` stays false)
 * 3) Final Confirmation -> `Quit` keeps `isProtectionActive = false`, or
 *                          `Confirm` sets `isProtectionActive = true` in both store & cache
 *                          and pops both confirmation routes back to `home`.
 */
interface ProtectionActivationBackend {
    var storeProtectionActive: Boolean
    var cacheProtectionActive: Boolean
    fun engageProtectionEngines()
}

object ProtectionRoutes {
    const val HOME = "home"
    const val WEEKLY_INSIGHTS = "weekly_insights"
    const val PROTECTION_BRIEFING = "protection_briefing"
    const val PROTECTION_FINAL_CONFIRM = "protection_final_confirm"
}

class ProtectionActivationController(
    private val backend: ProtectionActivationBackend
) {
    private val _backStack = mutableListOf(ProtectionRoutes.HOME)
    val backStack: List<String> get() = _backStack.toList()
    val currentRoute: String get() = _backStack.lastOrNull() ?: ProtectionRoutes.HOME
    var exitedApp: Boolean = false
        private set

    fun onTapReviewAndActivate() {
        exitedApp = false
        if (_backStack.lastOrNull() != ProtectionRoutes.PROTECTION_BRIEFING) {
            _backStack.add(ProtectionRoutes.PROTECTION_BRIEFING)
        }
        // Strictly keep protection OFF until Confirm is explicitly tapped
    }

    fun onContinueFromBriefing() {
        exitedApp = false
        if (_backStack.lastOrNull() != ProtectionRoutes.PROTECTION_FINAL_CONFIRM) {
            _backStack.add(ProtectionRoutes.PROTECTION_FINAL_CONFIRM)
        }
        // Strictly keep protection OFF until Confirm is explicitly tapped
    }

    fun onNavigateBack(): Boolean {
        if (_backStack.size > 1) {
            _backStack.removeAt(_backStack.lastIndex)
            return true
        }
        return false
    }

    fun onQuitFromConfirm() {
        // Keep protection OFF cleanly and exit activity
        exitedApp = true
    }

    fun onConfirmActivation() {
        backend.cacheProtectionActive = true
        backend.storeProtectionActive = true
        backend.engageProtectionEngines()
        // Pop both protection_briefing and protection_final_confirm back to home
        _backStack.clear()
        _backStack.add(ProtectionRoutes.HOME)
    }
}

package com.blocker

/**
 * Pure, framework-free state machine & persistence contract for the two-step
 * Protection Mode activation flow:
 * 1) Home Briefing -> navigate to `protection_final_confirm` (`isProtectionActive` stays false)
 * 2) Final Confirmation -> `Quit` keeps `isProtectionActive = false`, or
 *                          `Confirm` sets `isProtectionActive = true` in both store & cache
 *                          and clears `protection_final_confirm` from the back stack.
 */
interface ProtectionActivationBackend {
    var storeProtectionActive: Boolean
    var cacheProtectionActive: Boolean
    fun engageProtectionEngines()
}

object ProtectionRoutes {
    const val DASHBOARD = "dashboard"
    const val PROTECTION_FINAL_CONFIRM = "protection_final_confirm"
}

class ProtectionActivationController(
    private val backend: ProtectionActivationBackend
) {
    private val _backStack = mutableListOf(ProtectionRoutes.DASHBOARD)
    val backStack: List<String> get() = _backStack.toList()
    val currentRoute: String get() = _backStack.lastOrNull() ?: ProtectionRoutes.DASHBOARD
    var exitedApp: Boolean = false
        private set

    fun onTapProceedFromBriefing() {
        exitedApp = false
        if (_backStack.lastOrNull() != ProtectionRoutes.PROTECTION_FINAL_CONFIRM) {
            _backStack.add(ProtectionRoutes.PROTECTION_FINAL_CONFIRM)
        }
        // Strictly keep protection OFF until Confirm is explicitly tapped
    }

    fun onNavigateBackFromConfirm() {
        if (_backStack.lastOrNull() == ProtectionRoutes.PROTECTION_FINAL_CONFIRM) {
            _backStack.removeAt(_backStack.lastIndex)
        }
        if (_backStack.isEmpty()) {
            _backStack.add(ProtectionRoutes.DASHBOARD)
        }
    }

    fun onQuitFromConfirm() {
        // Keep protection OFF cleanly and exit activity
        exitedApp = true
    }

    fun onConfirmActivation() {
        backend.cacheProtectionActive = true
        backend.storeProtectionActive = true
        backend.engageProtectionEngines()
        // Pop protection_final_confirm inclusive so Back never returns to it
        _backStack.clear()
        _backStack.add(ProtectionRoutes.DASHBOARD)
    }
}

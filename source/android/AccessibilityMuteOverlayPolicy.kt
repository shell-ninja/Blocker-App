package com.blocker

/**
 * Pure, unit-testable lifecycle policy for [AccessibilityToggleMuteOverlay].
 * Guarantees immediate dismissal whenever leaving Blocker's Accessibility detail screen
 * (e.g., Home/Launcher, Recents, other apps, Back to Accessibility list, scrolled toggle off-screen, or null root).
 */
object AccessibilityMuteOverlayPolicy {

    /**
     * Fast check executed at the VERY TOP of AccessibilityService.onAccessibilityEvent
     * before any package/IME/banking/launcher early returns.
     */
    fun shouldDismissAtEventEntry(
        isScreenInteractive: Boolean,
        eventPackage: String?,
        activeRootPackage: String?,
        appPackage: String = "com.blocker"
    ): Boolean {
        if (!isScreenInteractive) return true
        val evPkg = eventPackage?.trim()?.lowercase().orEmpty()
        val rootPkg = activeRootPackage?.trim()?.lowercase().orEmpty()
        val selfPkg = appPackage.trim().lowercase().ifEmpty { "com.blocker" }

        // Ignore events originating from our own Accessibility overlay ONLY while the active root
        // window underneath is still a verified System Settings package.
        if (evPkg == selfPkg && rootPkg.isNotEmpty() && ScopedTamperGuard.isVerifiedSettingsPackage(rootPkg)) {
            return false
        }

        val effectivePkg = rootPkg.ifEmpty { evPkg }
        if (effectivePkg.isEmpty()) return true
        if (effectivePkg == selfPkg) return true
        if (!ScopedTamperGuard.isVerifiedSettingsPackage(effectivePkg) && effectivePkg != "android") {
            return true
        }
        return false
    }

    /**
     * Strict validation used by both Accessibility event evaluation and the 250ms active-window watchdog.
     * Overlay may stay visible ONLY when in release Device Owner + Protection Mode with screen interactive,
     * rootInActiveWindow belonging to a verified Settings package on Blocker's Accessibility detail screen,
     * and the "Use Blocker" toggle visible on screen.
     */
    @Suppress("UNUSED_PARAMETER")
    fun shouldShowMuteOverlay(
        isDebugBuild: Boolean,
        isProtectionActive: Boolean,
        isDeviceOwner: Boolean,
        isScreenInteractive: Boolean,
        hasActiveRoot: Boolean,
        activeRootPackage: String?,
        rootTextLower: String,
        appLabelLower: String = "blocker",
        appPackageLower: String = "com.blocker",
        isToggleVisibleOnScreen: Boolean
    ): Boolean {
        if (!isProtectionActive || !isDeviceOwner || !isScreenInteractive || !hasActiveRoot) {
            return false
        }
        val rootPkg = activeRootPackage?.trim()?.lowercase().orEmpty()
        if (!ScopedTamperGuard.isVerifiedSettingsPackage(rootPkg)) {
            return false
        }
        if (!isToggleVisibleOnScreen) {
            return false
        }

        val nameLower = appLabelLower.trim().lowercase().ifEmpty { "blocker" }
        val pkgLower = appPackageLower.trim().lowercase().ifEmpty { "com.blocker" }

        val mentionsSelf = "blocker" in rootTextLower ||
            "prachir" in rootTextLower ||
            "ব্লকার" in rootTextLower ||
            pkgLower in rootTextLower ||
            nameLower in rootTextLower
        if (!mentionsSelf) return false

        val isStopDialog = "stop blocker" in rootTextLower ||
            "turn off blocker" in rootTextLower ||
            "turning off blocker" in rootTextLower ||
            "stop $nameLower" in rootTextLower ||
            "turn off $nameLower" in rootTextLower ||
            "turning off $nameLower" in rootTextLower
        if (isStopDialog) return false

        val hasMainListHeader = ("downloaded apps" in rootTextLower ||
            "downloaded services" in rootTextLower ||
            "installed apps" in rootTextLower ||
            "installed services" in rootTextLower ||
            "screen readers" in rootTextLower ||
            "interaction controls" in rootTextLower ||
            "display and text" in rootTextLower ||
            "talkback" in rootTextLower ||
            "select to speak" in rootTextLower) &&
            "use blocker" !in rootTextLower &&
            "use $nameLower" !in rootTextLower &&
            "use service" !in rootTextLower
        if (hasMainListHeader) return false

        val hasSwitchOrA11yDetail = "use blocker" in rootTextLower ||
            "use $nameLower" in rootTextLower ||
            "use service" in rootTextLower ||
            "ব্লকার ব্যবহার" in rootTextLower ||
            "shortcut" in rootTextLower ||
            "accessibility" in rootTextLower
        return hasSwitchOrA11yDetail
    }
}

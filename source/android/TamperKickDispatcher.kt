package com.blocker

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.Locale

/**
 * Coordinates main-thread GLOBAL_ACTION_HOME kicks for Settings & tamper lockouts
 * using the live foreground/event package (never stale `currentFgPkg`), Keyguard suppression,
 * and a 300 ms monotonic cooldown so XOS Launcher is never flooded.
 */
object TamperKickDispatcher {

    const val HOME_KICK_COOLDOWN_MS = 300L
    const val FRESH_STRIKE_LOCK_DELAY_MS = 120L
    const val USER_PRESENT_SETTLE_DELAY_MS = 180L

    const val EVENT_VIEW_CLICKED = 1
    const val EVENT_VIEW_FOCUSED = 8
    const val EVENT_WINDOW_STATE_CHANGED = 32
    const val EVENT_WINDOW_CONTENT_CHANGED = 2048
    const val EVENT_VIEW_SCROLLED = 4096

    enum class TopEventLockGateAction {
        CONTINUE_NORMAL_PIPELINE,
        SUPPRESS_INACTIVE_OR_KEYGUARD,
        KICK_SETTINGS_LOCK_ACTIVE
    }

    data class TopEventLockGateInput(
        val isDebugBuild: Boolean,
        val isProtectionActive: Boolean,
        val isDeviceOwner: Boolean,
        val isFilteringPaused: Boolean,
        val isShieldEnabled: Boolean,
        val isScreenInteractive: Boolean,
        val isKeyguardLocked: Boolean,
        val eventType: Int,
        val eventPackage: String?,
        val staleTrackedPackage: String? = null,
        val isSettingsLockActive: Boolean,
        val isInstallOrUpdateDialog: Boolean = false,
        val ownPackage: String = "com.blocker",
        val imePackagesLower: Set<String> = emptySet(),
        val discoveredSettingsPkgsLower: Set<String> = emptySet(),
        val extraLaunchersLower: Set<String> = emptySet(),
        val isLauncherOverride: Boolean? = null
    )

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val runtimeLock = Any()

    @Volatile
    private var lastHomeKickElapsedMs: Long = 0L

    fun isSettingsLockEventType(eventType: Int): Boolean =
        eventType == EVENT_WINDOW_STATE_CHANGED ||
            eventType == EVENT_WINDOW_CONTENT_CHANGED ||
            eventType == EVENT_VIEW_CLICKED ||
            eventType == EVENT_VIEW_SCROLLED ||
            eventType == EVENT_VIEW_FOCUSED

    fun isLauncherPackageLower(pkgLower: String, extraLaunchersLower: Set<String> = emptySet()): Boolean {
        return OemPackageResolver.isLauncherPackagePure(pkgLower, extraLaunchersLower)
    }

    fun isImePackageLower(pkgLower: String, imePackagesLower: Set<String> = emptySet()): Boolean {
        if (pkgLower.isEmpty()) return false
        if (pkgLower in imePackagesLower) return true
        return pkgLower.contains("inputmethod") ||
            pkgLower.contains("keyboard") ||
            pkgLower.contains("ime") ||
            pkgLower.contains("honeyboard") ||
            pkgLower.contains("swiftkey") ||
            pkgLower.contains("gboard") ||
            pkgLower.contains("ridmik")
    }

    fun isActualSettingsPkgPure(rawPkg: String?, extraDiscoveredLower: Set<String> = emptySet()): Boolean {
        return OemPackageResolver.isSettingsPackagePure(rawPkg, extraDiscoveredLower)
    }

    /**
     * Skip gate inside dispatchKick:
     * Only skips empty/blank, launchers, com.android.systemui, IME keyboards, and com.blocker itself.
     */
    fun shouldSkipKickForPackage(
        currentForegroundPkg: String?,
        ownPackage: String = "com.blocker",
        imePackagesLower: Set<String> = emptySet(),
        extraLaunchersLower: Set<String> = emptySet(),
        isLauncherOverride: Boolean? = null
    ): Boolean {
        val pkgLower = currentForegroundPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkgLower.isEmpty()) return true
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT).ifEmpty { "com.blocker" }
        if (pkgLower == ownLower) return true
        if (pkgLower == "com.android.systemui") return true
        if (isLauncherOverride == true || isLauncherPackageLower(pkgLower, extraLaunchersLower)) return true
        if (isImePackageLower(pkgLower, imePackagesLower)) return true
        return false
    }

    fun isSettingsLockTargetPackage(
        rawPkg: String?,
        ownPackage: String = "com.blocker",
        imePackagesLower: Set<String> = emptySet(),
        discoveredSettingsPkgsLower: Set<String> = emptySet(),
        extraLaunchersLower: Set<String> = emptySet(),
        emergencyDialerPkgsLower: Set<String> = SystemExemptions.DIALER_PACKAGES,
        isLauncherOverride: Boolean? = null,
        isInstallOrUpdateDialog: Boolean = false
    ): Boolean {
        val pkgLower = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkgLower.isEmpty()) return false
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT).ifEmpty { "com.blocker" }
        if (pkgLower == ownLower) return false
        if (pkgLower == "com.android.systemui" || pkgLower == "android") return false
        if (isLauncherOverride == true || isLauncherPackageLower(pkgLower, extraLaunchersLower)) return false
        if (isImePackageLower(pkgLower, imePackagesLower)) return false
        if (pkgLower in emergencyDialerPkgsLower || OemPackageResolver.isEmergencyOrActiveCallPackagePure(pkgLower)) return false
        if (isInstallOrUpdateDialog && !ScopedTamperGuard.isVerifiedSettingsPackage(pkgLower)) return false

        return TamperGuardPolicy.isSettingsPackage(pkgLower, discoveredSettingsPkgsLower) ||
            OemPackageResolver.isSettingsPackagePure(pkgLower, discoveredSettingsPkgsLower, ownPackage) ||
            pkgLower.contains("settings")
    }

    /**
     * Pure JVM-testable coordinator tracking Keyguard suppression and the 300 ms monotonic HOME kick cooldown.
     */
    class KickCoordinator(
        private val ownPackage: String = "com.blocker"
    ) {
        private val lock = Any()
        var lastHomeKickElapsedMs: Long = 0L
            private set

        fun shouldExecuteDelayedStrikeLock(
        isScreenInteractive: Boolean,
        isKeyguardLocked: Boolean
    ): Boolean = isScreenInteractive && !isKeyguardLocked

    fun dispatchKick(
            currentForegroundPkg: String?,
            isConfirmationDialog: Boolean = false,
            imePackagesLower: Set<String> = emptySet(),
            extraLaunchersLower: Set<String> = emptySet(),
            isLauncherOverride: Boolean? = null,
            isKeyguardLocked: Boolean = false,
            nowElapsedMs: Long,
            performHomeAction: () -> Boolean
        ): Boolean {
            if (isKeyguardLocked) return false
            if (shouldSkipKickForPackage(
                    currentForegroundPkg = currentForegroundPkg,
                    ownPackage = ownPackage,
                    imePackagesLower = imePackagesLower,
                    extraLaunchersLower = extraLaunchersLower,
                    isLauncherOverride = isLauncherOverride
                )
            ) {
                return false
            }

            synchronized(lock) {
                if (!isConfirmationDialog &&
                    lastHomeKickElapsedMs > 0L &&
                    nowElapsedMs >= lastHomeKickElapsedMs &&
                    (nowElapsedMs - lastHomeKickElapsedMs) < HOME_KICK_COOLDOWN_MS
                ) {
                    return false
                }
                lastHomeKickElapsedMs = nowElapsedMs
            }
            return runCatching { performHomeAction() }.getOrDefault(false)
        }
    }

    /**
     * Pure JVM-testable evaluator for the top-of-onAccessibilityEvent 15-minute Settings Lock Gate
     * and Keyguard/screen-off suppression.
     */
    fun evaluateTopSettingsLockEvent(
        input: TopEventLockGateInput,
        coordinator: KickCoordinator,
        nowElapsedMs: Long,
        onShowCurtain: () -> Unit = {},
        onPerformHome: (livePkg: String) -> Boolean = { true },
        onScheduleBgKill: (packagesToKill: List<String>) -> Unit = {},
        onShowRemainingBanner: () -> Unit = {},
        onLockNow: () -> Unit = {}
    ): TopEventLockGateAction {
        if (!input.isScreenInteractive || input.isKeyguardLocked) {
            return TopEventLockGateAction.SUPPRESS_INACTIVE_OR_KEYGUARD
        }
        val livePkg = input.eventPackage?.trim().orEmpty()
        if (!input.isProtectionActive || !input.isSettingsLockActive) {
            return TopEventLockGateAction.CONTINUE_NORMAL_PIPELINE
        }
        if (!isSettingsLockEventType(input.eventType)) {
            return TopEventLockGateAction.CONTINUE_NORMAL_PIPELINE
        }
        if (shouldSkipKickForPackage(
                currentForegroundPkg = livePkg,
                ownPackage = input.ownPackage,
                imePackagesLower = input.imePackagesLower,
                extraLaunchersLower = input.extraLaunchersLower,
                isLauncherOverride = input.isLauncherOverride
            )
        ) {
            return TopEventLockGateAction.CONTINUE_NORMAL_PIPELINE
        }
        val isTarget = isSettingsLockTargetPackage(
            rawPkg = livePkg,
            ownPackage = input.ownPackage,
            imePackagesLower = input.imePackagesLower,
            discoveredSettingsPkgsLower = input.discoveredSettingsPkgsLower,
            extraLaunchersLower = input.extraLaunchersLower,
            isLauncherOverride = input.isLauncherOverride,
            isInstallOrUpdateDialog = input.isInstallOrUpdateDialog
        )
        if (!isTarget) {
            return TopEventLockGateAction.CONTINUE_NORMAL_PIPELINE
        }

        // Active 15m Settings Lock Gate matched: show curtain + kick Home using LIVE package + kill bg + banner.
        // NEVER calls onLockNow() during an active 15m Settings lock!
        onShowCurtain()
        val dispatched = coordinator.dispatchKick(
            currentForegroundPkg = livePkg,
            isConfirmationDialog = false,
            imePackagesLower = input.imePackagesLower,
            extraLaunchersLower = input.extraLaunchersLower,
            isLauncherOverride = input.isLauncherOverride,
            isKeyguardLocked = input.isKeyguardLocked,
            nowElapsedMs = nowElapsedMs,
            performHomeAction = { onPerformHome(livePkg) }
        )
        if (dispatched) {
            val killTargets = OemPackageResolver.settingsProcessesToKill(
                liveSettingsPkg = livePkg,
                ownPackage = input.ownPackage,
                dynamicSettingsLower = input.discoveredSettingsPkgsLower
            )
            if (killTargets.isNotEmpty()) {
                onScheduleBgKill(killTargets)
            }
        }
        onShowRemainingBanner()
        return TopEventLockGateAction.KICK_SETTINGS_LOCK_ACTIVE
    }

    /**
     * Pure JVM-testable handler for ACTION_USER_PRESENT post-unlock cleanup:
     * NEVER calls dpm.lockNow(). If 15m Settings lock is active and Settings was left resumed
     * underneath the lock screen, dispatches a single clean GLOBAL_ACTION_HOME.
     */
    @Suppress("UNUSED_PARAMETER")
    fun evaluateUserPresentUnlock(
        isScreenInteractive: Boolean,
        isKeyguardLocked: Boolean,
        isSettingsLockActive: Boolean,
        resumedRootPkg: String?,
        ownPackage: String = "com.blocker",
        imePackagesLower: Set<String> = emptySet(),
        discoveredSettingsPkgsLower: Set<String> = emptySet(),
        extraLaunchersLower: Set<String> = emptySet(),
        isLauncherOverride: Boolean? = null,
        coordinator: KickCoordinator,
        nowElapsedMs: Long,
        onPerformHome: (livePkg: String) -> Boolean,
        onLockNow: () -> Unit = {}
    ): Boolean {
        if (!isScreenInteractive || isKeyguardLocked || !isSettingsLockActive) {
            return false
        }
        val liveRoot = resumedRootPkg?.trim().orEmpty()
        if (!isSettingsLockTargetPackage(
                rawPkg = liveRoot,
                ownPackage = ownPackage,
                imePackagesLower = imePackagesLower,
                discoveredSettingsPkgsLower = discoveredSettingsPkgsLower,
                extraLaunchersLower = extraLaunchersLower,
                isLauncherOverride = isLauncherOverride,
                isInstallOrUpdateDialog = false
            )
        ) {
            return false
        }
        return coordinator.dispatchKick(
            currentForegroundPkg = liveRoot,
            isConfirmationDialog = false,
            imePackagesLower = imePackagesLower,
            extraLaunchersLower = extraLaunchersLower,
            isLauncherOverride = isLauncherOverride,
            isKeyguardLocked = isKeyguardLocked,
            nowElapsedMs = nowElapsedMs,
            performHomeAction = { onPerformHome(liveRoot) }
        )
    }

    fun shouldExecuteDelayedStrikeLock(
        isScreenInteractive: Boolean,
        isKeyguardLocked: Boolean
    ): Boolean = isScreenInteractive && !isKeyguardLocked

    fun dispatchKick(
        service: AccessibilityService,
        currentForegroundPkg: String?,
        isConfirmationDialog: Boolean = false,
        imePackagesLower: Set<String> = emptySet()
    ): Boolean {
        val pkg = currentForegroundPkg?.trim().orEmpty()
        val km = runCatching {
            service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        }.getOrNull()
        if (km?.isKeyguardLocked == true) {
            return false
        }
        val isLauncher = SystemExemptions.isLauncherPackage(service, pkg)
        val normalizedImes = imePackagesLower.mapTo(HashSet(imePackagesLower.size)) {
            it.trim().lowercase(Locale.ROOT)
        }
        if (shouldSkipKickForPackage(
                currentForegroundPkg = pkg,
                ownPackage = service.packageName,
                imePackagesLower = normalizedImes,
                isLauncherOverride = isLauncher
            )
        ) {
            return false
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        synchronized(runtimeLock) {
            if (!isConfirmationDialog &&
                lastHomeKickElapsedMs > 0L &&
                nowElapsed >= lastHomeKickElapsedMs &&
                (nowElapsed - lastHomeKickElapsedMs) < HOME_KICK_COOLDOWN_MS
            ) {
                return false
            }
            lastHomeKickElapsedMs = nowElapsed
        }

        val action = Runnable {
            if (km?.isKeyguardLocked == true) return@Runnable
            runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
        return true
    }
}

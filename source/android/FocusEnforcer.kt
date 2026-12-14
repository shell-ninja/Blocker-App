package com.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.blocker.data.RuleSnapshotHolder
import java.time.LocalDateTime

object FocusEnforcer {

    @Volatile
    private var lastEnforcedPackage: String? = null
    @Volatile
    private var lastEnforcedElapsedMs = 0L

    fun getDefaultLauncher(context: Context): String? {
        return SystemExemptions.getHomePackages(context).firstOrNull()
    }

    fun getImePackages(context: Context): Set<String> {
        return SystemExemptions.getImePackages(context)
    }

    fun isStrictCoreSystemExempt(context: Context, pkg: String): Boolean =
        isPackageExemptNow(context, pkg, AccessibilityPenaltyController.isStrictPenaltyFocusActive(context))

    /**
     * Exact system whitelist: uses strict Stage 4 exemptions when [isStage4StrictFocus] is true,
     * otherwise delegates to [SystemExemptions.isNeverBlockPackage].
     */
    private fun isPackageExemptNow(context: Context, pkg: String?, isStage4StrictFocus: Boolean): Boolean {
        return if (isStage4StrictFocus) {
            OemPackageResolver.isStage4FocusExemptPackage(context, pkg)
        } else {
            SystemExemptions.isNeverBlockPackage(context, pkg)
        }
    }

    /**
     * Resolves the true foreground application package.
     */
    fun resolveForegroundPackage(
        service: AccessibilityService,
        event: AccessibilityEvent?,
        isStage4StrictFocus: Boolean = AccessibilityPenaltyController.isStrictPenaltyFocusActive(service)
    ): String? {
        val evPkg = event?.packageName?.toString()

        // If event package is valid application, and not system ui or exempt, check it first
        if (!evPkg.isNullOrEmpty() && evPkg != "com.android.systemui" && !isPackageExemptNow(service, evPkg, isStage4StrictFocus)) {
            return evPkg
        }

        // Check rootInActiveWindow
        val rootPkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!rootPkg.isNullOrEmpty() && rootPkg != "com.android.systemui" && !isPackageExemptNow(service, rootPkg, isStage4StrictFocus)) {
            return rootPkg
        }

        // Inspect service.windows for visible TYPE_APPLICATION window
        val wins = runCatching { service.windows }.getOrNull()
        if (!wins.isNullOrEmpty()) {
            for (w in wins) {
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val root = runCatching { w.root }.getOrNull()
                    val p = root?.packageName?.toString()
                    runCatching {
                        if (Build.VERSION.SDK_INT < 33) root?.recycle()
                    }
                    if (!p.isNullOrEmpty() && p != "com.android.systemui" && !isPackageExemptNow(service, p, isStage4StrictFocus)) {
                        return p
                    }
                }
            }
        }

        return rootPkg ?: evPkg
    }

    fun getAppLabel(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun isPackageAllowedUnderFocus(
        pkg: String?,
        isStrictPenaltyFocusActive: Boolean,
        isNormalFocusActive: Boolean,
        allowedUserPackages: Set<String>,
        isSystemExempt: Boolean
    ): Boolean {
        if (isSystemExempt) return true
        if (isStrictPenaltyFocusActive) return false
        if (!isNormalFocusActive) return true
        val norm = pkg?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
        return norm in allowedUserPackages
    }

    /**
     * Evaluates active Focus Mode and enforces blocking on EVERY Event.
     * Returns true if blocked (0ms GLOBAL_ACTION_HOME via TamperKickDispatcher + curtain).
     */
    fun evaluateAndEnforce(
        service: AccessibilityService,
        event: AccessibilityEvent?
    ): Boolean {
        if (FocusStopController.reconcileIfExpired(service)) {
            RuleSnapshotHolder.syncFromStore(service)
        }
        val isPenaltyFocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(service)

        // Line 1 Guard: Never block core exempt packages
        val evPkg = event?.packageName?.toString()
        if (isPackageExemptNow(service, evPkg, isPenaltyFocusActive)) {
            return false
        }

        // Evaluate on state changed, content changed, clicked, scrolled
        if (event != null) {
            val type = event.eventType
            if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
                type != AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                return false
            }
        }

        // Grace period check
        val nowElapsed = SystemClock.elapsedRealtime()
        val graceMs = if (isPenaltyFocusActive) 300L else 1200L
        if (nowElapsed - SystemExemptions.lastFocusHomeKickElapsedMs < graceMs) {
            return false
        }

        if (!isPenaltyFocusActive) {
            // Normal Focus Mode: if ANY visible window is exempt launcher/system, return ALLOW immediately
            val wins = runCatching { service.windows }.getOrNull()
            if (!wins.isNullOrEmpty()) {
                for (w in wins) {
                    if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val root = runCatching { w.root }.getOrNull()
                        val p = root?.packageName?.toString()
                        runCatching {
                            if (Build.VERSION.SDK_INT < 33) root?.recycle()
                        }
                        if (SystemExemptions.isNeverBlockPackage(service, p)) {
                            return false
                        }
                    }
                }
            }
            val rootPkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
            if (SystemExemptions.isNeverBlockPackage(service, rootPkg)) {
                return false
            }
        }

        val foregroundPkg = resolveForegroundPackage(service, event, isPenaltyFocusActive) ?: return false
        if (isPackageExemptNow(service, foregroundPkg, isPenaltyFocusActive)) {
            return false
        }

        val nowEpochMs = System.currentTimeMillis()
        val nowDateTime = LocalDateTime.now()
        val snapshot = RuleSnapshotHolder.getFreshSnapshot(service)

        val isManualFocus = snapshot.isManualFocusRunningNow(nowEpochMs)
        val activeSchedule = snapshot.schedules.firstOrNull {
            it.enabled && !FocusStopController.isScheduleSkippedNow(service, it.id) && it.isRunningAt(nowDateTime)
        }
        val hasJumuah = snapshot.prayerSlots.any { it.id == "JUMUAH" && it.isEnabled }
        val activePrayer = snapshot.prayerSlots.firstOrNull { it.isRunningAt(nowDateTime, hasJumuah) }

        val isAnyFocusActive = isPenaltyFocusActive || isManualFocus || activeSchedule != null || activePrayer != null
        if (!isAnyFocusActive) return false

        val allowedUserPackages: Set<String> = buildSet {
            if (isManualFocus) addAll(snapshot.manualFocusAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            if (activeSchedule != null) {
                addAll(activeSchedule.allowedApps.map { it.trim().lowercase(java.util.Locale.ROOT) })
                addAll(activeSchedule.allowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            }
            if (activePrayer != null) addAll(snapshot.prayerAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
        }

        val isExempt = isPackageExemptNow(service, foregroundPkg, isPenaltyFocusActive)
        if (isPackageAllowedUnderFocus(
                pkg = foregroundPkg,
                isStrictPenaltyFocusActive = isPenaltyFocusActive,
                isNormalFocusActive = isManualFocus || activeSchedule != null || activePrayer != null,
                allowedUserPackages = allowedUserPackages,
                isSystemExempt = isExempt
            )
        ) {
            return false
        }

        if (isExempt) {
            return false // Architecturally impossible to block any Home launcher
        }

        // Unauthorized app detected during active Focus Mode!
        val elapsed = SystemClock.elapsedRealtime()
        val isDuplicate = (foregroundPkg == lastEnforcedPackage && elapsed - lastEnforcedElapsedMs < 250L)
        lastEnforcedPackage = foregroundPkg
        lastEnforcedElapsedMs = elapsed

        val appLabel = getAppLabel(service, foregroundPkg)
        val remFormatted = if (isPenaltyFocusActive) {
            AccessibilityPenaltyController.formatRemainingTime(
                AccessibilityPenaltyController.getPenaltyFocusRemainingMs(service)
            )
        } else ""
        val reason = if (isPenaltyFocusActive) {
            "Stage 4 Total Focus Active — $remFormatted left (All apps & system apps blocked)"
        } else {
            "Blocked by Focus Mode: $appLabel"
        }

        // 1. Show strict 5s buttonless full-page Clay popup
        val isBn = BlockerStore.popupLanguage(service) == "bn"
        BlockedFullPageOverlay.show(
            service = service,
            heading = if (isBn) {
                if (isPenaltyFocusActive) "স্টেজ ৪ টোটাল ফোকাস সক্রিয়" else "ফোকাস মোড সক্রিয়"
            } else {
                if (isPenaltyFocusActive) "Stage 4 Total Focus Active" else "Focus Mode Active"
            },
            subtitle = if (isBn) {
                if (isPenaltyFocusActive) "স্টেজ ৪ টোটাল ফোকাস ($remFormatted বাকি) — $appLabel বন্ধ" else "ফোকাস মোড চলাকালীন $appLabel ব্যবহার করা যাবে না।"
            } else {
                reason
            },
            subheading = if (isBn) "ফোকাস সুরক্ষা" else "Focus Protection",
            blockReason = BlockReason(BlockCategory.STUDY_LOCKDOWN, reason),
            isWarningAccent = isPenaltyFocusActive,
            isLockIcon = true,
            foregroundPackage = foregroundPkg
        )

        // Set grace period and dispatch GLOBAL_ACTION_HOME via live foregroundPkg (never raw CATEGORY_HOME)
        SystemExemptions.lastFocusHomeKickElapsedMs = SystemClock.elapsedRealtime()
        TamperKickDispatcher.dispatchKick(
            service = service,
            currentForegroundPkg = foregroundPkg,
            isConfirmationDialog = false,
            imePackagesLower = emptySet()
        )

        // 3. Increment today's blocked content counter on the Home 7-day graph
        if (!isDuplicate) {
            BlockerStore.incr(service, "blocked_apps")
            BlockerStore.incr(service, "app_block")
        }

        return true
    }

    /**
     * Watchdog evaluation for BlockerForegroundService (every 250-350ms).
     */
    fun inspectWatchdogForeground(context: Context, topPkg: String?): Boolean {
        if (topPkg.isNullOrEmpty()) return false
        val isPenaltyFocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(context)
        if (isPackageExemptNow(context, topPkg, isPenaltyFocusActive)) return false

        val nowElapsed = SystemClock.elapsedRealtime()
        val graceMs = if (isPenaltyFocusActive) 300L else 1200L
        if (nowElapsed - SystemExemptions.lastFocusHomeKickElapsedMs < graceMs) {
            return false
        }

        val nowEpochMs = System.currentTimeMillis()
        val nowDateTime = LocalDateTime.now()
        val snapshot = RuleSnapshotHolder.getFreshSnapshot(context)

        val isManualFocus = snapshot.isManualFocusRunningNow(nowEpochMs)
        val activeSchedule = snapshot.schedules.firstOrNull {
            it.enabled && !FocusStopController.isScheduleSkippedNow(context, it.id) && it.isRunningAt(nowDateTime)
        }
        val hasJumuah = snapshot.prayerSlots.any { it.id == "JUMUAH" && it.isEnabled }
        val activePrayer = snapshot.prayerSlots.firstOrNull { it.isRunningAt(nowDateTime, hasJumuah) }

        val isAnyFocusActive = isPenaltyFocusActive || isManualFocus || activeSchedule != null || activePrayer != null
        if (!isAnyFocusActive) return false

        val allowedUserPackages: Set<String> = buildSet {
            if (isManualFocus) addAll(snapshot.manualFocusAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            if (activeSchedule != null) {
                addAll(activeSchedule.allowedApps.map { it.trim().lowercase(java.util.Locale.ROOT) })
                addAll(activeSchedule.allowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            }
            if (activePrayer != null) addAll(snapshot.prayerAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
        }

        val isExempt = isPackageExemptNow(context, topPkg, isPenaltyFocusActive)
        if (isPackageAllowedUnderFocus(
                pkg = topPkg,
                isStrictPenaltyFocusActive = isPenaltyFocusActive,
                isNormalFocusActive = isManualFocus || activeSchedule != null || activePrayer != null,
                allowedUserPackages = allowedUserPackages,
                isSystemExempt = isExempt
            )
        ) {
            return false
        }

        if (isExempt) {
            return false
        }

        SystemExemptions.lastFocusHomeKickElapsedMs = SystemClock.elapsedRealtime()

        // Safe Home exit via AccessibilityService GLOBAL_ACTION_HOME (never raw CATEGORY_HOME intent)
        BlockerAccessibilityService.instance?.let { svc ->
            TamperKickDispatcher.dispatchKick(
                service = svc,
                currentForegroundPkg = topPkg,
                isConfirmationDialog = false,
                imePackagesLower = emptySet()
            )
        }

        val appLabel = getAppLabel(context, topPkg)
        val isBn = BlockerStore.popupLanguage(context) == "bn"
        val remFormatted = if (isPenaltyFocusActive) {
            AccessibilityPenaltyController.formatRemainingTime(
                AccessibilityPenaltyController.getPenaltyFocusRemainingMs(context)
            )
        } else ""
        val reason = if (isPenaltyFocusActive) {
            "Stage 4 Total Focus Active — $remFormatted left (All apps & system apps blocked)"
        } else {
            "Blocked by Focus Mode: $appLabel"
        }

        val a11ySvc = (context as? AccessibilityService) ?: BlockerAccessibilityService.instance
        if (a11ySvc != null) {
            BlockedFullPageOverlay.show(
                service = a11ySvc,
                heading = if (isBn) "ফোকাস মোড সক্রিয়" else if (isPenaltyFocusActive) "Stage 4 Total Focus Active" else "Focus Mode Active",
                subtitle = if (isBn) "ফোকাস মোড চলাকালীন $appLabel বন্ধ রাখা হয়েছে।" else reason,
                subheading = if (isBn) "ফোকাস সুরক্ষা" else "Focus Protection",
                blockReason = BlockReason(BlockCategory.STUDY_LOCKDOWN, reason),
                isWarningAccent = isPenaltyFocusActive,
                isLockIcon = true,
                foregroundPackage = topPkg
            )
        } else if (context is BlockerForegroundService) {
            context.showTamperAlert(
                title = if (isBn) "ফোকাস মোড সক্রিয়" else if (isPenaltyFocusActive) "Stage 4 Total Focus Active" else "Focus Mode Active",
                message = if (isBn) "ফোকাস মোড চলাকালীন $appLabel বন্ধ রাখা হয়েছে।" else reason
            )
        }

        BlockerStore.incr(context, "blocked_apps")
        BlockerStore.incr(context, "app_block")
        return true
    }
}

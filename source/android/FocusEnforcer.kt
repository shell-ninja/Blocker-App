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
    @Volatile
    private var lastFastPathKickElapsedMs = 0L

    private const val FAST_PATH_KICK_COOLDOWN_MS = 250L

    fun isVivoOrIqooDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val m = manufacturer.lowercase(java.util.Locale.ROOT)
        val b = brand.lowercase(java.util.Locale.ROOT)
        return m.contains("vivo") || m.contains("iqoo") || b.contains("vivo") || b.contains("iqoo")
    }

    fun shouldTriggerVivoPlayStoreSettingsLock(
        isVivoOrIqoo: Boolean,
        isFocusActive: Boolean,
        pkg: String?
    ): Boolean {
        if (!isVivoOrIqoo || !isFocusActive) return false
        return pkg?.trim()?.equals("com.android.vending", ignoreCase = true) == true
    }

    fun getDefaultLauncher(context: Context): String? {
        return SystemExemptions.getHomePackages(context).firstOrNull()
    }

    fun getImePackages(context: Context): Set<String> {
        return SystemExemptions.getImePackages(context)
    }

    fun isStrictCoreSystemExempt(context: Context, pkg: String): Boolean =
        isPackageExemptNow(context, pkg, AccessibilityPenaltyController.isStrictPenaltyFocusActive(context))

    fun isAnyFocusActiveNow(context: Context): Boolean {
        if (AccessibilityPenaltyController.isStrictPenaltyFocusActive(context)) return true
        val snapshot = RuleSnapshotHolder.getFreshSnapshot(context)
        return snapshot.isManualFocusRunningNow() ||
            snapshot.getActiveScheduleNow() != null ||
            snapshot.getActivePrayerSlotNow() != null
    }

    fun getActiveFocusRemainingMs(context: Context): Long {
        val nowEpochMs = System.currentTimeMillis()
        val snapshot = RuleSnapshotHolder.getFreshSnapshot(context)
        val manualRem = if (snapshot.focusUntilMs > nowEpochMs) snapshot.focusUntilMs - nowEpochMs else 0L
        val penaltyRem = AccessibilityPenaltyController.getPenaltyFocusRemainingMs(context)
        return maxOf(manualRem, penaltyRem)
    }

    /**
     * Exact system whitelist: uses strict Stage 4 exemptions when [isStage4StrictFocus] is true,
     * otherwise delegates to [SystemExemptions.isNeverBlockPackage].
     * App stores and Settings packages are NEVER exempt during Focus Mode.
     */
    private fun isPackageExemptNow(context: Context, pkg: String?, isStage4StrictFocus: Boolean): Boolean {
        if (SystemExemptions.isAppStorePackage(pkg)) return false
        if (SystemExemptions.isFocusLockedSettingsPackage(context, pkg)) return false
        return if (isStage4StrictFocus) {
            OemPackageResolver.isStage4FocusExemptPackage(context, pkg)
        } else {
            SystemExemptions.isNeverBlockPackage(context, pkg)
        }
    }

    /**
     * Resolves the true foreground application package (never trusting service.windows without flag).
     */
    fun resolveForegroundPackage(
        service: AccessibilityService,
        event: AccessibilityEvent?,
        isStage4StrictFocus: Boolean = AccessibilityPenaltyController.isStrictPenaltyFocusActive(service)
    ): String? {
        val evPkg = event?.packageName?.toString()
        if (!evPkg.isNullOrEmpty() && !isPackageExemptNow(service, evPkg, isStage4StrictFocus)) {
            return evPkg
        }

        val rootPkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!rootPkg.isNullOrEmpty() && !isPackageExemptNow(service, rootPkg, isStage4StrictFocus)) {
            return rootPkg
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
        isSystemExempt: Boolean,
        isFocusLockedSettingsPkg: Boolean = false
    ): Boolean {
        if (isFocusLockedSettingsPkg && (isStrictPenaltyFocusActive || isNormalFocusActive)) return false
        if (isSystemExempt) return true
        if (isStrictPenaltyFocusActive) return false
        if (!isNormalFocusActive) return true
        val norm = pkg?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
        return norm in allowedUserPackages
    }

    fun isPackageBlockedByFocusPure(
        pkg: String?,
        isStrictPenaltyFocusActive: Boolean,
        isNormalFocusActive: Boolean,
        allowedUserPackages: Set<String>,
        ownPackage: String = "com.blocker",
        launcherPackagesLower: Set<String> = SystemExemptions.KNOWN_LAUNCHERS,
        imePackagesLower: Set<String> = emptySet(),
        emergencyAndDialerLower: Set<String> = SystemExemptions.DIALER_PACKAGES,
        isBackupSafAllowed: Boolean = false
    ): Boolean {
        if (pkg.isNullOrBlank()) return false
        val isSettingsLockedPkg = SystemExemptions.isFocusLockedSettingsPackagePure(pkg, emptySet(), ownPackage)
        if (isSettingsLockedPkg && (isStrictPenaltyFocusActive || isNormalFocusActive)) return true
        if (!isStrictPenaltyFocusActive && isBackupSafAllowed) return false
        val sysExempt = if (isStrictPenaltyFocusActive) {
            OemPackageResolver.isStage4FocusExemptPackagePure(
                rawPkg = pkg,
                ownPackage = ownPackage,
                dynamicLaunchersLower = launcherPackagesLower,
                dynamicEmergencyLower = emergencyAndDialerLower
            )
        } else {
            SystemExemptions.isNeverBlockPackagePure(
                rawPkg = pkg,
                ownPackage = ownPackage,
                launcherPackagesLower = launcherPackagesLower,
                imePackagesLower = imePackagesLower,
                emergencyAndDialerLower = emergencyAndDialerLower
            )
        }
        if (sysExempt) return false
        return !isPackageAllowedUnderFocus(
            pkg = pkg,
            isStrictPenaltyFocusActive = isStrictPenaltyFocusActive,
            isNormalFocusActive = isNormalFocusActive,
            allowedUserPackages = allowedUserPackages,
            isSystemExempt = false,
            isFocusLockedSettingsPkg = isSettingsLockedPkg
        )
    }

    /**
     * Returns true if Focus Mode is currently active and [pkg] is still a blocked package
     * (used for the 160 ms Main-Thread verification retry and fast-path checks).
     */
    fun isPackageBlockedByFocusNow(context: Context, pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        if (FocusStopController.reconcileIfExpired(context)) {
            RuleSnapshotHolder.syncFromStore(context)
        }
        val isPenaltyFocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(context)
        if (isPackageExemptNow(context, pkg, isPenaltyFocusActive)) return false

        val snapshot = RuleSnapshotHolder.getFreshSnapshot(context)
        val nowEpochMs = System.currentTimeMillis()
        val nowDateTime = LocalDateTime.now()
        val isManualFocus = snapshot.isManualFocusRunningNow(nowEpochMs)
        val activeSchedule = snapshot.schedules.firstOrNull {
            it.enabled && !FocusStopController.isScheduleSkippedNow(context, it.id) && it.isRunningAt(nowDateTime)
        }
        val hasJumuah = snapshot.prayerSlots.any { it.id == "JUMUAH" && it.isEnabled }
        val activePrayer = snapshot.prayerSlots.firstOrNull { it.isRunningAt(nowDateTime, hasJumuah) }

        val isNormalFocusActive = isManualFocus || activeSchedule != null || activePrayer != null
        if (!isPenaltyFocusActive && !isNormalFocusActive) return false

        val allowedUserPackages: Set<String> = buildSet {
            if (isManualFocus) addAll(snapshot.manualFocusAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            if (activeSchedule != null) {
                addAll(activeSchedule.allowedApps.map { it.trim().lowercase(java.util.Locale.ROOT) })
                addAll(activeSchedule.allowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
            }
            if (activePrayer != null) addAll(snapshot.prayerAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
        }

        return !isPackageAllowedUnderFocus(
            pkg = pkg,
            isStrictPenaltyFocusActive = isPenaltyFocusActive,
            isNormalFocusActive = isNormalFocusActive,
            allowedUserPackages = allowedUserPackages,
            isSystemExempt = false,
            isFocusLockedSettingsPkg = SystemExemptions.isFocusLockedSettingsPackage(context, pkg)
        )
    }

    /**
     * Main-thread fast-path evaluated BEFORE heavy Accessibility node scanning / scanChannel dispatch.
     * Checks both [evPkg] and live `rootInActiveWindow.packageName`, enforces a 250 ms monotonic
     * HOME kick + 5s Focus overlay, schedules one 160 ms foreground verification retry, and returns
     * `true` so callers return immediately without scanning heavy trees (e.g. Play Store).
     */
    fun evaluateMainThreadFastPath(
        service: AccessibilityService,
        evPkg: String?,
        cachedRootPkg: String?,
        scheduleVerifyKick: (blockedPkg: String) -> Unit
    ): Boolean = try {
        if (FocusStopController.reconcileIfExpired(service)) {
            RuleSnapshotHolder.syncFromStore(service)
        }
        val isPenaltyFocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(service)
        val snapshot = RuleSnapshotHolder.getFreshSnapshot(service)
        val nowEpochMs = System.currentTimeMillis()
        val nowDateTime = LocalDateTime.now()

        val isManualFocus = snapshot.isManualFocusRunningNow(nowEpochMs)
        val activeSchedule = snapshot.schedules.firstOrNull {
            it.enabled && !FocusStopController.isScheduleSkippedNow(service, it.id) && it.isRunningAt(nowDateTime)
        }
        val hasJumuah = snapshot.prayerSlots.any { it.id == "JUMUAH" && it.isEnabled }
        val activePrayer = snapshot.prayerSlots.firstOrNull { it.isRunningAt(nowDateTime, hasJumuah) }
        val isNormalFocusActive = isManualFocus || activeSchedule != null || activePrayer != null
        if (!isPenaltyFocusActive && !isNormalFocusActive) {
            false
        } else {
            val isFilteringPaused = if (isPenaltyFocusActive) {
                false
            } else {
                runCatching { com.blocker.engine.tamper.AccessibilityPauseState.isPausedNow(service) }.getOrDefault(false)
            }
            if (isFilteringPaused) {
                false
            } else {
                val allowedUserPackages: Set<String> = buildSet {
                    if (isManualFocus) addAll(snapshot.manualFocusAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
                    if (activeSchedule != null) {
                        addAll(activeSchedule.allowedApps.map { it.trim().lowercase(java.util.Locale.ROOT) })
                        addAll(activeSchedule.allowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
                    }
                    if (activePrayer != null) addAll(snapshot.prayerAllowedPackages.map { it.trim().lowercase(java.util.Locale.ROOT) })
                }

                val liveRootPkg = cachedRootPkg?.takeIf { it.isNotBlank() }
                    ?: runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull().orEmpty()

                val candidatePkg = listOfNotNull(
                    evPkg?.takeIf { it.isNotBlank() },
                    liveRootPkg.takeIf { it.isNotBlank() }
                ).firstOrNull { candidate ->
                    !isPackageExemptNow(service, candidate, isPenaltyFocusActive) &&
                        !isPackageAllowedUnderFocus(
                            pkg = candidate,
                            isStrictPenaltyFocusActive = isPenaltyFocusActive,
                            isNormalFocusActive = isNormalFocusActive,
                            allowedUserPackages = allowedUserPackages,
                            isSystemExempt = false,
                            isFocusLockedSettingsPkg = SystemExemptions.isFocusLockedSettingsPackage(service, candidate)
                        )
                }

                if (candidatePkg == null) {
                    false
                } else {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (nowElapsed - lastFastPathKickElapsedMs < FAST_PATH_KICK_COOLDOWN_MS) {
                        true
                    } else {
                        lastFastPathKickElapsedMs = nowElapsed
                        SystemExemptions.lastFocusHomeKickElapsedMs = nowElapsed

                        runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
                        runCatching { scheduleVerifyKick(candidatePkg) }
                        if (shouldTriggerVivoPlayStoreSettingsLock(isVivoOrIqooDevice(), true, candidatePkg)) {
                            runCatching {
                                AccessibilityPenaltyController.activateSettingsLock15Min(
                                    context = service,
                                    minDurationMs = getActiveFocusRemainingMs(service)
                                )
                            }
                        }

                        val isDuplicate = (candidatePkg == lastEnforcedPackage && nowElapsed - lastEnforcedElapsedMs < 250L)
                        lastEnforcedPackage = candidatePkg
                        lastEnforcedElapsedMs = nowElapsed

                        val appLabel = getAppLabel(service, candidatePkg)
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
                        val isBn = BlockerStore.popupLanguage(service) == "bn"
                        runCatching {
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
                                foregroundPackage = candidatePkg
                            )
                        }

                        if (!isDuplicate) {
                            BlockerStore.incr(service, "blocked_apps")
                            BlockerStore.incr(service, "app_block")
                            WeeklyInsightsStore.recordBlock(service)
                        }
                        true
                    }
                }
            }
        }
    } catch (_: Throwable) {
        false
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
                isSystemExempt = isExempt,
                isFocusLockedSettingsPkg = SystemExemptions.isFocusLockedSettingsPackage(service, foregroundPkg)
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
        if (shouldTriggerVivoPlayStoreSettingsLock(isVivoOrIqooDevice(), true, foregroundPkg)) {
            runCatching {
                AccessibilityPenaltyController.activateSettingsLock15Min(
                    context = service,
                    minDurationMs = getActiveFocusRemainingMs(service)
                )
            }
        }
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
            WeeklyInsightsStore.recordBlock(service)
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
                isSystemExempt = isExempt,
                isFocusLockedSettingsPkg = SystemExemptions.isFocusLockedSettingsPackage(context, topPkg)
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

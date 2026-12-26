package com.blocker.data

import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import com.blocker.BlockerDeviceAdminReceiver
import com.blocker.BlockerStore
import com.blocker.DeviceOwnerHelper
import com.blocker.FacebookReelsDetector
import com.blocker.FocusSchedule
import com.blocker.MainActivity
import com.blocker.PrayerSlot
import com.blocker.SecureTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProtectionState(
    val isActive: Boolean = false,
    val isShieldActive: Boolean = true,
    val preventPowerOff: Boolean = false,
    val powerShieldCooldownUntil: Long = 0L,
    val powerShieldCooldownRemainingMs: Long = 0L,
    val delayDays: Int = 1,
    val pendingUntil: Long = 0L,
    val guardOpenUntil: Long = 0L,
    val popupLanguage: String = "en",
    val popupMessageMode: String = "islamic",
    val customPopupHeading: String = "",
    val customPopupMessage: String = "",
    val popupDurationSeconds: Int = 5,
    val isBankingMode: Boolean = false,
    val isAutoPauseBanking: Boolean = false,
    val blockFacebookReels: Boolean = false
)

data class DebuggingUnlockState(
    val isDeviceOwner: Boolean = false,
    val isWindowActive: Boolean = false,
    val mode: com.blocker.DebuggingUnlockMode = com.blocker.DebuggingUnlockMode.NONE,
    val remainingMs: Long = 0L,
    val requiresTypingChallenge: Boolean = false
)

data class PermissionsState(
    val accessibility: Boolean = false,
    val deviceAdmin: Boolean = false,
    val usageAccess: Boolean = false,
    val overlay: Boolean = false,
    val batteryOptimizationsIgnored: Boolean = false,
    val notificationAccess: Boolean = false,
    val dndAccess: Boolean = false
) {
    val allGranted: Boolean
        get() = accessibility && deviceAdmin && usageAccess && overlay && dndAccess && notificationAccess
}

data class FocusState(
    val active: Boolean = false,
    val focusUntil: Long = 0L,
    val remainingMs: Long = 0L,
    val schedules: List<FocusSchedule> = emptyList(),
    val allowedApps: Set<String> = emptySet(),
    val pendingUnlockUntil: Long = 0L,
    val pendingUnlockRemainingMs: Long = 0L,
    val pendingScheduleUnlocks: Map<String, Long> = emptyMap(),
    val pendingScheduleActions: Map<String, String> = emptyMap(),
    val pendingAppsUnlockUntil: Long = 0L,
    val prayerSlots: List<PrayerSlot> = emptyList(),
    val pendingPrayerUnlocks: Map<String, Long> = emptyMap(),
    val hasDndAccess: Boolean = false,
    val suppressNotificationsInFocus: Boolean = true,
    val hasNotificationAccess: Boolean = false,
    val pendingNotificationSuppressorUnlockUntil: Long = 0L,
    val scheduleUnlockStatuses: Map<String, com.blocker.FocusScheduleLockController.ScheduleUnlockStatus> = emptyMap()
)

data class StudyState(
    val active: Boolean = false,
    val until: Long = 0L,
    val remainingMs: Long = 0L,
    val totalRounds: Int = 4,
    val currentRound: Int = 1,
    val isBreak: Boolean = false,
    val focusMinutes: Int = 25,
    val breakMinutes: Int = 5,
    val autoDnd: Boolean = true,
    val autoWifi: Boolean = true,
    val hasDndAccess: Boolean = false
)

data class AppItem(
    val packageName: String,
    val label: String,
    val isBlocked: Boolean,
    val isSystem: Boolean,
    val todayUsageMs: Long,
    val limitMinutes: Int,
    val icon: Drawable? = null
)

data class DistractionShieldState(
    val blockYtShorts: Boolean = false,
    val blockYoutubeShorts: Boolean = false,
    val blockInstaReels: Boolean = false,
    val blockInstaSearch: Boolean = false,
    val blockInstagramReels: Boolean = false,
    val blockInstagramExplore: Boolean = false,
    val blockFbReels: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val blockIncognitoMode: Boolean = false,
    val enforceSafeSearchGuard: Boolean = true,
    val pendingUnlocks: Map<String, Long> = emptyMap()
)

data class SecurityLockState(
    val isParentLockEnabled: Boolean = false,
    val hasPasswordSet: Boolean = false,
    val isAppUnlocked: Boolean = false
)

data class InstalledBrowserUiItem(
    val packageName: String,
    val label: String,
    val isApproved: Boolean,
    val isDefaultApproved: Boolean,
    val pendingUnlockUntil: Long = 0L
)

data class BrowserWhitelistState(
    val enforceWhitelist: Boolean = true,
    val pendingDisableUntil: Long = 0L,
    val browsers: List<InstalledBrowserUiItem> = emptyList()
)

data class StatsState(
    val tamperCount: Int = 0,
    val nsfwCount: Int = 0,
    val reelsCount: Int = 0,
    val appBlockCount: Int = 0,
    val dailyHistory: List<BlockerStore.DailyBlockPoint> = emptyList()
)

class BlockerRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _protectionState = MutableStateFlow(ProtectionState())
    val protectionState: StateFlow<ProtectionState> = _protectionState.asStateFlow()

    private val _permissionsState = MutableStateFlow(PermissionsState())
    val permissionsState: StateFlow<PermissionsState> = _permissionsState.asStateFlow()

    private val _focusState = MutableStateFlow(FocusState())
    val focusState: StateFlow<FocusState> = _focusState.asStateFlow()

    private val _studyState = MutableStateFlow(StudyState())
    val studyState: StateFlow<StudyState> = _studyState.asStateFlow()

    private val _distractionShield = MutableStateFlow(DistractionShieldState())
    val distractionShield: StateFlow<DistractionShieldState> = _distractionShield.asStateFlow()

    private val _browserWhitelistState = MutableStateFlow(BrowserWhitelistState())
    val browserWhitelistState: StateFlow<BrowserWhitelistState> = _browserWhitelistState.asStateFlow()

    private val _securityLockState = MutableStateFlow(SecurityLockState())
    val securityLockState: StateFlow<SecurityLockState> = _securityLockState.asStateFlow()

    private val _debuggingUnlockState = MutableStateFlow(DebuggingUnlockState())
    val debuggingUnlockState: StateFlow<DebuggingUnlockState> = _debuggingUnlockState.asStateFlow()

    private val _installedApps = MutableStateFlow<List<AppItem>>(emptyList())
    val installedApps: StateFlow<List<AppItem>> = _installedApps.asStateFlow()

    private val _blockedApps = MutableStateFlow<Set<String>>(emptySet())
    val blockedApps: StateFlow<Set<String>> = _blockedApps.asStateFlow()

    private val _pendingAppUnblocks = MutableStateFlow<Map<String, Long>>(emptyMap())
    val pendingAppUnblocks: StateFlow<Map<String, Long>> = _pendingAppUnblocks.asStateFlow()

    private val _blockedDomains = MutableStateFlow<Set<String>>(emptySet())
    val blockedDomains: StateFlow<Set<String>> = _blockedDomains.asStateFlow()

    private val _siteUsageLimits = MutableStateFlow<List<com.blocker.SiteUsageLimit>>(emptyList())
    val siteUsageLimits: StateFlow<List<com.blocker.SiteUsageLimit>> = _siteUsageLimits.asStateFlow()

    private val _weeklyInsights = MutableStateFlow(com.blocker.WeeklyInsightsStore.WeeklySummary())
    val weeklyInsights: StateFlow<com.blocker.WeeklyInsightsStore.WeeklySummary> = _weeklyInsights.asStateFlow()

    private val _appThemeMode = MutableStateFlow(BlockerStore.appThemeMode(appContext))
    val appThemeMode: StateFlow<String> = _appThemeMode.asStateFlow()

    private var wasFocusRunningBeforeTick: Boolean = false

    private val _blockedKeywords = MutableStateFlow<Set<String>>(emptySet())
    val blockedKeywords: StateFlow<Set<String>> = _blockedKeywords.asStateFlow()

    val builtinBlocklistCounts: StateFlow<Pair<Int, Int>> = EncryptedBlocklistLoader.countsFlow

    private val _statsState = MutableStateFlow(StatsState())
    val statsState: StateFlow<StatsState> = _statsState.asStateFlow()

    private val _isRefreshingApps = MutableStateFlow(false)
    val isRefreshingApps: StateFlow<Boolean> = _isRefreshingApps.asStateFlow()

    val updateManager = UpdateManager(appContext)
    val updateState: StateFlow<UpdateState> = updateManager.updateState

    fun hasActiveTimer(): Boolean {
        if (_focusState.value.active || _studyState.value.active) return true
        if (com.blocker.MonotonicClockGuard.hasAnyActiveUnlockCountdown(appContext)) return true
        if (com.blocker.TamperGuardPolicy.isAdbSetupWindowActive(appContext)) return true

        val p = BlockerStore.prefs(appContext)
        val pendingProt = p.getLong("pending_protection", 0L)
        if (pendingProt > 0L && BlockerStore.getTimerRemainingMs(appContext, "pending_protection", pendingProt) > 0L) return true

        val pCooldownUntil = BlockerStore.powerOffCooldownUntil(appContext)
        if (pCooldownUntil > 0L && BlockerStore.getTimerRemainingMs(appContext, "pending_power_off_cooldown", pCooldownUntil) > 0L) return true

        if (com.blocker.FocusStopController.isStopWaitPending(appContext)) return true
        val fUnlock = BlockerStore.pendingFocusUnlockUntil(appContext)
        if (fUnlock > 0L && BlockerStore.getTimerRemainingMs(appContext, "pending_focus_unlock", fUnlock) > 0L) return true

        if (_focusState.value.scheduleUnlockStatuses.values.any {
                it.state == com.blocker.FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING
            } || _focusState.value.pendingPrayerUnlocks.isNotEmpty()
        ) return true
        if (_distractionShield.value.pendingUnlocks.isNotEmpty()) return true
        if (_browserWhitelistState.value.pendingDisableUntil > 0L) return true
        if (_browserWhitelistState.value.browsers.any { it.pendingUnlockUntil > 0L }) return true

        return false
    }

    val currentTimeMillisFlow: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            val delayMs = if (hasActiveTimer()) 1000L else 10_000L
            kotlinx.coroutines.delay(delayMs)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), System.currentTimeMillis())

    init {
        BlockerStore.ensureDeferredProtectionMigration(appContext)
        EncryptedBlocklistLoader.initAsync(appContext)
        BlockerStore.autoClampStuckTimers(appContext)
        BlockerStore.seedDefaultApps(appContext)
        BlockerStore.seedDefaultKeywordsMigration(appContext)
        refreshAll()
        checkForUpdates(false)

        // Periodic ticker for active countdowns
        scope.launch {
            while (true) {
                val delayMs = if (hasActiveTimer()) 1000L else 10_000L
                delay(delayMs)
                tickCountdowns()
            }
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        updateManager.checkForUpdate(manual)
    }

    fun downloadAndInstallUpdate() {
        updateManager.downloadAndInstall()
    }

    fun clearUpdateCache(): Long {
        return updateManager.clearUpdateCache()
    }

    fun getCacheStats(): Pair<Int, Long> {
        return updateManager.getCacheStats()
    }

    fun canRequestPackageInstalls(): Boolean {
        return updateManager.canRequestPackageInstalls()
    }

    fun openInstallSettings() {
        updateManager.openInstallSettings()
    }

    fun refreshAll() {
        scope.launch {
            refreshProtection()
            refreshDebuggingUnlockState()
            refreshPermissions()
            refreshFocusAndStudy()
            refreshDistractionShield()
            refreshBrowserWhitelist()
            refreshSecurityLock()
            refreshBlocklists()
            refreshStats()
            refreshWeeklyInsights()
            refreshInstalledApps()
        }
    }

    fun refreshDebuggingUnlockState() {
        val isOwner = com.blocker.DeviceOwnerController.isDeviceOwner(appContext)
        if (isOwner && com.blocker.ProtectionStateCache.isProtectionActiveNow(appContext)) {
            com.blocker.TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(appContext)
            if (!com.blocker.DeviceOwnerController.isActiveMaxLockdown(appContext)) {
                com.blocker.DeviceOwnerController.applyMaxLockdown(appContext)
            }
        }
        val remMs = com.blocker.TamperGuardPolicy.getAdbSetupRemainingMs(appContext)
        val activeMode = if (remMs > 0L) com.blocker.TamperGuardPolicy.getAdbUnlockMode(appContext) else com.blocker.DebuggingUnlockMode.NONE
        val isProtectionActive = com.blocker.ProtectionStateCache.isProtectionActiveNow(appContext)
        val decision = com.blocker.DebuggingUnlockGate.evaluateBranch(
            isProtectionActive = isProtectionActive,
            isDeviceOwner = isOwner,
            activeMode = activeMode
        )
        _debuggingUnlockState.value = DebuggingUnlockState(
            isDeviceOwner = isOwner,
            isWindowActive = remMs > 0L,
            mode = activeMode,
            remainingMs = remMs,
            requiresTypingChallenge = decision.requiresTypingChallenge
        )
    }

    fun unlockDebuggingAfterChallenge() {
        com.blocker.TamperGuardPolicy.startAdbSetupWindow(appContext)
        refreshDebuggingUnlockState()
    }

    fun unlockDebuggingAfterChallenge15m() {
        unlockDebuggingAfterChallenge()
    }

    fun lockDebuggingNow() {
        com.blocker.TamperGuardPolicy.clearAdbSetupWindow(appContext, reengage = true)
        refreshDebuggingUnlockState()
    }

    fun refreshProtection() {
        BlockerStore.autoClampStuckTimers(appContext)
        BlockerStore.checkAndApplyExpiredDelayTimers(appContext)
        val p = BlockerStore.prefs(appContext)
        val active = BlockerStore.active(appContext)
        val shield = BlockerStore.shield(appContext)
        val power = BlockerStore.preventPowerOff(appContext)
        val delayDays = BlockerStore.delayDays(appContext)
        val pending = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_protection")
        val openLegacy = p.getLong("open_protection", 0L)
        val openRem = if (openLegacy > 0L) BlockerStore.getTimerRemainingMs(appContext, "open_protection", openLegacy, BlockerStore.GUARD_WINDOW_MS) else 0L
        val open = if (openRem > 0L) System.currentTimeMillis() + openRem else 0L
        val lang = BlockerStore.popupLanguage(appContext)
        val popupMode = BlockerStore.popupMessageMode(appContext)
        val customHeading = BlockerStore.customPopupHeading(appContext)
        val customMsg = BlockerStore.customPopupMessage(appContext)
        val popupDurSec = BlockerStore.popupDurationSeconds(appContext)
        val banking = BlockerStore.isBankingMode(appContext)
        val autoPause = BlockerStore.isAutoPauseBanking(appContext)
        val reels = BlockerStore.granularToggle(appContext, "block_fb_reels", false)

        val rawCooldownUntil = BlockerStore.powerOffCooldownUntil(appContext)
        val pCooldownRem = if (rawCooldownUntil > 0L) {
            BlockerStore.getTimerRemainingMs(appContext, "pending_power_off_cooldown", rawCooldownUntil)
        } else 0L
        val pCooldownUntil = if (rawCooldownUntil > 0L && pCooldownRem > 0L) System.currentTimeMillis() + pCooldownRem else 0L
        if (rawCooldownUntil > 0L && pCooldownRem <= 0L) {
            BlockerStore.cancelPowerOffCooldown(appContext)
            BlockerStore.setPreventPowerOff(appContext, false)
        }

        _protectionState.value = ProtectionState(
            isActive = active,
            isShieldActive = shield,
            preventPowerOff = power,
            powerShieldCooldownUntil = pCooldownUntil,
            powerShieldCooldownRemainingMs = pCooldownRem,
            delayDays = delayDays,
            pendingUntil = pending,
            guardOpenUntil = open,
            popupLanguage = lang,
            popupMessageMode = popupMode,
            customPopupHeading = customHeading,
            customPopupMessage = customMsg,
            popupDurationSeconds = popupDurSec,
            isBankingMode = banking,
            isAutoPauseBanking = autoPause,
            blockFacebookReels = reels
        )
        refreshDistractionShield()
        refreshDebuggingUnlockState()
    }

    fun refreshPermissions() {
        val cr = appContext.contentResolver
        val pkg = appContext.packageName

        // Accessibility
        val enabledServices = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val acc = enabledServices.contains(pkg)

        // Device Admin
        val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val blockerAdmin = ComponentName(appContext, BlockerDeviceAdminReceiver::class.java)
        val adm = dpm?.isAdminActive(blockerAdmin) == true

        // Usage Access
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
        val mode = appOps?.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg)
        val usage = (mode == AppOpsManager.MODE_ALLOWED)

        // Overlay
        val overlay = Settings.canDrawOverlays(appContext)

        // Battery optimizations ignored
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val battery = pm?.isIgnoringBatteryOptimizations(pkg) == true

        // Notification listener access
        val notifAccess = com.blocker.BlockerNotificationListenerService.isGranted(appContext)

        // DND access
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dnd = nm?.isNotificationPolicyAccessGranted == true

        _permissionsState.value = PermissionsState(
            accessibility = acc,
            deviceAdmin = adm,
            usageAccess = usage,
            overlay = overlay,
            batteryOptimizationsIgnored = battery,
            notificationAccess = notifAccess,
            dndAccess = dnd
        )
    }

    fun refreshFocusAndStudy() {
        com.blocker.FocusScheduleLockController.clearLegacyGlobalLock(appContext)
        BlockerStore.autoClampStuckTimers(appContext)
        com.blocker.FocusStopController.reconcileIfExpired(appContext)
        val fActive = BlockerStore.focusActive(appContext)
        val fRem = BlockerStore.focusRemainingMs(appContext)
        val fUntil = if (fRem > 0L) System.currentTimeMillis() + fRem else 0L
        val scheds = BlockerStore.schedules(appContext)
        val allowed = BlockerStore.focusApps(appContext)

        val fUnlockRem = com.blocker.FocusStopController.getStopWaitRemainingMs(appContext)
        val fUnlockUntil = if (fUnlockRem > 0L) System.currentTimeMillis() + fUnlockRem else 0L

        // Clear legacy auto-delete/disable schedule unlock keys so schedules only mutate on explicit confirmation
        val allPrefs = BlockerStore.prefs(appContext).all
        val legacySchedIds = allPrefs.keys
            .filter { it.startsWith("pending_sched_unlock_") }
            .map { it.removePrefix("pending_sched_unlock_") }
        for (legacyId in legacySchedIds) {
            BlockerStore.cancelScheduleUnlock(appContext, legacyId)
        }
        val schedStatuses = scheds.associate { s ->
            s.id to com.blocker.FocusScheduleLockController.getScheduleStatus(appContext, s.id)
        }

        val fAppsUnlockUntil = 0L

        var prayers = BlockerStore.prayerSlots(appContext)
        val prayerUnlocks = mutableMapOf<String, Long>()
        var prayersMutated = false
        for (slot in prayers) {
            val target = BlockerStore.pendingPrayerUnlockUntil(appContext, slot.id)
            if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_prayer_unlock_${slot.id}", target)) {
                prayers = prayers.map { if (it.id == slot.id) it.copy(isEnabled = false) else it }
                BlockerStore.cancelPendingPrayerUnlock(appContext, slot.id)
                prayersMutated = true
            } else if (target > 0L) {
                val projected = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_prayer_unlock_${slot.id}")
                if (projected > 0L) prayerUnlocks[slot.id] = projected
            }
        }
        if (prayersMutated) {
            BlockerStore.putPrayerSlots(appContext, prayers)
        }
        BlockerStore.syncPrayerAutoDnd(appContext)
        val dndAccess = hasDndAccess()
        val notifAccess = com.blocker.BlockerNotificationListenerService.isGranted(appContext)
        val rawPendingNotifTarget = BlockerStore.settingUnlockTarget(appContext, "suppress_notifications_in_focus")
        if (rawPendingNotifTarget > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_suppress_notifications_in_focus", rawPendingNotifTarget)) {
            BlockerStore.cancelSettingUnlockTarget(appContext, "suppress_notifications_in_focus")
            BlockerStore.setSuppressNotificationsInFocus(appContext, false)
        }
        val activePendingNotifTarget = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_setting_suppress_notifications_in_focus")
        val suppressNotifs = BlockerStore.suppressNotificationsInFocus(appContext)

        RuleSnapshotHolder.syncFromStore(appContext)

        _focusState.value = FocusState(
            active = fActive,
            focusUntil = fUntil,
            remainingMs = fRem,
            schedules = scheds,
            allowedApps = allowed,
            pendingUnlockUntil = fUnlockUntil,
            pendingUnlockRemainingMs = fUnlockRem,
            pendingScheduleUnlocks = emptyMap(),
            pendingScheduleActions = emptyMap(),
            pendingAppsUnlockUntil = fAppsUnlockUntil,
            prayerSlots = prayers,
            pendingPrayerUnlocks = prayerUnlocks,
            hasDndAccess = dndAccess,
            suppressNotificationsInFocus = suppressNotifs,
            hasNotificationAccess = notifAccess,
            pendingNotificationSuppressorUnlockUntil = activePendingNotifTarget,
            scheduleUnlockStatuses = schedStatuses
        )

        val sActive = BlockerStore.studyActive(appContext)
        val sRem = BlockerStore.studyRemainingMs(appContext)
        val sUntil = if (sActive && sRem > 0L) System.currentTimeMillis() + sRem else 0L
        val sRounds = BlockerStore.studyTotalRounds(appContext)
        val sCur = BlockerStore.studyCurrentRound(appContext)
        val sBreak = BlockerStore.studyIsBreak(appContext)
        val sFm = BlockerStore.studyFocusMinutes(appContext)
        val sBm = BlockerStore.studyBreakMinutes(appContext)
        val sAutoDnd = BlockerStore.prefs(appContext).getBoolean("study_auto_dnd", true)
        val sAutoWifi = BlockerStore.prefs(appContext).getBoolean("study_auto_wifi", true)

        _studyState.value = StudyState(
            active = sActive,
            until = sUntil,
            remainingMs = sRem,
            totalRounds = sRounds,
            currentRound = sCur,
            isBreak = sBreak,
            focusMinutes = sFm,
            breakMinutes = sBm,
            autoDnd = sAutoDnd,
            autoWifi = sAutoWifi,
            hasDndAccess = dndAccess
        )
    }

    fun refreshBlocklists() {
        EncryptedBlocklistLoader.initAsync(appContext)
        _blockedApps.value = BlockerStore.set(appContext, "apps")
        _blockedDomains.value = BlockerStore.set(appContext, "domains")
        _siteUsageLimits.value = BlockerStore.getSiteUsageLimits(appContext)
        _blockedKeywords.value = BlockerStore.set(appContext, "keywords")
        RuleSnapshotHolder.syncFromStore(appContext)
    }

    fun simulateBlockCheck(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return false
        EncryptedBlocklistLoader.ensureLoadedBlocking(appContext)
        val customDomains = BlockerStore.set(appContext, "domains")
        val customKeywords = BlockerStore.set(appContext, "keywords")
        val whitelist = BlockerStore.set(appContext, "whitelist")
        val tlds = BlockerStore.set(appContext, "tlds")

        if (EncryptedBlocklistLoader.checkInputOrText(trimmed, customDomains, customKeywords, whitelist, tlds) != null) {
            return true
        }
        val safeSearchHit = com.blocker.SafeSearchGuard.inspectSearchUrl(
            rawUrl = trimmed,
            nativeMatcher = { q ->
                val nativeHit = com.blocker.NativeBlockerBridge.matchTextRule(q.toCharArray(), minOf(q.length, 2048))
                val filteredNative = nativeHit?.takeUnless {
                    EncryptedBlocklistLoader.isExcludedKeyword(it) ||
                        EncryptedBlocklistLoader.isCoveredOnlyByExcludedDebuggingPhrases(q.lowercase(), it)
                }
                filteredNative ?: EncryptedBlocklistLoader.findBlockedKeywordInText(q.lowercase(), customKeywords, whitelist)
            },
            customKeywordHit = { t ->
                EncryptedBlocklistLoader.findBlockedKeywordInText(t, customKeywords, whitelist)
            },
            whitelistShieldedCheck = { t, rule ->
                EncryptedBlocklistLoader.isExcludedKeyword(rule) ||
                    EncryptedBlocklistLoader.isMatchShieldedByWhitelist(t, rule, whitelist) ||
                    EncryptedBlocklistLoader.isCoveredOnlyByExcludedDebuggingPhrases(t, rule)
            }
        )
        if (safeSearchHit != null) return true
        if (com.blocker.NativeBlockerBridge.isUrlBlocked(trimmed)) return true
        val directNativeTextRule = com.blocker.NativeBlockerBridge.matchTextRule(trimmed.toCharArray(), minOf(trimmed.length, 2048))
        if (directNativeTextRule != null &&
            !EncryptedBlocklistLoader.isExcludedKeyword(directNativeTextRule) &&
            !EncryptedBlocklistLoader.isMatchShieldedByWhitelist(trimmed.lowercase(), directNativeTextRule, whitelist) &&
            !EncryptedBlocklistLoader.isCoveredOnlyByExcludedDebuggingPhrases(trimmed.lowercase(), directNativeTextRule)
        ) {
            return true
        }
        return com.blocker.NativeBlockerBridge.matchTextRule(trimmed.toCharArray(), minOf(trimmed.length, 2048)) == null &&
            com.blocker.NativeBlockerBridge.isTextBlocked(trimmed) &&
            !EncryptedBlocklistLoader.isExcludedKeyword(trimmed) &&
            EncryptedBlocklistLoader.buildExcludedDebuggingRanges(trimmed.lowercase()).isEmpty()
    }

    fun refreshStats() {
        _statsState.value = StatsState(
            tamperCount = BlockerStore.stat(appContext, "tamper"),
            nsfwCount = BlockerStore.stat(appContext, "nsfw"),
            reelsCount = BlockerStore.stat(appContext, "reels"),
            appBlockCount = BlockerStore.stat(appContext, "app_block"),
            dailyHistory = BlockerStore.get7DayBlockStats(appContext)
        )
    }

    fun hasCompletedPermissions(): Boolean = com.blocker.ProtectionStateCache.hasCompletedPermissionsNow(appContext)

    fun setCompletedPermissions(completed: Boolean) {
        com.blocker.ProtectionStateCache.setHasCompletedPermissions(appContext, completed)
    }

    fun isOnboardingCompleted(): Boolean = hasCompletedPermissions()

    fun setOnboardingCompleted(completed: Boolean) {
        setCompletedPermissions(completed)
    }

    fun isInitialSetupActivated(): Boolean = com.blocker.ProtectionStateCache.isProtectionActiveNow(appContext)

    fun setInitialSetupActivated(activated: Boolean) {
        com.blocker.ProtectionStateCache.setProtectionActive(appContext, activated)
    }

    fun activateProtectionMode() {
        com.blocker.ProtectionStateCache.setHasCompletedPermissions(appContext, true)
        com.blocker.ProtectionStateCache.setProtectionActive(appContext, true)
        toggleProtection(true)
    }

    fun refreshInstalledApps(force: Boolean = false) {
        if (!force && _installedApps.value.isNotEmpty()) return
        scope.launch {
            _isRefreshingApps.value = true
            val items = withContext(Dispatchers.IO) {
                val pm = appContext.packageManager
                val blocked = BlockerStore.set(appContext, "apps")
                val limits = BlockerStore.appLimits(appContext)
                val usageMap = BlockerStore.getAllTodayUsageMillis(appContext)

                val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                val result = mutableListOf<AppItem>()

                for (ai in installed) {
                    val pName = ai.packageName
                    if (pName == appContext.packageName) continue

                    val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    // Filter system apps that have no launch intent unless already blocked
                    val launchIntent = pm.getLaunchIntentForPackage(pName)
                    if (isSys && launchIntent == null && !blocked.contains(pName)) {
                        continue
                    }

                    val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pName)
                    val isBlk = blocked.contains(pName)
                    val icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull()
                    val usage = usageMap[pName] ?: 0L
                    val limit = limits[pName] ?: 0

                    result.add(
                        AppItem(
                            packageName = pName,
                            label = label,
                            isBlocked = isBlk,
                            isSystem = isSys,
                            todayUsageMs = usage,
                            limitMinutes = limit,
                            icon = icon
                        )
                    )
                }

                result.sortedWith(
                    compareByDescending<AppItem> { it.isBlocked }
                        .thenByDescending { it.todayUsageMs }
                        .thenBy { it.label.lowercase() }
                )
            }

            _installedApps.value = items
            _isRefreshingApps.value = false
        }
    }

    private fun tickCountdowns() {
        com.blocker.MonotonicClockGuard.checkpointAll(appContext)
        com.blocker.TamperGuardPolicy.isAdbSetupWindowActive(appContext)
        runCatching { com.blocker.FocusNotificationManager.onTick(appContext) }

        // 1. Study Mode session
        if (_studyState.value.active) {
            val rem = BlockerStore.studyRemainingMs(appContext)
            if (rem <= 0L) {
                BlockerStore.advanceStudyState(appContext)
                refreshFocusAndStudy()
            } else {
                _studyState.value = _studyState.value.copy(remainingMs = rem)
            }
        }

        // 2. Focus Mode session & Pending Focus Unlock
        val wasRunning = wasFocusRunningBeforeTick
        val nowRem = BlockerStore.focusRemainingMs(appContext)
        val isNowRunning = nowRem > 0L || _focusState.value.active
        val manualStopped = com.blocker.FocusStopController.reconcileIfExpired(appContext)
        if (manualStopped) {
            refreshFocusAndStudy()
        } else {
            val fUnlockUntil = BlockerStore.pendingFocusUnlockUntil(appContext)
            if (fUnlockUntil > 0L && BlockerStore.isTimerExpired(appContext, "pending_focus_unlock", fUnlockUntil)) {
                endQuickFocus()
            } else if (wasRunning && !isNowRunning) {
                com.blocker.WeeklyInsightsStore.recordFocusSessionCompleted(appContext)
                refreshWeeklyInsights()
            }
        }
        wasFocusRunningBeforeTick = BlockerStore.focusRemainingMs(appContext) > 0L || _focusState.value.active

        // 3. Per-schedule cooldown transitions (UNLOCK_PENDING -> UNLOCKED_FOR_CHANGE without auto-mutation)
        val schedStatuses = _focusState.value.scheduleUnlockStatuses
        var schedUnlockChanged = false
        for ((id, prevStatus) in schedStatuses) {
            if (prevStatus.state == com.blocker.FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING) {
                val liveStatus = com.blocker.FocusScheduleLockController.getScheduleStatus(appContext, id)
                if (liveStatus.state != prevStatus.state) {
                    schedUnlockChanged = true
                }
            }
        }
        val hasPendingSchedCooldown = schedStatuses.values.any {
            it.state == com.blocker.FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING
        }

        // 3b. Prayer Time Pending Unlocks & Auto-DND Sync
        val prayerUnlocks = _focusState.value.pendingPrayerUnlocks
        var prayerExpired = false
        for ((slotId, target) in prayerUnlocks) {
            if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_prayer_unlock_$slotId", target)) {
                disablePrayerSlotImmediate(slotId)
                prayerExpired = true
            }
        }
        if (_focusState.value.prayerSlots.any { it.isEnabled } || BlockerStore.prefs(appContext).getBoolean("prayer_dnd_applied", false)) {
            BlockerStore.syncPrayerAutoDnd(appContext)
        }

        if (_focusState.value.active ||
            _focusState.value.pendingUnlockUntil > 0L ||
            hasPendingSchedCooldown ||
            schedUnlockChanged ||
            _focusState.value.pendingPrayerUnlocks.isNotEmpty() ||
            _focusState.value.pendingNotificationSuppressorUnlockUntil > 0L ||
            prayerExpired
        ) {
            val rem = BlockerStore.focusRemainingMs(appContext)
            _focusState.value = _focusState.value.copy(remainingMs = rem)
            refreshFocusAndStudy()
        }

        // 4. Master Protection Pending Unlock
        val p = BlockerStore.prefs(appContext)
        val pendingProt = p.getLong("pending_protection", 0L)
        if (pendingProt > 0L && BlockerStore.isTimerExpired(appContext, "pending_protection", pendingProt)) {
            confirmProtectionOff()
        }

        // 5. Power Shield Cooldown
        val pCooldownUntil = BlockerStore.powerOffCooldownUntil(appContext)
        if (pCooldownUntil > 0L && BlockerStore.isTimerExpired(appContext, "pending_power_off_cooldown", pCooldownUntil)) {
            BlockerStore.setPreventPowerOff(appContext, false)
            BlockerStore.cancelPowerOffCooldown(appContext)
            refreshProtection()
        }

        // 6. Distraction Shield Pending Unlocks
        for (key in listOf(
            "block_yt_shorts",
            "block_insta_reels",
            "block_insta_search",
            "block_fb_reels",
            "block_incognito_mode",
            "enforce_safesearch_guard"
        )) {
            val target = BlockerStore.settingUnlockTarget(appContext, key)
            if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$key", target)) {
                BlockerStore.cancelSettingUnlockTarget(appContext, key)
                BlockerStore.prefs(appContext).edit().putBoolean(key, false).apply()
                refreshDistractionShield()
            }
        }

        // 6b. Notification Suppressor Pending Unlock
        val pendingNotifTarget = BlockerStore.settingUnlockTarget(appContext, "suppress_notifications_in_focus")
        if (pendingNotifTarget > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_suppress_notifications_in_focus", pendingNotifTarget)) {
            BlockerStore.cancelSettingUnlockTarget(appContext, "suppress_notifications_in_focus")
            BlockerStore.setSuppressNotificationsInFocus(appContext, false)
            refreshFocusAndStudy()
        }

        // 7. Focus Mode Apps Unlock & Schedule Apps Unlocks
        var appsChanged = false
        val fAppsTarget = BlockerStore.settingUnlockTarget(appContext, "focus_apps")
        if (fAppsTarget > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_focus_apps", fAppsTarget)) {
            BlockerStore.openSettingGuardWindow(appContext, "focus_apps")
            appsChanged = true
        }
        for (sched in _focusState.value.schedules) {
            val sAppsKey = "sched_apps_${sched.id}"
            val sAppsTarget = BlockerStore.settingUnlockTarget(appContext, sAppsKey)
            if (sAppsTarget > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$sAppsKey", sAppsTarget)) {
                BlockerStore.openSettingGuardWindow(appContext, sAppsKey)
                appsChanged = true
            }
        }
        if (appsChanged) {
            refreshFocusAndStudy()
        }

        val prot = _protectionState.value
        if (prot.pendingUntil > 0L || prot.guardOpenUntil > 0L || prot.powerShieldCooldownUntil > 0L) {
            refreshProtection()
        }

        val bw = _browserWhitelistState.value
        if (bw.pendingDisableUntil > 0L || bw.browsers.any { it.pendingUnlockUntil > 0L }) {
            refreshBrowserWhitelist()
        }

        refreshDebuggingUnlockState()
    }

    fun refreshBrowserWhitelist() {
        val enforcePendingRaw = BlockerStore.settingUnlockTarget(appContext, "enforce_browser_whitelist")
        if (enforcePendingRaw > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_enforce_browser_whitelist", enforcePendingRaw)) {
            BlockerStore.cancelSettingUnlockTarget(appContext, "enforce_browser_whitelist")
            BlockerStore.setEnforceBrowserWhitelist(appContext, false)
        }
        val enforcePending = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_setting_enforce_browser_whitelist")

        val installed = com.blocker.BrowserRegistry.getInstalledBrowsers(appContext)
        for (entry in installed) {
            val allowKey = "browser_allow_${entry.packageName}"
            val rawTarget = BlockerStore.settingUnlockTarget(appContext, allowKey)
            if (rawTarget > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$allowKey", rawTarget)) {
                BlockerStore.cancelSettingUnlockTarget(appContext, allowKey)
                BlockerStore.setBrowserApproved(appContext, entry.packageName, true)
            }
        }

        val approved = BlockerStore.approvedBrowsers(appContext)
        val items = installed.map { entry ->
            val lowerPkg = entry.packageName.lowercase()
            val pendingUntil = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_setting_browser_allow_$lowerPkg")
            InstalledBrowserUiItem(
                packageName = entry.packageName,
                label = entry.label,
                isApproved = lowerPkg in approved,
                isDefaultApproved = com.blocker.BrowserRegistry.isDefaultApprovedPackage(lowerPkg),
                pendingUnlockUntil = pendingUntil
            )
        }
        _browserWhitelistState.value = BrowserWhitelistState(
            enforceWhitelist = BlockerStore.enforceBrowserWhitelist(appContext),
            pendingDisableUntil = enforcePending,
            browsers = items
        )
    }

    fun toggleBrowserWhitelistEnforcement(enable: Boolean) {
        val key = "enforce_browser_whitelist"
        if (enable) {
            BlockerStore.cancelSettingUnlockTarget(appContext, key)
            BlockerStore.setEnforceBrowserWhitelist(appContext, true)
            refreshBrowserWhitelist()
            return
        }
        val isGuarded = BlockerStore.active(appContext) || BlockerStore.focusActive(appContext) || BlockerStore.studyActive(appContext)
        if (!isGuarded) {
            BlockerStore.setEnforceBrowserWhitelist(appContext, false)
            refreshBrowserWhitelist()
            return
        }
        val target = BlockerStore.settingUnlockTarget(appContext, key)
        if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$key", target)) {
            BlockerStore.cancelSettingUnlockTarget(appContext, key)
            BlockerStore.setEnforceBrowserWhitelist(appContext, false)
            refreshBrowserWhitelist()
        } else if (target == 0L) {
            BlockerStore.startSettingUnlock(appContext, key, BlockerStore.delayMs(appContext))
            refreshBrowserWhitelist()
        }
    }

    fun cancelBrowserWhitelistEnforcementUnlock() {
        BlockerStore.cancelSettingUnlockTarget(appContext, "enforce_browser_whitelist")
        refreshBrowserWhitelist()
    }

    fun toggleApprovedBrowser(pkg: String, approve: Boolean) {
        val lowerPkg = pkg.trim().lowercase()
        val key = "browser_allow_$lowerPkg"
        if (!approve) {
            BlockerStore.cancelSettingUnlockTarget(appContext, key)
            BlockerStore.setBrowserApproved(appContext, lowerPkg, false)
            refreshBrowserWhitelist()
            return
        }
        val isGuarded = BlockerStore.active(appContext) || BlockerStore.focusActive(appContext) || BlockerStore.studyActive(appContext)
        if (!isGuarded) {
            BlockerStore.setBrowserApproved(appContext, lowerPkg, true)
            refreshBrowserWhitelist()
            return
        }
        val target = BlockerStore.settingUnlockTarget(appContext, key)
        if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$key", target)) {
            BlockerStore.cancelSettingUnlockTarget(appContext, key)
            BlockerStore.setBrowserApproved(appContext, lowerPkg, true)
            refreshBrowserWhitelist()
        } else if (target == 0L) {
            BlockerStore.startSettingUnlock(appContext, key, BlockerStore.delayMs(appContext))
            refreshBrowserWhitelist()
        }
    }

    fun cancelBrowserApprovalUnlock(pkg: String) {
        val lowerPkg = pkg.trim().lowercase()
        BlockerStore.cancelSettingUnlockTarget(appContext, "browser_allow_$lowerPkg")
        refreshBrowserWhitelist()
    }

    // --- Action Methods ---

    fun toggleProtection(enable: Boolean) {
        val p = BlockerStore.prefs(appContext)
        if (enable) {
            com.blocker.MonotonicClockGuard.cancelTimer(appContext, "pending_protection")
            com.blocker.MonotonicClockGuard.cancelTimer(appContext, "open_protection")
            com.blocker.ProtectionStateCache.setProtectionActive(appContext, true)
            DeviceOwnerHelper.updateUninstallBlocked(appContext, true)
            com.blocker.DeviceOwnerController.applyProtectionPolicies(appContext, _blockedApps.value)
            com.blocker.BlockerForegroundService.start(appContext)
            runCatching {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                am?.appTasks?.forEach { it.setExcludeFromRecents(true) }
            }
            p.edit()
                .putBoolean("active", true)
                .remove("pending_protection")
                .remove("open_protection")
                .commit()
            BlockerStore.updateIntegrityHmac(appContext)
            com.blocker.DebuggingEnforcementController.enforceOnProtectionActivated(appContext)
            refreshProtection()
        } else {
            // Check if open window is active
            val openUntil = p.getLong("open_protection", 0L)
            if (openUntil > 0L && BlockerStore.guardOpen(appContext, "protection")) {
                confirmProtectionOff()
            } else {
                val currentPending = p.getLong("pending_protection", 0L)
                if (currentPending == 0L || BlockerStore.isTimerExpired(appContext, "pending_protection", currentPending)) {
                    val delayMs = BlockerStore.delayMs(appContext)
                    val projected = BlockerStore.startMonotonicPendingTarget(appContext, "pending_protection", delayMs)
                    com.blocker.MonotonicClockGuard.cancelTimer(appContext, "open_protection")
                    p.edit()
                        .putLong("pending_protection", projected)
                        .remove("open_protection")
                        .apply()
                    BlockerStore.updateIntegrityHmac(appContext)
                    refreshProtection()
                }
            }
        }
    }

    fun cancelProtectionPending() {
        com.blocker.MonotonicClockGuard.cancelTimer(appContext, "pending_protection")
        com.blocker.MonotonicClockGuard.cancelTimer(appContext, "open_protection")
        val p = BlockerStore.prefs(appContext)
        p.edit()
            .remove("pending_protection")
            .remove("open_protection")
            .apply()
        BlockerStore.updateIntegrityHmac(appContext)
        refreshProtection()
    }

    fun confirmProtectionOff() {
        val p = BlockerStore.prefs(appContext)
        val openUntil = p.getLong("open_protection", 0L)
        val pendingUntil = p.getLong("pending_protection", 0L)
        val openOk = openUntil > 0L && BlockerStore.guardOpen(appContext, "protection")
        val pendingOk = pendingUntil > 0L && BlockerStore.isTimerExpired(appContext, "pending_protection", pendingUntil)
        if (openOk || pendingOk) {
            com.blocker.DeviceOwnerController.releaseProtectionPolicies(appContext, _blockedApps.value)
            DeviceOwnerHelper.updateUninstallBlocked(appContext, false)
            DeviceOwnerHelper.clearDisallowSafeBoot(appContext)
            // Programmatically deactivate Device Admin so user can uninstall freely (unless Device Owner)
            if (!com.blocker.DeviceOwnerController.isDeviceOwner(appContext)) {
                val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                if (dpm != null) {
                    val admin = ComponentName(appContext, BlockerDeviceAdminReceiver::class.java)
                    runCatching { dpm.removeActiveAdmin(admin) }
                }
            }
            com.blocker.MonotonicClockGuard.cancelTimer(appContext, "pending_protection")
            com.blocker.MonotonicClockGuard.cancelTimer(appContext, "open_protection")
            com.blocker.FocusScheduleLockController.clearLegacyGlobalLock(appContext)
            com.blocker.ProtectionStateCache.setProtectionActive(appContext, false)
            p.edit()
                .putBoolean("active", false)
                .remove("pending_protection")
                .remove("open_protection")
                .commit()
            BlockerStore.updateIntegrityHmac(appContext)
            refreshProtection()
            refreshPermissions()
        }
    }

    fun cancelProtectionRequest() {
        com.blocker.MonotonicClockGuard.cancelTimer(appContext, "pending_protection")
        com.blocker.MonotonicClockGuard.cancelTimer(appContext, "open_protection")
        val p = BlockerStore.prefs(appContext)
        p.edit()
            .remove("pending_protection")
            .remove("open_protection")
            .apply()
        BlockerStore.updateIntegrityHmac(appContext)
        refreshProtection()
    }

    fun setDelayDays(days: Int = 1) {
        // Enforce strict 24-hour waiting timer
        BlockerStore.prefs(appContext).edit().putInt("delay_days", 1).apply()
        BlockerStore.updateIntegrityHmac(appContext)
        refreshProtection()
    }

    // --- Parental Security & App Lock Actions ---

    fun refreshSecurityLock() {
        val enabled = BlockerStore.isParentLockEnabled(appContext)
        val hasPass = BlockerStore.hasParentPassword(appContext)
        _securityLockState.value = _securityLockState.value.copy(
            isParentLockEnabled = enabled && hasPass,
            hasPasswordSet = hasPass
        )
    }

    fun unlockAppWithPassword(password: String): Boolean {
        if (!_securityLockState.value.isParentLockEnabled) {
            _securityLockState.value = _securityLockState.value.copy(isAppUnlocked = true)
            return true
        }
        val ok = BlockerStore.verifyParentPassword(appContext, password)
        if (ok) {
            _securityLockState.value = _securityLockState.value.copy(isAppUnlocked = true)
        }
        return ok
    }

    fun lockApp() {
        _securityLockState.value = _securityLockState.value.copy(isAppUnlocked = false)
    }

    fun setParentPassword(password: String): Boolean {
        val check = BlockerStore.validatePasswordStrength(password)
        if (!check.isValid) return false
        BlockerStore.setParentPassword(appContext, password)
        refreshSecurityLock()
        _securityLockState.value = _securityLockState.value.copy(isAppUnlocked = true)
        return true
    }

    fun setParentLockEnabled(enabled: Boolean, currentPassword: String): Boolean {
        if (!enabled) {
            if (BlockerStore.hasParentPassword(appContext)) {
                if (!BlockerStore.verifyParentPassword(appContext, currentPassword)) {
                    return false
                }
            }
        }
        BlockerStore.setParentLockEnabled(appContext, enabled)
        refreshSecurityLock()
        return true
    }

    fun changeParentPassword(currentPassword: String, newPassword: String): Boolean {
        if (BlockerStore.hasParentPassword(appContext)) {
            if (!BlockerStore.verifyParentPassword(appContext, currentPassword)) {
                return false
            }
        }
        val check = BlockerStore.validatePasswordStrength(newPassword)
        if (!check.isValid) return false
        BlockerStore.setParentPassword(appContext, newPassword)
        refreshSecurityLock()
        return true
    }

    fun setPreventPowerOff(enable: Boolean) {
        if (enable) {
            BlockerStore.setPreventPowerOff(appContext, true)
            BlockerStore.cancelPowerOffCooldown(appContext)
            refreshProtection()
        } else {
            val cooldownUntil = BlockerStore.powerOffCooldownUntil(appContext)
            if (cooldownUntil > 0L && BlockerStore.isTimerExpired(appContext, "pending_power_off_cooldown", cooldownUntil)) {
                BlockerStore.setPreventPowerOff(appContext, false)
                BlockerStore.cancelPowerOffCooldown(appContext)
                refreshProtection()
            } else if (cooldownUntil == 0L) {
                val cooldownDuration = if (BlockerStore.isTimerDebug()) BlockerStore.resolveUnlockDelayDurationMs(appContext) else 2L * 60L * 60L * 1000L
                BlockerStore.startPowerOffCooldown(appContext, cooldownDuration)
                refreshProtection()
            }
        }
    }

    fun cancelPowerOffCooldown() {
        BlockerStore.cancelPowerOffCooldown(appContext)
        refreshProtection()
    }

    fun refreshWeeklyInsights() {
        _weeklyInsights.value = com.blocker.WeeklyInsightsStore.getSummary(appContext)
    }

    fun setAppThemeMode(mode: String) {
        BlockerStore.setAppThemeMode(appContext, mode)
        _appThemeMode.value = BlockerStore.appThemeMode(appContext)
    }

    fun setPopupLanguage(lang: String) {
        BlockerStore.setPopupLanguage(appContext, lang)
        refreshProtection()
    }

    fun setPopupMessageMode(mode: String) {
        BlockerStore.setPopupMessageMode(appContext, mode)
        refreshProtection()
    }

    fun setCustomPopupHeading(heading: String) {
        BlockerStore.setCustomPopupHeading(appContext, heading)
        refreshProtection()
    }

    fun setCustomPopupMessage(msg: String) {
        BlockerStore.setCustomPopupMessage(appContext, msg)
        refreshProtection()
    }

    fun setPopupDurationSeconds(seconds: Int) {
        BlockerStore.setPopupDurationSeconds(appContext, seconds)
        refreshProtection()
    }

    fun setBankingMode(active: Boolean) {
        BlockerStore.setBankingMode(appContext, active)
        refreshProtection()
    }

    fun setAutoPauseBanking(active: Boolean) {
        BlockerStore.setAutoPauseBanking(appContext, active)
        refreshProtection()
    }

    fun setFacebookReelsBlocked(blocked: Boolean) {
        BlockerStore.setGranularToggle(appContext, "block_fb_reels", blocked)
        if (!blocked) {
            FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
            FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
        }
        RuleSnapshotHolder.syncFromStore(appContext)
        refreshProtection()
        refreshDistractionShield()
        refreshDebuggingUnlockState()
    }

    fun toggleAppBlock(pkg: String) {
        val current = _blockedApps.value.toMutableSet()
        if (current.contains(pkg)) {
            if (BlockerStore.active(appContext) || BlockerStore.focusActive(appContext)) {
                requestAppUnblock(pkg)
                return
            }
            current.remove(pkg)
            com.blocker.MonotonicClockGuard.cancelAppUnblockTimer(appContext, pkg)
            com.blocker.DeviceOwnerController.syncBlockedPackages(appContext, setOf(pkg), suspend = false)
        } else {
            current.add(pkg)
            com.blocker.MonotonicClockGuard.cancelAppUnblockTimer(appContext, pkg)
            if (BlockerStore.active(appContext)) {
                com.blocker.DeviceOwnerController.syncBlockedPackages(appContext, setOf(pkg), suspend = true)
            }
        }
        BlockerStore.putSet(appContext, "apps", current)
        _blockedApps.value = current
        _pendingAppUnblocks.value = com.blocker.MonotonicClockGuard.getPendingAppUnblocks(appContext)

        // Update list
        _installedApps.value = _installedApps.value.map {
            if (it.packageName == pkg) it.copy(isBlocked = current.contains(pkg)) else it
        }
    }

    fun requestAppUnblock(pkg: String) {
        if (!BlockerStore.active(appContext) && !BlockerStore.focusActive(appContext)) {
            val current = _blockedApps.value.toMutableSet()
            current.remove(pkg)
            BlockerStore.putSet(appContext, "apps", current)
            _blockedApps.value = current
            com.blocker.DeviceOwnerController.syncBlockedPackages(appContext, setOf(pkg), suspend = false)
            _installedApps.value = _installedApps.value.map {
                if (it.packageName == pkg) it.copy(isBlocked = false) else it
            }
            return
        }
        val durationMs = BlockerStore.resolveUnlockDelayDurationMs(appContext)
        com.blocker.MonotonicClockGuard.startAppUnblockTimer(appContext, pkg, durationMs)
        _pendingAppUnblocks.value = com.blocker.MonotonicClockGuard.getPendingAppUnblocks(appContext)
    }

    fun cancelAppUnblock(pkg: String) {
        com.blocker.MonotonicClockGuard.cancelAppUnblockTimer(appContext, pkg)
        _pendingAppUnblocks.value = com.blocker.MonotonicClockGuard.getPendingAppUnblocks(appContext)
    }

    fun tickPendingAppUnblocks() {
        val completed = com.blocker.MonotonicClockGuard.checkAndCompletePendingAppUnblocks(appContext)
        if (completed.isNotEmpty()) {
            val current = _blockedApps.value.toMutableSet()
            var changed = false
            for (pkg in completed) {
                if (current.remove(pkg)) changed = true
            }
            if (changed) {
                BlockerStore.putSet(appContext, "apps", current)
                _blockedApps.value = current
                com.blocker.DeviceOwnerController.syncBlockedPackages(appContext, completed.toSet(), suspend = false)
                _installedApps.value = _installedApps.value.map {
                    if (it.packageName in completed) it.copy(isBlocked = false) else it
                }
            }
        }
        _pendingAppUnblocks.value = com.blocker.MonotonicClockGuard.getPendingAppUnblocks(appContext)
    }

    fun setAppLimit(pkg: String, limitMinutes: Int) {
        BlockerStore.setAppLimit(appContext, pkg, limitMinutes)
        _installedApps.value = _installedApps.value.map {
            if (it.packageName == pkg) it.copy(limitMinutes = limitMinutes) else it
        }
    }

    fun addDomain(domain: String) {
        val clean = domain.trim().lowercase().removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (clean.isEmpty()) return
        val current = _blockedDomains.value.toMutableSet()
        current.add(clean)
        BlockerStore.putSet(appContext, "domains", current)
        _blockedDomains.value = current
    }

    fun removeDomain(domain: String) {
        if (BlockerStore.active(appContext) || BlockerStore.focusActive(appContext)) {
            return
        }
        val current = _blockedDomains.value.toMutableSet()
        current.remove(domain)
        BlockerStore.putSet(appContext, "domains", current)
        _blockedDomains.value = current
    }

    fun refreshSiteUsageLimits() {
        _siteUsageLimits.value = BlockerStore.getSiteUsageLimits(appContext)
    }

    fun addSiteUsageLimit(pattern: String, dailyLimitMinutes: Int): com.blocker.SiteLimitMutationResult {
        val (result, updated) = BlockerStore.addSiteUsageLimit(appContext, pattern, dailyLimitMinutes)
        _siteUsageLimits.value = updated
        return result
    }

    fun removeSiteUsageLimit(pattern: String): com.blocker.SiteLimitMutationResult {
        val (result, updated) = BlockerStore.removeSiteUsageLimit(appContext, pattern)
        _siteUsageLimits.value = updated
        return result
    }

    fun requestDeleteSiteUsageLimit(pattern: String) {
        _siteUsageLimits.value = BlockerStore.requestDeleteSiteUsageLimit(appContext, pattern)
    }

    fun cancelDeleteSiteUsageLimit(pattern: String) {
        _siteUsageLimits.value = BlockerStore.cancelDeleteSiteUsageLimit(appContext, pattern)
    }

    fun addKeyword(keyword: String) {
        val clean = keyword.trim().lowercase()
        if (clean.isEmpty()) return
        val current = _blockedKeywords.value.toMutableSet()
        current.add(clean)
        BlockerStore.putSet(appContext, "keywords", current)
        _blockedKeywords.value = current
    }

    fun removeKeyword(keyword: String) {
        if (BlockerStore.active(appContext) || BlockerStore.focusActive(appContext)) {
            return
        }
        val current = _blockedKeywords.value.toMutableSet()
        current.remove(keyword)
        BlockerStore.putSet(appContext, "keywords", current)
        _blockedKeywords.value = current
    }

    fun hasDndAccess(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            return nm?.isNotificationPolicyAccessGranted == true
        }
        return true
    }

    fun requestDndAccess(context: Context, returnRoute: String = "focus") {
        com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.DND_ACCESS)
        com.blocker.PermissionAutoReturnMonitor.startWatching(appContext, com.blocker.PermissionType.DND_ACCESS, returnRoute)
        val act = context.findActivity() ?: (context as? Activity)
        val launchedDirect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val detailIntent = Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS").apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (detailIntent.resolveActivity(context.packageManager) != null) {
                    if (act != null) act.startActivity(detailIntent) else context.startActivity(detailIntent)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        } else {
            false
        }
        var launchedFallback = false
        if (!launchedDirect) {
            launchedFallback = runCatching {
                val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (act != null) act.startActivity(intent) else context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        if (!launchedDirect && !launchedFallback) {
            com.blocker.PermissionAutoReturnMonitor.cancel()
        }
    }

    fun requestNotificationAccess(context: Context, returnRoute: String = "focus") {
        com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.NOTIFICATION_LISTENER)
        com.blocker.PermissionAutoReturnMonitor.startWatching(appContext, com.blocker.PermissionType.NOTIFICATION_LISTENER, returnRoute)
        val act = context.findActivity() ?: (context as? Activity)
        val listenerComponent = ComponentName(
            appContext,
            com.blocker.BlockerNotificationListenerService::class.java
        ).flattenToString()
        val launchedDetail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val detailIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                    putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (act != null) act.startActivity(detailIntent) else context.startActivity(detailIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        var launchedFallback = false
        if (!launchedDetail) {
            launchedFallback = runCatching {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (act != null) act.startActivity(intent) else context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        if (!launchedDetail && !launchedFallback) {
            com.blocker.PermissionAutoReturnMonitor.cancel()
        }
    }

    fun setSuppressNotificationsInFocus(enabled: Boolean) {
        val key = "suppress_notifications_in_focus"
        if (enabled) {
            BlockerStore.cancelSettingUnlockTarget(appContext, key)
            BlockerStore.setSuppressNotificationsInFocus(appContext, true)
            refreshFocusAndStudy()
            com.blocker.BlockerNotificationListenerService.sweepActiveNotificationsIfRunning()
        } else {
            val protActive = BlockerStore.active(appContext)
            val fActive = BlockerStore.focusActive(appContext)
            val sActive = BlockerStore.studyActive(appContext)
            if (protActive || fActive || sActive) {
                val target = BlockerStore.settingUnlockTarget(appContext, key)
                if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$key", target)) {
                    BlockerStore.cancelSettingUnlockTarget(appContext, key)
                    BlockerStore.setSuppressNotificationsInFocus(appContext, false)
                    refreshFocusAndStudy()
                } else if (target == 0L) {
                    val delayMs = BlockerStore.delayMs(appContext)
                    BlockerStore.startSettingUnlock(appContext, key, delayMs)
                    refreshFocusAndStudy()
                }
            } else {
                BlockerStore.setSuppressNotificationsInFocus(appContext, false)
                refreshFocusAndStudy()
            }
        }
    }

    fun cancelSuppressNotificationsUnlock() {
        BlockerStore.cancelSettingUnlockTarget(appContext, "suppress_notifications_in_focus")
        refreshFocusAndStudy()
    }

    fun setStudyAutoDnd(enabled: Boolean) {
        BlockerStore.prefs(appContext).edit().putBoolean("study_auto_dnd", enabled).apply()
        refreshFocusAndStudy()
    }

    fun isWifiEnabled(): Boolean = BlockerStore.isWifiEnabled(appContext)

    fun toggleWifi(context: Context) {
        if (isWifiEnabled()) {
            BlockerStore.disableWifi(appContext)
        } else {
            BlockerStore.restoreWifi(appContext)
            runCatching {
                val wm = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                wm?.isWifiEnabled = true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openWifiSettings(context)
        }
    }

    fun setStudyAutoWifi(enabled: Boolean) {
        BlockerStore.prefs(appContext).edit().putBoolean("study_auto_wifi", enabled).apply()
        refreshFocusAndStudy()
    }

    fun openWifiSettings(context: Context) {
        com.blocker.PermissionFlowTracker.isLaunchingPermissionIntent = true
        MainActivity.isLaunchingExternal = true
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val act = context.findActivity() ?: (context as? Activity)
        if (act != null) act.startActivity(intent) else context.startActivity(intent)
    }

    fun openDataSettings(context: Context) {
        com.blocker.PermissionFlowTracker.isLaunchingPermissionIntent = true
        MainActivity.isLaunchingExternal = true
        val intent = Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val act = context.findActivity() ?: (context as? Activity)
        try {
            if (act != null) act.startActivity(intent) else context.startActivity(intent)
        } catch (_: Throwable) {
            try {
                val fallback = Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (act != null) act.startActivity(fallback) else context.startActivity(fallback)
            } catch (_: Throwable) {
                openPermissionSettings(context, "settings")
            }
        }
    }

    fun startStudySession(focusMinutes: Int, breakMinutes: Int, rounds: Int) {
        BlockerStore.startStudy(appContext, focusMinutes, breakMinutes, rounds)
        if (BlockerStore.prefs(appContext).getBoolean("study_auto_dnd", true) && hasDndAccess()) {
            BlockerStore.muteNotifications(appContext)
        }
        if (BlockerStore.prefs(appContext).getBoolean("study_auto_wifi", true)) {
            BlockerStore.disableWifi(appContext)
        }
        refreshFocusAndStudy()
        com.blocker.BlockerNotificationListenerService.sweepActiveNotificationsIfRunning()
    }

    fun endStudySession() {
        com.blocker.FocusNotificationManager.onSessionCancelled(appContext)
        BlockerStore.endStudySession(appContext)
        BlockerStore.restoreNotifications(appContext)
        BlockerStore.restoreWifi(appContext)
        refreshFocusAndStudy()
    }

    fun skipStudyBreak() {
        BlockerStore.skipStudyBreak(appContext)
        refreshFocusAndStudy()
    }

    fun startQuickFocus(minutes: Int) {
        if (isFocusCurrentlyLocked()) return
        BlockerStore.startQuickFocusTimer(appContext, minutes * 60_000L)
        BlockerStore.cancelPendingFocusUnlock(appContext)
        refreshFocusAndStudy()
        com.blocker.BlockerNotificationListenerService.sweepActiveNotificationsIfRunning()
        runCatching { com.blocker.FocusNotificationManager.onTick(appContext) }
    }

    fun endQuickFocus() {
        com.blocker.FocusStopController.completeStopFocusNow(appContext)
        BlockerStore.clearQuickFocusTimer(appContext)
        BlockerStore.cancelPendingFocusUnlock(appContext)
        refreshFocusAndStudy()
    }

    fun requestEndQuickFocus() {
        if (com.blocker.FocusStopController.reconcileIfExpired(appContext)) {
            refreshFocusAndStudy()
            return
        }
        val fActive = BlockerStore.focusActive(appContext)
        val protActive = BlockerStore.active(appContext)
        if (fActive || protActive) {
            if (!com.blocker.FocusStopController.isStopWaitPending(appContext)) {
                val delayMs = BlockerStore.delayMs(appContext)
                com.blocker.FocusStopController.startStopWait(appContext, delayMs)
                refreshFocusAndStudy()
            }
        } else {
            endQuickFocus()
        }
    }

    fun cancelFocusUnlock() {
        com.blocker.FocusStopController.cancelStopWait(appContext)
        BlockerStore.cancelPendingFocusUnlock(appContext)
        refreshFocusAndStudy()
    }

    fun refreshDistractionShield() {
        val pendingMap = mutableMapOf<String, Long>()
        for (k in listOf(
            "block_yt_shorts",
            "block_insta_reels",
            "block_insta_search",
            "block_fb_reels",
            "enforce_safesearch_guard"
        )) {
            val projected = BlockerStore.getProjectedPendingWallTarget(appContext, "pending_setting_$k")
            if (projected > 0L) pendingMap[k] = projected
        }
        val instaReels = BlockerStore.granularToggle(appContext, "block_insta_reels", false)
        val instaSearch = BlockerStore.granularToggle(appContext, "block_insta_search", false)
        val fbReels = BlockerStore.granularToggle(appContext, "block_fb_reels", false)
        val ytShorts = BlockerStore.granularToggle(appContext, "block_yt_shorts", false)
        _distractionShield.value = DistractionShieldState(
            blockYtShorts = ytShorts,
            blockYoutubeShorts = ytShorts,
            blockInstaReels = instaReels,
            blockInstaSearch = instaSearch,
            blockInstagramReels = instaReels,
            blockInstagramExplore = instaSearch,
            blockFbReels = fbReels,
            blockFacebookReels = fbReels,
            blockIncognitoMode = false,
            enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(appContext),
            pendingUnlocks = pendingMap
        )
        RuleSnapshotHolder.syncFromStore(appContext)
    }

    fun toggleDistraction(key: String, enabled: Boolean) {
        val canonicalKey = if (key == "block_facebook_reels") "block_fb_reels" else key
        if (canonicalKey == "block_incognito_mode") return
        if (enabled) {
            BlockerStore.cancelSettingUnlockTarget(appContext, canonicalKey)
            BlockerStore.prefs(appContext).edit().putBoolean(canonicalKey, true).remove("block_facebook_reels").apply()
            refreshDistractionShield()
            if (canonicalKey == "enforce_safesearch_guard") {
                com.blocker.DeviceOwnerController.syncSafeSearchRestrictions(appContext)
            }
        } else {
            val protActive = BlockerStore.active(appContext)
            val fActive = BlockerStore.focusActive(appContext)
            if (protActive || fActive) {
                val target = BlockerStore.settingUnlockTarget(appContext, canonicalKey)
                if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$canonicalKey", target)) {
                    BlockerStore.cancelSettingUnlockTarget(appContext, canonicalKey)
                    BlockerStore.prefs(appContext).edit().putBoolean(canonicalKey, false).remove("block_facebook_reels").apply()
                    if (canonicalKey == "block_fb_reels") {
                        FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                        FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                    }
                    refreshDistractionShield()
                    if (canonicalKey == "enforce_safesearch_guard") {
                        com.blocker.DeviceOwnerController.syncSafeSearchRestrictions(appContext)
                    }
                } else if (target == 0L) {
                    val delayMs = BlockerStore.delayMs(appContext)
                    BlockerStore.startSettingUnlock(appContext, canonicalKey, delayMs)
                    refreshDistractionShield()
                }
            } else {
                BlockerStore.prefs(appContext).edit().putBoolean(canonicalKey, false).remove("block_facebook_reels").apply()
                if (canonicalKey == "block_fb_reels") {
                    FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                    FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                }
                refreshDistractionShield()
                if (canonicalKey == "enforce_safesearch_guard") {
                    com.blocker.DeviceOwnerController.syncSafeSearchRestrictions(appContext)
                }
            }
        }
    }

    fun cancelDistractionUnlock(key: String) {
        val canonicalKey = if (key == "block_facebook_reels") "block_fb_reels" else key
        BlockerStore.cancelSettingUnlockTarget(appContext, canonicalKey)
        refreshDistractionShield()
        refreshDebuggingUnlockState()
    }

    fun addSchedule(label: String, startMin: Int, endMin: Int, allowedApps: Set<String> = emptySet(), daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)) {
        val filteredAllowed = allowedApps.filterNotTo(LinkedHashSet()) {
            com.blocker.SystemExemptions.isFocusLockedSettingsPackage(appContext, it)
        }
        val current = BlockerStore.schedules(appContext).toMutableList()
        val nowMs = System.currentTimeMillis()
        var id = "sched_$nowMs"
        var suffix = 1
        while (current.any { it.id == id }) {
            id = "sched_${nowMs}_$suffix"
            suffix++
        }
        current.add(FocusSchedule(id = id, label = label.ifBlank { "Focus Window" }, startMin = startMin.coerceIn(0, 1439), endMin = endMin.coerceIn(0, 1439), enabled = true, allowedApps = filteredAllowed, allowedPackages = filteredAllowed, daysOfWeek = daysOfWeek))
        BlockerStore.putSchedules(appContext, current)
        refreshFocusAndStudy()
    }

    fun requestUnlockScheduleForChange(id: String) {
        val exists = BlockerStore.schedules(appContext).any { it.id == id }
        if (!exists) return
        com.blocker.FocusScheduleLockController.requestUnlockIfProtected(appContext, id)
        refreshFocusAndStudy()
    }

    fun updateSchedule(id: String, label: String, startMin: Int, endMin: Int, enabled: Boolean, allowedApps: Set<String>, daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)) {
        val current = BlockerStore.schedules(appContext)
        val existing = current.find { it.id == id } ?: return
        val outcome = com.blocker.FocusScheduleLockController.attemptMutation(
            context = appContext,
            scheduleId = id,
            isThisScheduleActiveNow = existing.isRunningAt()
        )
        if (outcome != com.blocker.FocusScheduleLockController.MutationOutcome.ALLOWED) {
            refreshFocusAndStudy()
            return
        }
        val filteredAllowed = allowedApps.filterNotTo(LinkedHashSet()) {
            com.blocker.SystemExemptions.isFocusLockedSettingsPackage(appContext, it)
        }
        val updated = current.map {
            if (it.id == id) it.copy(label = label.ifBlank { it.label }, startMin = startMin.coerceIn(0, 1439), endMin = endMin.coerceIn(0, 1439), enabled = enabled, allowedApps = filteredAllowed, allowedPackages = filteredAllowed, daysOfWeek = daysOfWeek) else it
        }
        BlockerStore.putSchedules(appContext, updated)
        com.blocker.FocusScheduleLockController.clearAfterCompletedChange(appContext, id)
        refreshFocusAndStudy()
    }

    fun toggleScheduleEnabled(id: String, enabled: Boolean) {
        requestToggleScheduleEnabled(id, enabled)
    }

    fun requestToggleScheduleEnabled(id: String, enabled: Boolean) {
        val current = BlockerStore.schedules(appContext)
        val existing = current.find { it.id == id } ?: return
        if (enabled) {
            val updated = current.map { if (it.id == id) it.copy(enabled = true) else it }
            BlockerStore.putSchedules(appContext, updated)
            com.blocker.FocusScheduleLockController.clearAfterCompletedChange(appContext, id)
            BlockerStore.cancelScheduleUnlock(appContext, id)
            refreshFocusAndStudy()
            return
        }
        val outcome = com.blocker.FocusScheduleLockController.attemptMutation(
            context = appContext,
            scheduleId = id,
            isThisScheduleActiveNow = existing.isRunningAt()
        )
        if (outcome != com.blocker.FocusScheduleLockController.MutationOutcome.ALLOWED) {
            refreshFocusAndStudy()
            return
        }
        val updated = current.map { if (it.id == id) it.copy(enabled = false) else it }
        BlockerStore.putSchedules(appContext, updated)
        com.blocker.FocusScheduleLockController.clearAfterCompletedChange(appContext, id)
        BlockerStore.cancelScheduleUnlock(appContext, id)
        refreshFocusAndStudy()
    }

    fun deleteSchedule(id: String) {
        requestDeleteSchedule(id)
    }

    fun requestDeleteSchedule(id: String) {
        val current = BlockerStore.schedules(appContext)
        val existing = current.find { it.id == id } ?: return
        val outcome = com.blocker.FocusScheduleLockController.attemptMutation(
            context = appContext,
            scheduleId = id,
            isThisScheduleActiveNow = existing.isRunningAt()
        )
        if (outcome != com.blocker.FocusScheduleLockController.MutationOutcome.ALLOWED) {
            refreshFocusAndStudy()
            return
        }
        val remaining = current.filter { it.id != id }
        BlockerStore.putSchedules(appContext, remaining)
        com.blocker.FocusScheduleLockController.clearAfterCompletedChange(appContext, id)
        BlockerStore.cancelScheduleUnlock(appContext, id)
        refreshFocusAndStudy()
    }

    fun cancelScheduleUnlock(id: String) {
        com.blocker.FocusScheduleLockController.cancelUnlockRequest(appContext, id)
        BlockerStore.cancelScheduleUnlock(appContext, id)
        refreshFocusAndStudy()
    }

    fun isScheduleActiveNow(s: FocusSchedule): Boolean = s.isRunningAt()

    fun isFocusCurrentlyLocked(): Boolean {
        val isManualFocusRunningNow = BlockerStore.focusRemainingMs(appContext) > 0L
        val isStudyLockdownRunningNow = _studyState.value.active
        val isScheduleRunningNow = _focusState.value.schedules.any { BlockerStore.scheduleIsActiveNow(it, appContext) }
        val isPrayerRunningNow = BlockerStore.anyPrayerActiveNow(appContext)
        return isManualFocusRunningNow || isStudyLockdownRunningNow || isScheduleRunningNow || isPrayerRunningNow
    }

    private fun disablePrayerSlotImmediate(slotId: String) {
        val updated = BlockerStore.prayerSlots(appContext).map {
            if (it.id == slotId) it.copy(isEnabled = false) else it
        }
        BlockerStore.putPrayerSlots(appContext, updated)
        BlockerStore.cancelPendingPrayerUnlock(appContext, slotId)
        BlockerStore.syncPrayerAutoDnd(appContext)
        refreshFocusAndStudy()
    }

    fun requestTogglePrayerSlot(slotId: String, enabled: Boolean) {
        if (enabled) {
            val updated = BlockerStore.prayerSlots(appContext).map {
                if (it.id == slotId) it.copy(isEnabled = true) else it
            }
            BlockerStore.putPrayerSlots(appContext, updated)
            BlockerStore.cancelPendingPrayerUnlock(appContext, slotId)
            BlockerStore.syncPrayerAutoDnd(appContext)
            refreshFocusAndStudy()
        } else {
            val protActive = BlockerStore.active(appContext)
            if (protActive) {
                val pending = BlockerStore.pendingPrayerUnlockUntil(appContext, slotId)
                if (pending > 0L && BlockerStore.isTimerExpired(appContext, "pending_prayer_unlock_$slotId", pending)) {
                    disablePrayerSlotImmediate(slotId)
                } else if (pending == 0L) {
                    val delayMs = BlockerStore.resolveUnlockDelayDurationMs(appContext)
                    BlockerStore.startPendingPrayerUnlock(appContext, slotId, delayMs)
                    refreshFocusAndStudy()
                }
            } else {
                disablePrayerSlotImmediate(slotId)
            }
        }
    }

    fun cancelPrayerSlotUnlock(slotId: String) {
        BlockerStore.cancelPendingPrayerUnlock(appContext, slotId)
        refreshFocusAndStudy()
    }

    fun updatePrayerSlotConfig(
        slotId: String,
        startHour24: Int,
        startMinute: Int,
        durationMinutes: Int,
        autoDnd: Boolean
    ) {
        val updated = BlockerStore.prayerSlots(appContext).map {
            if (it.id == slotId) {
                it.copy(
                    startHour24 = startHour24.coerceIn(0, 23),
                    startMinute = startMinute.coerceIn(0, 59),
                    durationMinutes = durationMinutes.coerceIn(10, 90),
                    autoDnd = autoDnd
                )
            } else it
        }
        BlockerStore.putPrayerSlots(appContext, updated)
        BlockerStore.syncPrayerAutoDnd(appContext)
        refreshFocusAndStudy()
    }

    fun saveSchedules(list: List<FocusSchedule>) {
        val current = BlockerStore.schedules(appContext)
        val nextById = list.associateBy { it.id }
        val sanitized = mutableListOf<FocusSchedule>()
        val changedUnlockedIds = mutableListOf<String>()

        for (existing in current) {
            val proposed = nextById[existing.id]
            val changedOrRemoved = proposed == null || proposed != existing
            if (!changedOrRemoved) {
                sanitized.add(existing)
                continue
            }
            if (proposed != null && !existing.enabled && proposed.enabled && proposed.copy(enabled = false) == existing) {
                sanitized.add(proposed)
                changedUnlockedIds.add(existing.id)
                continue
            }
            val outcome = com.blocker.FocusScheduleLockController.attemptMutation(
                context = appContext,
                scheduleId = existing.id,
                isThisScheduleActiveNow = existing.isRunningAt()
            )
            if (outcome == com.blocker.FocusScheduleLockController.MutationOutcome.ALLOWED) {
                if (proposed != null) sanitized.add(proposed)
                changedUnlockedIds.add(existing.id)
            } else {
                sanitized.add(existing)
            }
        }
        val currentIds = current.map { it.id }.toSet()
        for (added in list) {
            if (!currentIds.contains(added.id)) {
                sanitized.add(added)
            }
        }
        BlockerStore.putSchedules(appContext, sanitized)
        changedUnlockedIds.forEach { com.blocker.FocusScheduleLockController.clearAfterCompletedChange(appContext, it) }
        refreshFocusAndStudy()
    }

    fun toggleAllowedFocusApp(pkg: String) {
        if (com.blocker.SystemExemptions.isFocusLockedSettingsPackage(appContext, pkg)) {
            return
        }
        val current = BlockerStore.focusApps(appContext).toMutableSet()
        val isCurrentlyAllowed = current.contains(pkg)
        val isFocusRunning = isFocusCurrentlyLocked()

        val shouldApply = evaluateInstantFocusAppTogglePure(
            isCurrentlyAllowed = isCurrentlyAllowed,
            isFocusActiveNow = isFocusRunning
        )
        if (!shouldApply) {
            // Active Focus Mode: disallow unblocking an already-blocked app until session ends (no 24h timer)
            return
        }

        if (!isCurrentlyAllowed) {
            current.add(pkg)
        } else {
            current.remove(pkg)
        }
        BlockerStore.cancelSettingUnlockTarget(appContext, "focus_apps")
        BlockerStore.prefs(appContext).edit().putStringSet("focus_apps", current).commit()
        com.blocker.data.RuleSnapshotHolder.syncFromStore(appContext)
        refreshFocusAndStudy()
    }

    companion object {
        /**
         * Pure policy for Instant Focus app list toggles (never starts a 24h cooldown timer):
         * - When Focus Mode is NOT active: both enabling and disabling apply immediately.
         * - When Focus Mode IS active: strengthening (removing from allowed = blocking an app) applies
         *   immediately; weakening (adding an already-blocked app to allowed) is disallowed until
         *   the active Focus session ends.
         */
        fun evaluateInstantFocusAppTogglePure(
            isCurrentlyAllowed: Boolean,
            isFocusActiveNow: Boolean
        ): Boolean {
            if (!isFocusActiveNow) return true
            // When Focus is active, only removing from allowed (blocking) is permitted immediately
            return isCurrentlyAllowed
        }
    }

    fun cancelFocusAppsUnlock() {
        BlockerStore.cancelSettingUnlockTarget(appContext, "focus_apps")
        refreshFocusAndStudy()
    }

    fun toggleScheduleAllowedApp(scheduleId: String, pkg: String) {
        if (com.blocker.SystemExemptions.isFocusLockedSettingsPackage(appContext, pkg)) {
            return
        }
        val currentSchedules = BlockerStore.schedules(appContext)
        val sched = currentSchedules.find { it.id == scheduleId } ?: return
        val currentApps = sched.allowedApps.toMutableSet()
        val isCurrentlyAllowed = currentApps.contains(pkg)
        val isActive = isScheduleActiveNow(sched)
        val protActive = _protectionState.value.isActive

        if (!isCurrentlyAllowed) {
            if (isActive) return
            // Adding a new allowed app to this schedule requires its 24h guard if Protection Mode is active
            val lockKey = "sched_apps_$scheduleId"
            if (protActive && !BlockerStore.isSettingGuardOpen(appContext, lockKey)) {
                val target = BlockerStore.settingUnlockTarget(appContext, lockKey)
                if (target > 0L && BlockerStore.isTimerExpired(appContext, "pending_setting_$lockKey", target)) {
                    BlockerStore.openSettingGuardWindow(appContext, lockKey)
                } else if (target == 0L) {
                    val delayMs = BlockerStore.resolveUnlockDelayDurationMs(appContext)
                    BlockerStore.startSettingUnlock(appContext, lockKey, delayMs)
                    refreshFocusAndStudy()
                    return
                } else {
                    return
                }
            }
            currentApps.add(pkg)
        } else {
            currentApps.remove(pkg)
        }

        val updated = currentSchedules.map {
            if (it.id == scheduleId) it.copy(allowedApps = currentApps, allowedPackages = currentApps) else it
        }
        BlockerStore.putSchedules(appContext, updated)
        refreshFocusAndStudy()
    }

    fun cancelScheduleAppsUnlock(scheduleId: String) {
        BlockerStore.cancelSettingUnlockTarget(appContext, "sched_apps_$scheduleId")
        refreshFocusAndStudy()
    }

    fun openPermissionSettings(context: Context, kind: String, returnRoute: String = "settings") {
        val pkg = appContext.packageName
        val permissionType = when (kind) {
            "overlay" -> com.blocker.PermissionType.OVERLAY
            "accessibility" -> com.blocker.PermissionType.ACCESSIBILITY
            "usageAccess" -> com.blocker.PermissionType.USAGE_ACCESS
            "notification" -> com.blocker.PermissionType.NOTIFICATION_LISTENER
            "dnd" -> com.blocker.PermissionType.DND_ACCESS
            "battery" -> com.blocker.PermissionType.BATTERY_UNRESTRICTED
            "exactAlarm" -> com.blocker.PermissionType.EXACT_ALARM
            "deviceAdmin" -> com.blocker.PermissionType.DEVICE_ADMIN
            else -> null
        }

        when (kind) {
            "overlay" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.OVERLAY)
            "dnd" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.DND_ACCESS)
            "notification" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.NOTIFICATION_LISTENER)
            "usageAccess" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.USAGE_ACCESS)
            "battery" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.BATTERY_UNRESTRICTED)
            "exactAlarm" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.EXACT_ALARM)
            "location" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.LOCATION)
            "deviceAdmin" -> com.blocker.PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.DEVICE_ADMIN)
            else -> {
                com.blocker.PermissionFlowTracker.isLaunchingPermissionIntent = true
                MainActivity.isLaunchingExternal = true
            }
        }

        if (permissionType != null) {
            com.blocker.PermissionAutoReturnMonitor.startWatching(appContext, permissionType, returnRoute)
        }

        if (kind == "deviceAdmin") {
            val adminComponent = ComponentName(context, BlockerDeviceAdminReceiver::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Blocker requires Device Administrator permission to prevent unauthorized uninstallation while protection is active."
                )
            }
            val act = context.findActivity() ?: (context as? Activity)
            val ok = runCatching {
                if (act != null) {
                    act.startActivity(intent)
                } else {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
                true
            }.getOrDefault(false)
            if (!ok) {
                val fallbackOk = runCatching {
                    val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS)
                    if (act != null) {
                        act.startActivity(fallback)
                    } else {
                        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(fallback)
                    }
                    true
                }.getOrDefault(false)
                if (!fallbackOk) {
                    com.blocker.PermissionAutoReturnMonitor.cancel()
                }
            }
            return
        }

        val listenerComponent = ComponentName(
            appContext,
            com.blocker.BlockerNotificationListenerService::class.java
        ).flattenToString()

        val tries: List<Intent> = when (kind) {
            "accessibility" -> listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "overlay" -> listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            )
            "usageAccess" -> listOf(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$pkg")),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            )
            "battery" -> listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            )
            "dnd" -> listOf(
                Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", Uri.parse("package:$pkg")),
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                Intent(Settings.ACTION_SOUND_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )
            "notification" -> buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    add(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent)
                        }
                    )
                }
                add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                add(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
            "exactAlarm" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$pkg")),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                )
            } else {
                listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            }
            "location" -> listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            )
            "settings" -> listOf(Intent(Settings.ACTION_SETTINGS))
            else -> emptyList()
        }

        var launchedAny = false
        val act = context.findActivity() ?: (context as? Activity)
        for (intent in tries) {
            try {
                if (act != null) {
                    act.startActivity(intent)
                } else {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
                launchedAny = true
                break
            } catch (_: Throwable) {
                try {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(intent)
                    launchedAny = true
                    break
                } catch (_: Throwable) {}
            }
        }
        if (!launchedAny) {
            com.blocker.PermissionAutoReturnMonitor.cancel()
        }
    }

    private fun Context.findActivity(): Activity? {
        var current = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}

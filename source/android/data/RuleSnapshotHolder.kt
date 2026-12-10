package com.blocker.data

import android.content.Context
import com.blocker.BlockerStore
import com.blocker.FocusSchedule
import com.blocker.NativeBlockerBridge
import com.blocker.PrayerSlot
import com.blocker.SecureTime
import java.io.File
import java.time.LocalDateTime

data class CompiledRuleSnapshot(
    val blockedApps: Set<String> = emptySet(),
    val blockedDomains: Set<String> = emptySet(),
    val blockedKeywords: Set<String> = emptySet(),
    val builtinDomains: Set<String> = emptySet(),
    val builtinKeywords: Set<String> = emptySet(),
    val builtinDomainCount: Int = 0,
    val builtinKeywordCount: Int = 0,
    val whitelist: Set<String> = emptySet(),
    val isProtectionActive: Boolean = false,
    val isShieldActive: Boolean = true,
    val blockIncognitoMode: Boolean = false,
    val enforceSafeSearchGuard: Boolean = true,
    val suppressNotificationsInFocus: Boolean = true,
    val blockInstagramReels: Boolean = false,
    val blockInstagramExplore: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val blockYoutubeShorts: Boolean = false,
    val focusUntilMs: Long = 0L,
    val isStudyRunning: Boolean = false,
    val manualFocusAllowedPackages: Set<String> = emptySet(),
    val schedules: List<FocusSchedule> = emptyList(),
    val skippedScheduleIds: Set<String> = emptySet(),
    val prayerSlots: List<PrayerSlot> = emptyList(),
    val prayerAllowedPackages: Set<String> = emptySet(),
    val syncedAtMs: Long = 0L
) {
    fun isManualFocusRunningNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        focusUntilMs > nowMs

    fun isManualFocusRunningMonotonic(context: Context): Boolean =
        focusUntilMs > 0L && com.blocker.MonotonicClockGuard.isActive(context, "focus_until")

    fun isStudyModeRunningNow(context: Context): Boolean =
        BlockerStore.studyActive(context)

    fun getActiveScheduleNow(context: Context? = null): FocusSchedule? =
        schedules.firstOrNull {
            it.enabled &&
                !skippedScheduleIds.contains(it.id) &&
                (context == null || !com.blocker.FocusStopController.isScheduleSkippedNow(context, it.id)) &&
                it.isRunningAt()
        }

    fun getActivePrayerSlotNow(): PrayerSlot? {
        val nowDt = LocalDateTime.now()
        val hasJumuah = prayerSlots.any { it.id == "JUMUAH" && it.isEnabled }
        return prayerSlots.firstOrNull { it.isRunningAt(nowDt, hasJumuah) }
    }
}

object RuleSnapshotHolder {
    @Volatile
    var snapshot: CompiledRuleSnapshot = CompiledRuleSnapshot()
        private set

    fun update(newSnapshot: CompiledRuleSnapshot) {
        snapshot = newSnapshot
    }

    fun syncFromStore(context: Context): CompiledRuleSnapshot {
        com.blocker.FocusStopController.reconcileIfExpired(context)
        val allowed = BlockerStore.focusApps(context)
        val enc = EncryptedBlocklistLoader.current
        val allSchedules = BlockerStore.schedules(context)
        val skippedIds = allSchedules
            .filter { com.blocker.FocusStopController.isScheduleSkippedNow(context, it.id) }
            .map { it.id }
            .toSet()
        val updated = CompiledRuleSnapshot(
            blockedApps = BlockerStore.set(context, "apps"),
            blockedDomains = BlockerStore.set(context, "domains"),
            blockedKeywords = BlockerStore.set(context, "keywords"),
            builtinDomains = enc.domainSet,
            builtinKeywords = enc.keywordSet,
            builtinDomainCount = enc.domainSet.size,
            builtinKeywordCount = enc.keywordSet.size,
            whitelist = BlockerStore.set(context, "whitelist"),
            isProtectionActive = BlockerStore.active(context),
            isShieldActive = BlockerStore.shield(context),
            blockIncognitoMode = false,
            enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(context),
            suppressNotificationsInFocus = BlockerStore.suppressNotificationsInFocus(context),
            blockInstagramReels = BlockerStore.granularToggle(context, "block_insta_reels", false),
            blockInstagramExplore = BlockerStore.granularToggle(context, "block_insta_search", false),
            blockFacebookReels = BlockerStore.granularToggle(context, "block_fb_reels", false),
            blockYoutubeShorts = BlockerStore.granularToggle(context, "block_yt_shorts", false),
            focusUntilMs = BlockerStore.focusUntil(context),
            isStudyRunning = BlockerStore.prefs(context).getBoolean("study_active", false),
            manualFocusAllowedPackages = allowed,
            schedules = allSchedules,
            skippedScheduleIds = skippedIds,
            prayerSlots = BlockerStore.prayerSlots(context),
            prayerAllowedPackages = allowed,
            syncedAtMs = android.os.SystemClock.elapsedRealtime()
        )
        snapshot = updated
        return updated
    }

    fun getFreshSnapshot(context: Context): CompiledRuleSnapshot {
        val current = snapshot
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val expiredStopWait = com.blocker.FocusStopController.reconcileIfExpired(context)
        if (expiredStopWait || current.syncedAtMs == 0L || (nowElapsed - current.syncedAtMs) > 2000L || nowElapsed < current.syncedAtMs) {
            return syncFromStore(context)
        }
        return current
    }
}

object MappedBlocklistEngine {
    fun load(context: Context): Boolean {
        EncryptedBlocklistLoader.initAsync(context)
        return runCatching {
            val customDomains = BlockerStore.set(context, "domains")
            val customKeywords = BlockerStore.set(context, "keywords")
            val binFile = File(context.filesDir, "blocklist.bin")
            if (customDomains.isEmpty() && customKeywords.isEmpty()) {
                if (binFile.exists()) runCatching { binFile.delete() }
                NativeBlockerBridge.unload()
                return true
            }
            if (binFile.exists() && binFile.length() > 0L) {
                NativeBlockerBridge.load(binFile)
            } else {
                BlockerStore.syncBinaryBlocklist(context)
            }
            true
        }.getOrDefault(false)
    }
}

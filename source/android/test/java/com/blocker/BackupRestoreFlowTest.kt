package com.blocker

import com.blocker.data.BlockerBackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreFlowTest {

    @Test
    fun backupRestoreFlowGuard_allowsSafPickerOnlyWhileActiveAndExpiresCleanly() {
        BackupRestoreFlowGuard.end()
        assertFalse(BackupRestoreFlowGuard.isActive(nowElapsedMs = 1_000L))
        assertFalse(BackupRestoreFlowGuard.isAllowedSafPackage("com.google.android.documentsui", 1_000L))

        BackupRestoreFlowGuard.beginForTest(
            safPackagesLower = setOf("com.oem.customdocumentsui"),
            nowElapsedMs = 10_000L
        )
        assertTrue(BackupRestoreFlowGuard.isActive(nowElapsedMs = 10_500L))
        assertTrue(BackupRestoreFlowGuard.isAllowedSafPackage("com.google.android.documentsui", 10_500L))
        assertTrue(BackupRestoreFlowGuard.isAllowedSafPackage("com.android.documentsui", 10_500L))
        assertTrue(BackupRestoreFlowGuard.isAllowedSafPackage("com.oem.customdocumentsui", 10_500L))
        assertFalse(BackupRestoreFlowGuard.isAllowedSafPackage("com.android.vending", 10_500L))
        assertFalse(BackupRestoreFlowGuard.isAllowedSafPackage("com.android.chrome", 10_500L))

        val expiredNow = 10_000L + BackupRestoreFlowGuard.MAX_WINDOW_MS + 1L
        assertFalse(BackupRestoreFlowGuard.isActive(nowElapsedMs = expiredNow))
        assertFalse(BackupRestoreFlowGuard.isAllowedSafPackage("com.google.android.documentsui", expiredNow))

        BackupRestoreFlowGuard.beginForTest(nowElapsedMs = 200_000L)
        assertTrue(BackupRestoreFlowGuard.isActive(200_100L))
        BackupRestoreFlowGuard.end()
        assertFalse(BackupRestoreFlowGuard.isActive(200_100L))
        assertFalse(BackupRestoreFlowGuard.isAllowedSafPackage("com.google.android.documentsui", 200_100L))
    }

    @Test
    fun backupJsonRoundTrip_preservesAllRulesSchedulesAndPreferencesWithoutLoss() {
        val original = BlockerBackupManager.BackupStateSnapshot(
            blockedApps = setOf("com.instagram.android", "com.zhiliaoapp.musically"),
            whitelistedApps = setOf("com.whatsapp"),
            appDailyLimits = mapOf("com.google.android.youtube" to 30),
            manualFocusAllowedApps = setOf("com.Slack"),
            schedules = listOf(
                FocusSchedule(
                    id = "sched_study",
                    label = "Morning Deep Work",
                    startMin = 480,
                    endMin = 720,
                    daysOfWeek = setOf(1, 2, 3, 4, 5),
                    enabled = true,
                    allowedApps = setOf("com.Slack")
                )
            ),
            blockedDomains = setOf("example.org", "badsite.net"),
            blockedKeywords = setOf("distractterm"),
            whitelistedKeywords = setOf("research"),
            blockYtShorts = true,
            blockInstaReels = true,
            blockInstaSearch = false,
            blockFbReels = true,
            enforceSafeSearchGuard = true,
            suppressNotificationsInFocus = true,
            preventPowerOff = true,
            popupLanguage = "bn"
        )

        val json = BlockerBackupManager.exportSnapshotToJson(original, timestampMs = 1_700_000_000_000L)
        val restoredRes = BlockerBackupManager.restoreSnapshotFromJson(
            jsonString = json,
            current = BlockerBackupManager.BackupStateSnapshot(),
            isProtectionActiveNow = false,
            isFocusOrStudyActiveNow = false
        )

        assertTrue(restoredRes.isSuccess)
        val restored = restoredRes.getOrThrow()
        assertEquals(original.blockedApps, restored.blockedApps)
        assertEquals(original.whitelistedApps, restored.whitelistedApps)
        assertEquals(original.appDailyLimits, restored.appDailyLimits)
        assertEquals(original.manualFocusAllowedApps, restored.manualFocusAllowedApps)
        assertEquals(1, restored.schedules.size)
        assertEquals("Morning Deep Work", restored.schedules.first().label)
        assertEquals(original.blockedDomains, restored.blockedDomains)
        assertEquals(original.blockedKeywords, restored.blockedKeywords)
        assertEquals(original.whitelistedKeywords, restored.whitelistedKeywords)
        assertEquals(original.blockFbReels, restored.blockFbReels)
        assertEquals(original.preventPowerOff, restored.preventPowerOff)
        assertEquals("bn", restored.popupLanguage)
    }

    @Test
    fun corruptOrUnrecognizedJson_returnsFailureWithoutThrowing() {
        val current = BlockerBackupManager.BackupStateSnapshot(
            blockedApps = setOf("com.keep.me"),
            blockedDomains = setOf("keep.org")
        )
        assertTrue(BlockerBackupManager.restoreSnapshotFromJson("", current, false, false).isFailure)
        assertTrue(BlockerBackupManager.restoreSnapshotFromJson("{not-json", current, false, false).isFailure)

        val nonBlocker = """{"version": 1, "unrelated": "data"}"""
        assertTrue(BlockerBackupManager.restoreSnapshotFromJson(nonBlocker, current, false, false).isFailure)

        val noVersion = """{"blockedApps": ["com.test"]}"""
        assertTrue(BlockerBackupManager.restoreSnapshotFromJson(noVersion, current, false, false).isFailure)
    }

    @Test
    fun restoreWhileProtectionOrScheduleLockActive_neverRelaxesProtectionOrLocks() {
        val lockedSchedule = FocusSchedule(
            id = "sched_locked",
            label = "Locked Window",
            startMin = 60,
            endMin = 180,
            daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
            enabled = true
        )
        val current = BlockerBackupManager.BackupStateSnapshot(
            schedules = listOf(lockedSchedule),
            blockYtShorts = true,
            enforceSafeSearchGuard = true,
            preventPowerOff = true,
            protectionActivePreserved = true
        )

        val weakeningBackupJson = """
            {
              "version": 1,
              "protectionActive": false,
              "schedules": [],
              "distractionShield": {
                "blockYtShorts": false,
                "enforceSafeSearchGuard": false,
                "preventPowerOff": false
              }
            }
        """.trimIndent()

        val res = BlockerBackupManager.restoreSnapshotFromJson(
            jsonString = weakeningBackupJson,
            current = current,
            isProtectionActiveNow = true,
            isFocusOrStudyActiveNow = true,
            lockedScheduleIds = setOf("sched_locked")
        )
        assertTrue(res.isSuccess)
        val restored = res.getOrThrow()
        assertTrue(restored.protectionActivePreserved)
        assertTrue(restored.blockYtShorts)
        assertTrue(restored.enforceSafeSearchGuard)
        assertTrue(restored.preventPowerOff)
        assertTrue(restored.schedules.any { it.id == "sched_locked" && it.enabled })
    }
}

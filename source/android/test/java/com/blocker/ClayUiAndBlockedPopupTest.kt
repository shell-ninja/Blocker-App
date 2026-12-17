package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClayUiAndBlockedPopupTest {

    private fun resolveAppFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("project/android/app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Missing file $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun blockedFullPageOverlay_enforcesStrict5sDuration_zeroButtons_andSingleInstanceReset() {
        var attachCount = 0
        var updateCount = 0
        var detachCount = 0
        var cancelCount = 0
        var scheduledDismissDelay = -1L
        var dismissAction: (() -> Unit)? = null

        val controller = BlockedFullPageOverlay.OverlayPolicyController(
            attachWindow = {
                attachCount++
                true
            },
            updateWindow = {
                updateCount++
            },
            detachWindowImmediate = {
                detachCount++
            },
            cancelTimers = {
                cancelCount++
                dismissAction = null
            },
            scheduleAutoDismiss = { delayMs, action ->
                scheduledDismissDelay = delayMs
                dismissAction = action
            },
            scheduleCountdownTick = { _, _ -> }
        )

        assertEquals(5_000L, BlockedFullPageOverlay.STRICT_DURATION_MS)
        assertFalse(controller.hasAnyButton)
        assertFalse(controller.isVisible)

        // First block event -> attaches once with 5s duration
        val shown1 = controller.showOrUpdate(
            headline = "Access Blocked",
            subtitle = "Blocked website rule triggered",
            subheading = "Protection Active",
            isWarningAccent = true,
            isLockIcon = false,
            nowElapsedMs = 10_000L,
            canDisplay = true
        )
        assertTrue(shown1)
        assertTrue(controller.isVisible)
        assertEquals(1, attachCount)
        assertEquals(1, controller.attachedWindowCount)
        assertEquals(0, updateCount)
        assertEquals(5_000L, scheduledDismissDelay)
        assertEquals(15_000L, controller.dismissAtElapsedMs)
        assertEquals(5, controller.remainingSeconds(10_000L))
        assertEquals(3, controller.remainingSeconds(12_100L))
        assertEquals(1, controller.remainingSeconds(14_800L))

        // Rapid second block event -> updates in place and resets 5s timer without stacking a 2nd window
        val shown2 = controller.showOrUpdate(
            headline = "Focus Mode Active",
            subtitle = "Blocked by Focus Mode: YouTube",
            subheading = "Focus Protection",
            isWarningAccent = false,
            isLockIcon = true,
            nowElapsedMs = 12_500L,
            canDisplay = true
        )
        assertTrue(shown2)
        assertTrue(controller.isVisible)
        assertEquals(1, attachCount) // never attached a second window
        assertEquals(1, updateCount)
        assertEquals(1, controller.attachedWindowCount)
        assertEquals("Focus Mode Active", controller.currentHeadline)
        assertEquals(5_000L, scheduledDismissDelay)
        assertEquals(17_500L, controller.dismissAtElapsedMs)

        // Auto-dismiss fires at 5_000 ms
        dismissAction?.invoke()
        assertFalse(controller.isVisible)
        assertEquals(0, controller.attachedWindowCount)
        assertEquals(1, detachCount)
    }

    @Test
    fun blockedFullPageOverlay_suppressesAndClearsOnKeyguardScreenOffOrCall() {
        var detachCount = 0
        val controller = BlockedFullPageOverlay.OverlayPolicyController(
            attachWindow = { true },
            updateWindow = {},
            detachWindowImmediate = { detachCount++ },
            cancelTimers = {},
            scheduleAutoDismiss = { _, _ -> },
            scheduleCountdownTick = { _, _ -> }
        )

        // Blocked while keyguard locked, screen off, or phone/emergency call active
        assertFalse(BlockedFullPageOverlay.OverlayPolicyController.canDisplay(isInteractive = false, isKeyguardLocked = false, isInPhoneOrRingtoneCall = false, isEmergencyOrCallPackage = false))
        assertFalse(BlockedFullPageOverlay.OverlayPolicyController.canDisplay(isInteractive = true, isKeyguardLocked = true, isInPhoneOrRingtoneCall = false, isEmergencyOrCallPackage = false))
        assertFalse(BlockedFullPageOverlay.OverlayPolicyController.canDisplay(isInteractive = true, isKeyguardLocked = false, isInPhoneOrRingtoneCall = true, isEmergencyOrCallPackage = false))
        assertFalse(BlockedFullPageOverlay.OverlayPolicyController.canDisplay(isInteractive = true, isKeyguardLocked = false, isInPhoneOrRingtoneCall = false, isEmergencyOrCallPackage = true))
        assertTrue(BlockedFullPageOverlay.OverlayPolicyController.canDisplay(isInteractive = true, isKeyguardLocked = false, isInPhoneOrRingtoneCall = false, isEmergencyOrCallPackage = false))

        assertFalse(
            controller.showOrUpdate(
                headline = "Access Blocked",
                subtitle = "Should not show over lock screen",
                nowElapsedMs = 1_000L,
                canDisplay = false
            )
        )
        assertFalse(controller.isVisible)
        assertEquals(0, controller.attachedWindowCount)

        // Show normally first, then simulate ACTION_SCREEN_OFF / incoming call / Keyguard lock
        assertTrue(
            controller.showOrUpdate(
                headline = "SafeSearch Locked",
                subtitle = "SafeSearch cannot be disabled",
                nowElapsedMs = 2_000L,
                canDisplay = true
            )
        )
        assertTrue(controller.isVisible)
        controller.dismissImmediately()
        assertFalse(controller.isVisible)
        assertEquals(0, controller.attachedWindowCount)
        assertEquals(1, detachCount)
    }

    @Test
    fun staticGuard_zeroBlurZeroUnsafeAccessibilityFlagsAndZeroButtonsInBlockedOverlay() {
        val javaRoot = resolveAppFile("src/main/java")
        val forbiddenTokens = listOf(
            "FLAG_BLUR_BEHIND",
            "blurBehindRadius",
            "Modifier.blur",
            "RenderEffect.createBlurEffect",
            "BlurMaskFilter",
            "TYPE_WINDOWS_CHANGED",
            "FLAG_RETRIEVE_INTERACTIVE_WINDOWS"
        )

        val ktFiles = javaRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty())
        for (kt in ktFiles) {
            val text = kt.readText()
            for (token in forbiddenTokens) {
                assertFalse(
                    "Found forbidden token '$token' in ${kt.name}",
                    text.contains(token)
                )
            }
        }

        val a11yXml = resolveAppFile("src/main/res/xml/accessibility_service_config.xml").readText()
        assertFalse(a11yXml.contains("typeWindowsChanged"))
        assertFalse(a11yXml.contains("flagRetrieveInteractiveWindows"))
        assertFalse(a11yXml.contains("canTakeScreenshot"))

        // Verify BlockedFullPageOverlay declares zero interactive dismiss buttons in source
        val blockedOverlayKt = resolveAppFile("src/main/java/com/blocker/BlockedFullPageOverlay.kt").readText()
        assertFalse(blockedOverlayKt.contains("Button("))
        assertFalse(blockedOverlayKt.contains("\"Close\""))
        assertFalse(blockedOverlayKt.contains("\"Dismiss\""))
        assertFalse(blockedOverlayKt.contains("\"Astaghfirullah\""))
    }
}

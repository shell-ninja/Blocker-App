package com.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectionActivationFlowTest {

    private class FakeBackend : ProtectionActivationBackend {
        override var storeProtectionActive: Boolean = false
        override var cacheProtectionActive: Boolean = false
        var enginesEngagedCount: Int = 0

        override fun engageProtectionEngines() {
            enginesEngagedCount++
        }
    }

    @Test
    fun homeToBriefingToFinalConfirm_andBackNavigation_keepsProtectionInactive() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        assertEquals(ProtectionRoutes.HOME, controller.currentRoute)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)

        // Home -> Review & Activate -> protection_briefing
        controller.onTapReviewAndActivate()
        assertEquals(
            listOf(ProtectionRoutes.HOME, ProtectionRoutes.PROTECTION_BRIEFING),
            controller.backStack
        )
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)

        // Briefing -> Continue -> protection_final_confirm
        controller.onContinueFromBriefing()
        assertEquals(
            listOf(
                ProtectionRoutes.HOME,
                ProtectionRoutes.PROTECTION_BRIEFING,
                ProtectionRoutes.PROTECTION_FINAL_CONFIRM
            ),
            controller.backStack
        )
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
        assertEquals(0, backend.enginesEngagedCount)

        // Hardware Back from protection_final_confirm returns cleanly to protection_briefing
        assertTrue(controller.onNavigateBack())
        assertEquals(ProtectionRoutes.PROTECTION_BRIEFING, controller.currentRoute)
        assertFalse(backend.storeProtectionActive)

        // Back from protection_briefing returns cleanly to home
        assertTrue(controller.onNavigateBack())
        assertEquals(ProtectionRoutes.HOME, controller.currentRoute)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
    }

    @Test
    fun selectingQuit_throughFullFlow_leavesProtectionInactiveAndExits() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        controller.onTapReviewAndActivate()
        controller.onContinueFromBriefing()
        assertEquals(ProtectionRoutes.PROTECTION_FINAL_CONFIRM, controller.currentRoute)

        controller.onQuitFromConfirm()

        assertTrue(controller.exitedApp)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
        assertEquals(0, backend.enginesEngagedCount)
    }

    @Test
    fun selectingConfirm_activatesProtectionInStoreAndCache_andPopsBothScreensToHome() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        controller.onTapReviewAndActivate()
        controller.onContinueFromBriefing()
        assertEquals(
            listOf(
                ProtectionRoutes.HOME,
                ProtectionRoutes.PROTECTION_BRIEFING,
                ProtectionRoutes.PROTECTION_FINAL_CONFIRM
            ),
            controller.backStack
        )

        controller.onConfirmActivation()

        assertTrue(backend.storeProtectionActive)
        assertTrue(backend.cacheProtectionActive)
        assertEquals(1, backend.enginesEngagedCount)
        assertEquals(ProtectionRoutes.HOME, controller.currentRoute)
        assertFalse(controller.backStack.contains(ProtectionRoutes.PROTECTION_BRIEFING))
        assertFalse(controller.backStack.contains(ProtectionRoutes.PROTECTION_FINAL_CONFIRM))
        assertEquals(listOf(ProtectionRoutes.HOME), controller.backStack)
    }
}

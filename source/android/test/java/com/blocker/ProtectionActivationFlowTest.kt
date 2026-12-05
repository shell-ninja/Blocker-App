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
    fun navigatingToFinalConfirmStep_keepsProtectionInactive() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        controller.onTapProceedFromBriefing()

        assertEquals(ProtectionRoutes.PROTECTION_FINAL_CONFIRM, controller.currentRoute)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
        assertEquals(0, backend.enginesEngagedCount)

        // Navigating back from confirmation keeps protection off as well
        controller.onNavigateBackFromConfirm()
        assertEquals(ProtectionRoutes.DASHBOARD, controller.currentRoute)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
    }

    @Test
    fun selectingQuit_leavesProtectionInactiveAndExits() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        controller.onTapProceedFromBriefing()
        assertEquals(ProtectionRoutes.PROTECTION_FINAL_CONFIRM, controller.currentRoute)

        controller.onQuitFromConfirm()

        assertTrue(controller.exitedApp)
        assertFalse(backend.storeProtectionActive)
        assertFalse(backend.cacheProtectionActive)
        assertEquals(0, backend.enginesEngagedCount)
    }

    @Test
    fun selectingConfirm_activatesProtectionInStoreAndCache_andClearsConfirmFromBackStack() {
        val backend = FakeBackend()
        val controller = ProtectionActivationController(backend)

        controller.onTapProceedFromBriefing()
        assertEquals(listOf(ProtectionRoutes.DASHBOARD, ProtectionRoutes.PROTECTION_FINAL_CONFIRM), controller.backStack)

        controller.onConfirmActivation()

        assertTrue(backend.storeProtectionActive)
        assertTrue(backend.cacheProtectionActive)
        assertEquals(1, backend.enginesEngagedCount)
        assertEquals(ProtectionRoutes.DASHBOARD, controller.currentRoute)
        assertFalse(controller.backStack.contains(ProtectionRoutes.PROTECTION_FINAL_CONFIRM))
        assertEquals(listOf(ProtectionRoutes.DASHBOARD), controller.backStack)
    }
}

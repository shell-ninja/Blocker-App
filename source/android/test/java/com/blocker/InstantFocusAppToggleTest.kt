package com.blocker

import com.blocker.data.BlockerRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstantFocusAppToggleTest {

    @Test
    fun instantFocusAppToggle_appliesImmediatelyWhenFocusInactiveWithout24hTimer() {
        // Focus Mode OFF -> both adding (allowing) and removing (blocking) apply immediately
        assertTrue(
            BlockerRepository.evaluateInstantFocusAppTogglePure(
                isCurrentlyAllowed = false,
                isFocusActiveNow = false
            )
        )
        assertTrue(
            BlockerRepository.evaluateInstantFocusAppTogglePure(
                isCurrentlyAllowed = true,
                isFocusActiveNow = false
            )
        )
    }

    @Test
    fun instantFocusAppToggle_allowsStrengtheningAndDisallowsWeakeningDuringActiveFocus() {
        // Focus Mode ON -> removing an app from allowed (blocking it) strengthens protection -> immediate
        assertTrue(
            BlockerRepository.evaluateInstantFocusAppTogglePure(
                isCurrentlyAllowed = true,
                isFocusActiveNow = true
            )
        )
        // Focus Mode ON -> adding an already-blocked app to allowed (unblocking it) -> disallowed until session ends
        assertFalse(
            BlockerRepository.evaluateInstantFocusAppTogglePure(
                isCurrentlyAllowed = false,
                isFocusActiveNow = true
            )
        )
    }
}

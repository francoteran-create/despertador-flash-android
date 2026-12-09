package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class GestureConfirmationTest {
    @Test fun oneActionRegardlessOfHowLongThePoseIsHeld() {
        val gate = GestureConfirmation(650)
        assertNull(gate.update(HandCommand.PALM, 1, 0).confirmed)
        assertNull(gate.update(HandCommand.PALM, 1, 325).confirmed)
        assertEquals(HandCommand.PALM, gate.update(HandCommand.PALM, 1, 650).confirmed)
        for (at in listOf(800L, 1000, 1200, 1400)) {
            val held = gate.update(HandCommand.PALM, 1, at)
            assertNull(held.confirmed)
            assertTrue(held.lowerHand)
        }
        assertNull(gate.update(HandCommand.FIST, 1, 1600).confirmed)
    }

    @Test fun onlyAContinuousClearViewWithoutHandsRearmsIt() {
        val gate = GestureConfirmation(350)
        for (at in listOf(0L, 180, 360)) gate.update(HandCommand.FIST, 1, at)
        assertTrue(gate.update(null, 1, 520).lowerHand)
        assertTrue(gate.update(null, 0, 620).lowerHand)
        assertTrue(gate.update(null, 2, 890).lowerHand)
        assertTrue(gate.update(null, 0, 1000).lowerHand)
        assertFalse(gate.update(null, 0, 1300).lowerHand)
        assertNull(gate.update(HandCommand.FIST, 1, 1450).confirmed)
        assertNull(gate.update(HandCommand.FIST, 1, 1630).confirmed)
        assertEquals(HandCommand.FIST, gate.update(HandCommand.FIST, 1, 1810).confirmed)
    }

    @Test fun longDropoutsAndMultipleHandsCannotFinishAConfirmation() {
        val gate = GestureConfirmation(350)
        assertNull(gate.update(HandCommand.INDEX, 1, 0).confirmed)
        assertNull(gate.update(HandCommand.INDEX, 1, 200).confirmed)
        assertNull(gate.update(HandCommand.INDEX, 1, 700).confirmed)
        assertNull(gate.update(HandCommand.INDEX, 2, 880).confirmed)
        assertNull(gate.update(HandCommand.INDEX, 1, 1000).confirmed)
        assertNull(gate.update(HandCommand.INDEX, 1, 1150).confirmed)
        assertEquals(HandCommand.INDEX, gate.update(HandCommand.INDEX, 1, 1390).confirmed)
    }

    @Test fun reopeningTheCameraDoesNotRearmAHeldGesture() {
        val gate = GestureConfirmation(350)
        gate.update(HandCommand.PALM, 1, 0)
        gate.update(HandCommand.PALM, 1, 180)
        assertEquals(HandCommand.PALM, gate.update(HandCommand.PALM, 1, 360).confirmed)
        for (at in listOf(2300L, 2475L, 2650L, 2825L)) {
            val held = gate.update(HandCommand.PALM, 1, at)
            assertTrue(held.lowerHand)
            assertNull(held.confirmed)
        }
    }

    @Test fun nativeLabelsCoverExactlySevenControlGestures() {
        val labels = listOf("Closed_Fist", "Open_Palm", "Pointing_Up", "Thumb_Down", "Thumb_Up", "Victory", "ILoveYou")
        assertEquals(7, labels.mapNotNull(HandCommand::fromCategory).toSet().size)
        assertNull(HandCommand.fromCategory("None"))
    }
}

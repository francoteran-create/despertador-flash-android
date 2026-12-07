package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class AslAlphabetTest {
    @Test fun onlyConfidentSteadyPosesEmitLettersAndMotionKeepsItsOwnClasses() {
        val logits = FloatArray(AslAlphabet.letters.length + 1) { -10f }
        logits[AslAlphabet.letters.indexOf('C')] = 8f
        assertEquals("C", AslAlphabet.decide(logits, true, .78, .16).accepted)
        val moving = AslAlphabet.decide(logits, false, .78, .16)
        assertNull(moving.accepted)
        assertEquals(listOf("C"), moving.options)
        logits[logits.lastIndex] = 12f
        assertNull(AslAlphabet.decide(logits, true, .78, .16).accepted)
        assertFalse('J' in AslAlphabet.letters)
        assertFalse('Z' in AslAlphabet.letters)
    }

    @Test fun defaultAlphabetAndPrivateDictionaryCanRecognizeInTheSameHandsOnlySession() {
        val alphabet = object : SignLanguagePackage {
            override val language = SignLanguageId.ASL_ALPHABET
            override fun identify(windows: List<List<SignFrame>>) = "C"
        }
        val session = SignSession(listOf(alphabet))
        session.select(SignLanguageId.ALPHABET_PERSONAL)
        assertEquals(SignTrackingMode.HANDS, session.trackingMode())
        val generation = session.resetSignal()
        val frame = SignFrame(100, FloatArray(62) { .3f }, null, null)
        assertNull(session.update(generation, frame)?.token)
        assertEquals("C", session.update(generation, frame.copy(time = 220))?.token)
        assertNull(session.update(generation, frame.copy(time = 340))?.token)
    }

    @Test fun aCompletedMotionDoesNotRequireAnArtificialSecondStroke() {
        val gate = SignReleaseGate()
        assertEquals("Z", gate.hear("Z", true, 0, completedMotion = true))
        assertNull(gate.hear("Z", true, 150, completedMotion = true))
    }
}

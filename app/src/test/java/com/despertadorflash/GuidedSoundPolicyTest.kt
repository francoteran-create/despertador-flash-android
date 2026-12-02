package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class GuidedSoundPolicyTest {
    private fun vector(size: Int, position: Int) = FloatArray(size) { if (it == position) 1f else 0f }
    private fun example(position: Int) = GuidedExample(vector(64, position), vector(1024, position))

    @Test fun rejectsQuietClippedAndContaminatedAudio() {
        assertNull(GuidedSoundPolicy.rejection(SoundLabLevel(.06, .3, 0, 8000), -43.0))
        assertNotNull(GuidedSoundPolicy.rejection(SoundLabLevel(.003, .03, 0, 8000), -70.0))
        assertNotNull(GuidedSoundPolicy.rejection(SoundLabLevel(.5, 1.0, 150, 8000), -60.0))
        assertNotNull(GuidedSoundPolicy.rejection(SoundLabLevel(.01, .04, 0, 8000), -45.0))
    }

    @Test fun independentSampleMustAgreeAndBeDifferentFromBackground() {
        val training = listOf(example(0), example(0), example(0))
        assertTrue(GuidedSoundPolicy.validates(example(0), training, example(1)))
        assertFalse(GuidedSoundPolicy.validates(example(1), training, example(2)))
        assertFalse(GuidedSoundPolicy.validates(example(0), training, example(0)))
        assertFalse(GuidedSoundPolicy.validates(example(0), training.take(2), example(1)))
    }

    @Test fun onlySimilarBackgroundBlocksPersonalProfile() {
        assertTrue(GuidedSoundPolicy.isBackground(vector(64, 0), listOf(vector(64, 0))))
        assertFalse(GuidedSoundPolicy.isBackground(vector(64, 0), listOf(vector(64, 1))))
        assertFalse(GuidedSoundPolicy.isBackground(vector(64, 0), emptyList()))
    }
}

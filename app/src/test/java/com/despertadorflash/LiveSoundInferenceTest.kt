package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class LiveSoundInferenceTest {
    @Test fun overlappingWindowsRetainTheTailAndAdvanceTheirTimestamp() {
        val windows = LiveSoundWindows()
        val seen = mutableListOf<Pair<Long, Pair<Float, Float>>>()
        repeat(4) { block ->
            windows.offer(FloatArray(8000) { (block * 8000 + it).toFloat() }, 1000L + 500L * block) { pcm, at ->
                seen.add(at to (pcm.first() to pcm.last()))
            }
        }
        assertEquals(listOf(
            1000L to (0f to 15599f),
            1480L to (7680f to 23279f),
            1960L to (15360f to 30959f)
        ), seen)
    }

    @Test fun embeddingProfilesRejectBackgroundAndConflictingLabels() {
        fun vector(size: Int, coordinate: Int) = FloatArray(size) { if (it == coordinate) 1f else 0f }
        val signal = vector(1024, 0)
        val noise = vector(1024, 1)
        val spectrum = vector(64, 0)
        val profile = LearnedSound("Timbre", listOf(spectrum), embeddingPositive = listOf(signal, signal),
            embeddingNegative = listOf(noise))
        assertEquals("Timbre", SoundEmbeddingProfiles.match(signal, listOf(spectrum), listOf(profile))?.sound?.name)
        assertNull(SoundEmbeddingProfiles.match(noise, listOf(spectrum), listOf(profile)))
        assertNull(SoundEmbeddingProfiles.match(signal, listOf(spectrum), listOf(profile.copy(embeddingNegative = listOf(signal)))))
        assertNull(SoundEmbeddingProfiles.match(signal, listOf(spectrum), listOf(profile, profile.copy(name = "Otro"))))
    }
    @Test fun singleProfileIsAvailableAndOnlyAnIsolatedRiseCountsAsTransient() {
        val signal = FloatArray(1024).apply { this[0] = 1f }
        val spectrum = FloatArray(64).apply { this[0] = 1f }
        val timbre = LearnedSound("Mi timbre", listOf(spectrum), embeddingPositive = listOf(signal))
        assertTrue(timbre.vibration)
        assertFalse(LearnedSound("Agua", listOf(spectrum)).vibration)
        assertEquals(timbre.name, SoundEmbeddingProfiles.match(signal, listOf(spectrum), listOf(timbre))?.sound?.name)
        assertTrue(SoundTransient.present(FloatArray(8000) { if (it in 1600..2239) .2f else .005f }))
        assertFalse(SoundTransient.present(FloatArray(8000) { .2f }))
        assertFalse(SoundTransient.present(FloatArray(8000)))
    }
}

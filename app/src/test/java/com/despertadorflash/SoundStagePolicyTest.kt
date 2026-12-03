package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class SoundStagePolicyTest {
    @Test fun musicCaptureRateAdapterPreservesPhaseAcrossReads() {
        val adapter = SoundRateAdapter(44100)
        val output = mutableListOf<Float>()
        repeat(21) { adapter.offer(ShortArray(2048) { 8192 }) { output.add(it) } }
        adapter.offer(ShortArray(1092) { 8192 }) { output.add(it) }
        assertEquals(16000, output.size)
        assertTrue(output.all { it == .25f })
        val native = ShortArray(MusicSpectrum.FRAME)
        assertSame(native, SoundRateAdapter.forDisplay(native))
    }

    @Test fun classifierScoreAloneDoesNotEarnHigherConfidence() {
        assertFalse(SoundStageReading("POSIBLE PERRO", 97, false).higherConfidence)
        assertTrue(SoundStageReading("POSIBLE PERRO", 64, true).higherConfidence)
        val higher = SoundStageReading("POSIBLE PERRO", 65, true)
        assertTrue(higher.higherConfidence)
        assertEquals("PERRO", higher.title)
        assertTrue(higher.qualifier.contains("Detección confirmada"))
    }

    @Test fun distinctSoundFamiliesUseDistinctArtwork() {
        assertEquals(SoundArt.BELL, soundArt("POSIBLE TIMBRE DE PUERTA"))
        assertEquals(SoundArt.DOOR, soundArt("POSIBLE PORTAZO"))
        assertEquals(SoundArt.DOG, soundArt("POSIBLE PERRO LADRANDO"))
        assertEquals(SoundArt.SIREN, soundArt("POSIBLE ALARMA DE INCENDIO"))
        assertEquals(SoundArt.HORN, soundArt("POSIBLE BOCINA"))
        assertEquals(SoundArt.CRY, soundArt("POSIBLE LLANTO"))
        assertEquals(SoundArt.PHONE, soundArt("POSIBLE TELÉFONO"))
        assertEquals(SoundArt.PEOPLE, soundArt("POSIBLE CONVERSACIÓN"))
        assertEquals(SoundArt.UNKNOWN, soundArt("POSIBLE VIENTO"))
    }
}

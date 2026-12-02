package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class SoundIntelligenceTest {
    @Test fun briefSoundAndSpeechCanBeReportedIndependently() {
        val raw = linkedMapOf("Speech" to .94f, "Doorbell" to .70f)
        val implemented = SoundEvidence.fromRawScores(raw, true)
        val legacy = SoundEventGate(false)
        val revised = SoundEventGate(true)
        val bell = "POSIBLE TIMBRE DE PUERTA"
        val voice = "POSIBLE VOZ HUMANA"
        assertFalse(legacy.accept(bell, 70, 1, 1000))
        assertTrue(revised.accept(bell, 70, 1, 1000))
        assertFalse(revised.accept(voice, 94, 1, 1000))
        assertTrue(revised.accept(voice, 94, 1, 1500))
        val display = SoundLiveWindow()
        display.observe(implemented, 1500)
        assertEquals(bell, display.snapshot(1500, 1).single().label)
        assertEquals(2, display.snapshot(1500, 4).size)
    }

    @Test fun fullModelOutputRetainsClassesOutsideTheOldLimit() {
        val raw = (0..40).associate { "Unused class $it" to .60f } + ("Doorbell" to .40f)
        assertEquals(40, SoundEvidence.legacyScores(raw).size)
        assertFalse(SoundEvidence.fromRawScores(SoundEvidence.legacyScores(raw)).containsKey("POSIBLE TIMBRE DE PUERTA"))
        assertEquals(.40f, SoundEvidence.fromRawScores(raw, true).getValue("POSIBLE TIMBRE DE PUERTA"), .0001f)
    }

    @Test fun auditedMappingsRequireActualEvidenceForImpactAndGlass() {
        val mapping = SoundEvidence.fromRawScores(mapOf("Tapping (guitar technique)" to .80f,
            "Water tap, faucet" to .71f, "Boat, Water vehicle" to .60f,
            "Baby laughter" to .70f, "Glass" to .52f), true)
        assertEquals(setOf("POSIBLE MÚSICA", "POSIBLE AGUA", "POSIBLE VEHÍCULO", "POSIBLES RISAS"), mapping.keys)
        assertTrue(SoundEvidence.fromRawScores(mapOf("Glass" to .40f, "Breaking" to .55f), true)
            .containsKey("POSIBLE ROTURA O IMPACTO"))
        assertEquals(SoundEventGate.Decision.BELOW_THRESHOLD,
            SoundEventGate(true).evaluate("POSIBLE VOZ HUMANA", 35, 1, 2000))
        assertEquals(SoundEventGate.Decision.NEEDS_CONFIRMATION,
            SoundEventGate(true).evaluate("POSIBLE AGUA", 95, 1, 2000))
    }

    @Test fun featureSamplesRejectSilenceClippingAndAmbiguousMatches() {
        fun tone(frequency: Double, intensity: Double) = FloatArray(8000) { i ->
            (sin(2.0 * PI * frequency * i / 16000) * intensity).toFloat()
        }
        assertNull(PersonalSoundFeatures.extract(FloatArray(8000)))
        assertNull(PersonalSoundFeatures.extract(FloatArray(8000) { if (it % 2 == 0) 1f else -1f }))
        val example = requireNotNull(PersonalSoundFeatures.extract(tone(430.0, .40)))
        val alternate = requireNotNull(PersonalSoundFeatures.extract(tone(1600.0, .30)))
        val sample = requireNotNull(PersonalSoundFeatures.extract(tone(430.0, .25)))
        assertEquals("Timbre", PersonalSoundFeatures.match(sample, mapOf("Timbre" to listOf(example))))
        val trained = mapOf("Timbre" to List(3) { example }, "Alarma" to List(3) { alternate })
        assertEquals("Timbre", PersonalSoundFeatures.match(sample, trained))
        assertNull(PersonalSoundFeatures.match(sample, trained + ("Duplicado" to List(3) { example })))
    }

    @Test fun personalMatchRequiresTwoMutuallyConsistentExamples() {
        fun vector(first: Float, second: Float, third: Float = 0f) =
            FloatArray(PersonalSoundFeatures.dimensions).apply {
                this[0] = first
                this[1] = second
                this[2] = third
            }

        val sample = vector(1f, 0f)
        val left = vector(.9f, .4358899f)
        val right = vector(.9f, -.4358899f)
        val different = vector(0f, 0f, 1f)
        assertNull(PersonalSoundFeatures.match(sample, mapOf("Mezcla" to listOf(left, right, different))))
        assertEquals("Timbre", PersonalSoundFeatures.match(sample, mapOf("Timbre" to listOf(left, left, different))))
        assertNull(PersonalSoundFeatures.match(FloatArray(3), mapOf("Timbre" to listOf(left, left, different))))
    }

    @Test fun measuredLevelsAndWavConversionUseNormalizedPcm() {
        val level = SoundLabLevel.measure(floatArrayOf(.5f, -.5f, .5f, -.5f))
        assertEquals(-6.0206, level.rmsDb, .001)
        assertEquals(0, level.clipped)
        val wav = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(40); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(2); putInt(8000); putInt(32000); putShort(4); putShort(16)
            put("data".toByteArray()); putInt(4); putShort(16384); putShort(8192)
        }.array()
        assertArrayEquals(floatArrayOf(.375f, .375f), SoundLabWav.decode(ByteArrayInputStream(wav)), .0001f)
        assertThrows(IllegalArgumentException::class.java) { SoundLabWav.decode(ByteArrayInputStream(wav.copyOf(46))) }
    }
}

package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class SignRecognitionTest {
    private fun sample(duration: Long = 1260, motion: (Float) -> Float = { it * 2f }): List<SignFrame> =
        (0..14).map { step ->
            val time = duration * step / 14
            val wrist = motion(step / 14f)
            SignFrame(time, floatArrayOf(wrist, 0f, 1f, .5f), null, null)
        }

    @Test fun temporalMatcherNeedsThreeSamplesAndDistinguishesMotionDirection() {
        val pack = PersonalSignPackage()
        assertTrue(pack.teach("A", sample()))
        assertTrue(pack.teach("A", sample(1200)))
        assertNull(pack.identify(listOf(sample())))
        assertTrue(pack.teach("A", sample(1350)))
        assertEquals("A", pack.identify(listOf(sample(1520))))
        assertNull(pack.identify(listOf(sample { 2f - 2f * it })))
        assertNull(pack.identify(listOf(sample { 1f })))
        assertNull(pack.identify(listOf(sample().map { it.copy(left = null, right = it.left) })))
    }

    @Test fun detectorRejectsAmbiguityDiscontinuityAndAbsence() {
        val pack = PersonalSignPackage()
        val empty = sample().map { it.copy(left = null) }
        assertFalse(pack.teach("vacío", empty))
        assertFalse(pack.teach("salto", sample().mapIndexed { i, frame ->
            if (i > 4) frame.copy(time = frame.time + 600) else frame
        }))
        for (label in listOf("uno", "otro")) repeat(3) { assertTrue(pack.teach(label, sample())) }
        assertNull(pack.identify(listOf(sample())))
        assertNull(pack.identify(listOf(empty)))
    }

    @Test fun humanAnchorRequiresAFaceAndExpiresAfterAnOcclusion() {
        val anchor = SignHumanAnchor()
        assertFalse(anchor.accepts(false, 100))
        assertTrue(anchor.accepts(true, 700))
        assertTrue(anchor.accepts(false, 1050))
        assertFalse(anchor.accepts(false, 1160))
    }

    @Test fun releaseGateDoesNotRepeatAHeldSignOrAcceptTransientNoise() {
        val gate = SignReleaseGate()
        assertNull(gate.hear("HOLA", true, 0))
        assertEquals("HOLA", gate.hear("HOLA", true, 270))
        repeat(7) { assertNull(gate.hear("HOLA", true, 600L + it * 270)) }
        assertNull(gate.hear(null, true, 2500))
        assertNull(gate.hear("HOLA", true, 2800))
        assertNull(gate.hear("HOLA", true, 3100))
        assertNull(gate.hear(null, false, 3200))
        assertNull(gate.hear(null, false, 3800))
        assertNull(gate.hear("HOLA", true, 3950))
        assertEquals("HOLA", gate.hear("HOLA", true, 4250))
    }

    @Test fun sessionTeachesOnlyOptedInLabelsAndDropsOldFramesAfterStop() {
        val session = SignSession()
        assertEquals(listOf(SignLanguageId.PERSONAL), session.packages.map { it.language })
        val generation = session.resetSignal()
        repeat(3) { example ->
            val start = 3000L * example
            assertTrue(session.teach("B"))
            val results = (0..21).map { step ->
                val frame = SignFrame(start + step * 100, floatArrayOf(1f, 0f, 1f, .5f), null, null)
                session.update(generation, frame)?.sampleResult
            }
            assertEquals(listOf(SignSampleResult.SAVED), results.filterNotNull())
        }
        val hits = (0..28).mapNotNull { step ->
            val frame = SignFrame(9100L + 100 * step, floatArrayOf(1f, 0f, 1f, .5f), null, null)
            session.update(generation, frame)?.token
        }
        assertEquals(listOf("B"), hits)
        assertEquals(mapOf("B" to 3), session.labels())
        session.clear()
        assertTrue(session.labels().isEmpty())
        assertNull(session.update(generation, sample().first()))
    }

    @Test fun draftsJoinConsecutiveLettersAndRespectManualSpace() {
        val draft = SignDraft()
        val a = draft.append("", "A")
        assertEquals("AB", draft.append(a, "B"))
        draft.edited()
        assertEquals("AB C", draft.append("AB ", "C"))
        assertEquals("AB C gracias", draft.append("AB C", "gracias"))
    }
}

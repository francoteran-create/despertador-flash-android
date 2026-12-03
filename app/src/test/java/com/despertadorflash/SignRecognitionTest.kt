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

    @Test fun temporalMatcherRecognizesOneSampleAndDistinguishesMotionDirection() {
        val pack = PersonalSignPackage()
        assertTrue(pack.teach("A", sample()))
        assertEquals("A", pack.identify(listOf(sample())))
        assertTrue(pack.teach("A", sample(1200)))
        assertTrue(pack.teach("A", sample(1350)))
        assertEquals("A", pack.identify(listOf(sample(1520))))
        assertNull(pack.identify(listOf(sample { 2f - 2f * it })))
        assertNull(pack.identify(listOf(sample { 1f })))
        assertNull(pack.identify(listOf(sample().map { it.copy(left = null, right = it.left) })))
    }

    @Test fun detectorRejectsAmbiguityAndTrimsLongDiscontinuities() {
        val pack = PersonalSignPackage()
        val empty = sample().map { it.copy(left = null) }
        assertFalse(pack.teach("vacío", empty))
        assertTrue(PersonalSignPackage().teach("salto", sample().mapIndexed { i, frame ->
            if (i > 4) frame.copy(time = frame.time + 600) else frame
        }))
        for (label in listOf("uno", "otro")) repeat(3) { assertTrue(pack.teach(label, sample())) }
        assertNull(pack.identify(listOf(sample())))
        assertNull(pack.identify(listOf(empty)))
    }

    @Test fun personalCaptureTrimsBlankEndsAndRecognizesAStaticHand() {
        val packageUnderTest = PersonalSignPackage()
        val hand = sample(motion = { .8f }).map { it.copy(time = it.time + 700) }
        val blank = SignFrame(0, null, null, null)
        val recording = listOf(blank) + hand + listOf(blank.copy(time = 2700))
        assertTrue(packageUnderTest.teach("Quieto", recording))
        assertEquals(hand.first().time, packageUnderTest.snapshot().getValue("Quieto").first().first().time)
        assertEquals("Quieto", packageUnderTest.identify(listOf(hand)))
        assertEquals(SignSampleResult.NO_HANDS, PersonalSignPackage.sampleIssue(listOf(blank)))
        assertEquals(SignSampleResult.HAND_OUT_OF_FRAME,
            PersonalSignPackage.sampleIssue(listOf(blank.copy(detectedHands = 1))))
        assertNull(PersonalSignPackage.sampleIssue(hand.take(1)))
        assertTrue(packageUnderTest.teach("Corta", hand.take(1)))
    }

    @Test fun briefMotionCanBeSavedWithMissingIntermediateTracking() {
        val pack = PersonalSignPackage()
        val frames = sample(duration = 280)
        val interrupted = frames.filterIndexed { index, _ -> index !in 4..7 }
        assertTrue(pack.teach("Mover", interrupted))
        assertEquals("Mover", pack.identify(listOf(frames)))
        assertNull(pack.identify(listOf(sample(duration = 300) { 1f })))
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

    @Test fun manualRecordingFinishesOnlyOnStopAndRejectsTooShortSamples() {
        val session = SignSession()
        val generation = session.resetSignal()
        assertTrue(session.teach("Hola", staged = true, manual = true))
        assertEquals(SignSampleResult.CAMERA_NOT_READY, session.finishManualSample())
        assertTrue(session.teach("Hola", staged = true, manual = true))
        sample(2200).forEach { frame ->
            assertNull(session.update(generation, frame)?.sampleResult)
        }
        assertEquals(0, session.pendingCount("Hola"))
        assertEquals(SignSampleResult.STAGED, session.finishManualSample())
        assertNull(session.finishManualSample())
        assertEquals(1, session.pendingCount("Hola"))
        assertTrue(session.labels().isEmpty())
    }

    @Test fun isolatedTrackedFramesStillYieldASavableStaticSample() {
        val session = SignSession()
        val run = session.resetSignal()
        val pose = SignFrame(0, FloatArray(62) { .4f }, null, null)
        assertTrue(session.teach("Puerta", staged = true, manual = true))
        session.update(run, pose)
        session.update(run, SignFrame(500, null, null, null))
        session.update(run, pose.copy(time = 1200))
        assertEquals(SignCaptureReport(3, 2), session.captureReport())
        assertEquals(SignSampleResult.STAGED, session.finishManualSample())
        assertEquals(SignSaveResult.VERIFIED, session.saveAndVerify("Puerta"))
        assertEquals("Puerta", session.packages.first().identify(listOf(listOf(pose))))
    }

    @Test fun saveReportsWhenTheWrittenSampleCannotBeReadBack() {
        val store = object : SignDictionaryStore {
            override fun load() = SignDictionary()
            override fun save(dictionary: SignDictionary) = Unit
        }
        val session = SignSession(store = store)
        val run = session.resetSignal()
        assertTrue(session.teach("Hola", staged = true, manual = true))
        session.update(run, sample().first())
        assertEquals(SignSampleResult.STAGED, session.finishManualSample())
        assertEquals(SignSaveResult.READBACK_FAILURE, session.saveAndVerify("Hola"))
        assertEquals(1, session.pendingCount("Hola"))
        assertTrue(session.labels().isEmpty())
    }

    @Test fun firstManualExamplePersistsAndIsRecognizedAfterReload() {
        val store = object : SignDictionaryStore {
            var bytes = ByteArray(0)
            override fun load() = if (bytes.isEmpty()) SignDictionary() else SignDictionaryCodec.read(bytes.inputStream())
            override fun save(dictionary: SignDictionary) {
                bytes = java.io.ByteArrayOutputStream().apply { SignDictionaryCodec.write(this, dictionary) }.toByteArray()
            }
        }
        val session = SignSession(store = store)
        val run = session.resetSignal()
        assertTrue(session.teach("Hola", staged = true, manual = true))
        val frames = sample().map { frame -> frame.copy(left = frame.left?.copyOf(62)) }
        frames.forEach { session.update(run, it) }
        assertEquals(SignSampleResult.STAGED, session.finishManualSample())
        assertEquals(SignSaveResult.VERIFIED, session.saveAndVerify("Hola"))
        val restored = SignSession(store = store)
        assertEquals(mapOf("Hola" to 1), restored.labels())
        assertEquals("Hola", restored.packages.first().identify(listOf(frames)))
    }

    @Test fun stagedSamplesCanBeRetakenAndOnlyPersistAfterExplicitSave() {
        val store = object : SignDictionaryStore {
            var value = SignDictionary()
            override fun load() = value
            override fun save(dictionary: SignDictionary) { value = dictionary }
        }
        val session = SignSession(store = store)
        val run = session.resetSignal()
        fun capture(offset: Long) {
            assertTrue(session.teach("Hola", staged = true))
            val results = sample(1400).mapNotNull { session.update(run, it.copy(time = it.time + offset))?.sampleResult }
            assertEquals(listOf(SignSampleResult.STAGED), results)
        }
        capture(0)
        assertTrue(SignSession(store = store).labels().isEmpty())
        assertTrue(session.removePending("Hola", 0))
        assertEquals(0, session.pendingCount("Hola"))
        repeat(3) { capture(2000L * (it + 1)) }
        assertTrue(SignSession(store = store).labels().isEmpty())
        assertTrue(session.savePending("Hola"))
        assertEquals(0, session.pendingCount("Hola"))
        val restored = SignSession(store = store)
        assertEquals(mapOf("Hola" to 3), restored.labels())
        assertTrue(restored.deleteSample("Hola", 1))
        assertEquals(mapOf("Hola" to 2), SignSession(store = store).labels())
    }

    @Test fun draftsJoinConsecutiveLettersAndRespectManualSpace() {
        val draft = SignDraft()
        val a = draft.append("", "A")
        assertEquals("AB", draft.append(a, "B"))
        draft.edited()
        assertEquals("AB C", draft.append("AB ", "C"))
        assertEquals("AB C gracias", draft.append("AB C", "gracias"))
    }

    @Test fun dictionaryRoundTripsMotionAndMessagesAndCanBeDeletedAfterReopen() {
        val store = object : SignDictionaryStore {
            var bytes: ByteArray? = null
            override fun load() = bytes?.inputStream()?.let(SignDictionaryCodec::read) ?: SignDictionary()
            override fun save(dictionary: SignDictionary) {
                bytes = if (dictionary.examples.isEmpty() && dictionary.favorites.isEmpty()) null
                else java.io.ByteArrayOutputStream().also { SignDictionaryCodec.write(it, dictionary) }.toByteArray()
            }
        }
        val first = SignSession(store = store)
        val run = first.resetSignal()
        repeat(4) { example ->
            assertTrue(first.teach("¿Me ayudás? Estoy buscando el andén."))
            (0..21).forEach { step ->
                first.update(run, SignFrame(4000L * example + step * 100L,
                    FloatArray(62) { .4f }, null, null))
            }
        }
        assertTrue(first.addFavorite("Necesito que me escribas lo que dijiste."))
        val reopened = SignSession(store = store)
        assertEquals(listOf("Necesito que me escribas lo que dijiste."), reopened.favorites())
        val message = "¿Me ayudás? Estoy buscando el andén."
        assertEquals(mapOf(message to 4), reopened.labels())
        assertTrue(reopened.rename(message, "¿Dónde está el andén?"))
        val runTwo = reopened.resetSignal()
        val result = (0..24).mapNotNull { step ->
            reopened.update(runTwo, SignFrame(step * 100L, FloatArray(62) { .4f }, null, null))?.token
        }
        assertEquals(listOf("¿Dónde está el andén?"), result)
        assertTrue(reopened.clearAll())
        assertNull(store.bytes)
        assertTrue(SignSession(store = store).labels().isEmpty())
    }

    @Test fun aFailedStorageUpdateLeavesPriorDataIntact() {
        val store = object : SignDictionaryStore {
            override fun load() = SignDictionary(favorites = listOf("Hola"))
            override fun save(dictionary: SignDictionary) = throw java.io.IOException("disk")
        }
        val session = SignSession(store = store)
        assertFalse(session.addFavorite("Chau"))
        assertFalse(session.clearAll())
        assertEquals(listOf("Hola"), session.favorites())
    }

    @Test fun ambiguityOffersAlternativesAndNeverAppendsAutomatically() {
        val packageUnderTest = PersonalSignPackage()
        for (label in listOf("uno", "dos")) repeat(3) { packageUnderTest.teach(label, sample()) }
        val prediction = packageUnderTest.predict(listOf(sample()))
        assertNull(prediction.accepted)
        assertEquals(setOf("uno", "dos"), prediction.options.toSet())
        val draft = SignDraft()
        val wrong = draft.append("Ahora", "uno")
        assertEquals("Ahora dos", draft.replaceLast(wrong, "dos"))
        assertEquals("Ahora", draft.undo("Ahora dos"))
        assertEquals("Otro texto", draft.undo("Otro texto"))
    }

    @Test fun trainedClassifierRejectsUnknownAndLowMarginsAndEncodesTwoHands() {
        val encoded = requireNotNull(SignTemporalInput.encode(sample().map {
            it.copy(left = FloatArray(62) { .2f }, right = FloatArray(62) { .4f })
        }))
        assertEquals(20 * 126, encoded.size)
        assertEquals(.2f, encoded[0], .001f)
        assertEquals(1f, encoded[62], .001f)
        assertEquals(.4f, encoded[63], .001f)
        assertEquals(1f, encoded[125], .001f)
        val labels = listOf("Hola", "No", "other", "Sí")
        fun decision(vararg score: Float) = SignTemporalInput.decide(score, labels, 2, .58f, .25f)
        assertEquals("Hola", decision(.90f, .05f, .04f, .01f).accepted)
        assertTrue(decision(.20f, .05f, .74f, .01f).options.isEmpty())
        val ambiguous = decision(.59f, .37f, .03f, .01f)
        assertNull(ambiguous.accepted)
        assertEquals(listOf("Hola", "No"), ambiguous.options)
    }
}

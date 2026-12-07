package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PersonalGestureProfilesTest {
    private val shape = FloatArray(62) { index -> if (index < 2) 0f else (index % 9) / 10f }

    private fun frame(time: Long, features: FloatArray = shape) = SignFrame(time, features, null, null)

    @Test fun stablePoseKeepsOneTemplateThatCanBeRecognizedAfterLoadingItAgain() {
        val storage = object : SignDictionaryStore {
            var bytes = ByteArray(0)
            override fun load(): SignDictionary =
                if (bytes.isEmpty()) SignDictionary() else SignDictionaryCodec.read(bytes.inputStream())
            override fun save(dictionary: SignDictionary) {
                bytes = ByteArrayOutputStream().apply { SignDictionaryCodec.write(this, dictionary) }.toByteArray()
            }
        }
        val pose = requireNotNull(GesturePose.sample((0..5).map { frame(it * 140L) }))
        val saved = PersonalGestureProfiles(storage).add("Abrir música", pose)
        assertEquals(setOf("Abrir música"), saved.keys)
        val reloaded = PersonalGestureProfiles(storage).load()
        val matcher = PersonalSignPackage().apply { restore(reloaded) }
        assertEquals("Abrir música", matcher.identify(listOf(listOf(frame(1200)))))
        assertNull(matcher.identify(listOf(listOf(frame(1500, FloatArray(62) { -1f })))))
        assertTrue(PersonalGestureProfiles(storage).delete("Abrir música").isEmpty())
    }

    @Test fun movementOrShortCaptureCannotBeSavedAsAPose() {
        assertNull(GesturePose.sample((0..3).map { frame(it * 100L) }))
        val moving = (0..5).map { frame(it * 140L, FloatArray(62) { index -> if (index < 2) 0f else it / 3f }) }
        assertNull(GesturePose.sample(moving))
    }

    @Test fun personalAndBuiltInUseTheSameGateAndAmbiguousActionsAreHeld() {
        val personal = PersonalHandCommand("Puerta")
        val native = HandCommand.FIST
        val selected = GestureBinding(GestureAction.APP, true, "test.app")
        val bindings = mapOf<GestureCommand, GestureBinding>(personal to selected, native to GestureBinding())
        assertEquals(personal, selectGesture(native, personal, bindings, test = false).command)
        assertNull(selectGesture(native, null, bindings, test = false).command)
        assertEquals(native, selectGesture(native, null, bindings, test = true).command)
        val conflict = selectGesture(native, personal, bindings + (native to selected), test = false)
        assertTrue(conflict.ambiguous)
        assertNull(conflict.command)
        val gate = GestureConfirmation(350)
        assertNull(gate.update(personal, 1, 0).confirmed)
        assertNull(gate.update(personal, 1, 180).confirmed)
        assertEquals(personal, gate.update(personal, 1, 360).confirmed)
        assertNull(gate.update(native, 1, 710).confirmed)
    }
}

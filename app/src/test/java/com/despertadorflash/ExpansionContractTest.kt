package com.despertadorflash

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class ExpansionContractTest {
    private fun matcher(language: SignLanguageId, accepted: String?) = object : SignLanguagePackage {
        override val language = language
        override fun identify(windows: List<List<SignFrame>>) = accepted
        override fun predict(windows: List<List<SignFrame>>) = SignPrediction(accepted, listOf("dudosa"))
    }

    @Test fun combinedIgnoresUnacceptedOptionsAndHoldsConflicts() {
        fun text(personal: String?, asl: String?) = CombinedSignPackage(
            matcher(SignLanguageId.PERSONAL, personal), matcher(SignLanguageId.ASL, asl)
        ).predict(emptyList())
        assertEquals(SignPrediction("Hola"), text(null, "Hola"))
        assertEquals(SignPrediction("Mi frase"), text("Mi frase", null))
        assertEquals(SignPrediction("hola"), text("hola", "Hola"))
        assertEquals(SignPrediction(null), text("Sí", "No"))
        assertEquals(SignPrediction(null), text(null, null))
    }

    @Test fun dictionaryRoundTrips250GesturesAndRejectsIdenticalCompetitors() {
        val sequence = List(12) { index ->
            val left = FloatArray(62) { (index % 3) * .1f }
            SignFrame(index * 100L, left, left.copyOf(), FloatArray(9))
        }
        val examples = (1..250).associate { "Gesto $it con una frase completa" to List(6) { sequence } }
        val bytes = ByteArrayOutputStream().also { SignDictionaryCodec.write(it, SignDictionary(examples)) }.toByteArray()
        val dictionary = SignDictionaryCodec.read(bytes.inputStream())
        val model = PersonalSignPackage().apply { restore(dictionary.examples) }
        assertEquals(250, model.labels().size)
        assertFalse(model.teach("Gesto 251", sequence))
        val windows = List(3) { sequence }
        repeat(3) { assertNull(model.identify(windows)) }
        val durations = List(15) {
            val start = System.nanoTime()
            assertNull(model.identify(windows))
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        println("Diccionario 250 · bytes=${bytes.size} medianaMs=${durations[7]} p95Ms=${durations.last()}")
    }
}

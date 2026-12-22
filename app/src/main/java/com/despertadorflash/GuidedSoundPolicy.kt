package com.despertadorflash

import kotlin.math.sqrt

internal data class GuidedExample(val spectrum: FloatArray, val embedding: FloatArray, val attack: FloatArray? = null)

internal object GuidedSoundPolicy {
    const val examplesRequired = 3

    val exercises: Map<String, String> = linkedMapOf(
        "Golpes en la puerta" to "GOLPEÁ AHORA",
        "Mi timbre" to "HACÉ SONAR EL TIMBRE",
        "Aplausos" to "APLAUDÍ VARIAS VECES",
        "Llanto" to "USÁ UNA GRABACIÓN DE LLANTO",
        "Perro" to "CAPTURÁ EL LADRIDO",
        "Gato" to "CAPTURÁ EL MAULLIDO",
        "Bocina" to "HACÉ SONAR LA BOCINA",
        "Música" to "REPRODUCÍ LA MÚSICA",
        "Radio" to "ENCENDÉ LA RADIO",
        "Televisión" to "REPRODUCÍ LA TELEVISIÓN",
        "Conversación" to "EMPEZÁ LA CONVERSACIÓN",
        "Electrodoméstico" to "ENCENDÉ EL ELECTRODOMÉSTICO",
        "Alarma" to "ACTIVÁ LA PRUEBA DE LA ALARMA",
        "Mi teléfono" to "HACÉ SONAR EL TELÉFONO",
        "Mi sonido" to "HACÉ EL SONIDO AHORA"
    )

    fun preparation(sampleIndex: Int): Pair<String, String> = when (sampleIndex) {
        0 -> "PRIMERA MUESTRA · 3 A 4 METROS" to
            "Si es posible, usá esa distancia y el volumen habitual. Tocá Listo cuando el teléfono esté en posición."
        1 -> "SEGUNDA MUESTRA · 1 A 2 METROS" to
            "Acercá el teléfono y probá con menor intensidad si podés controlarla."
        2 -> "TERCERA MUESTRA · OTRA POSICIÓN" to
            "Probá desde otro ángulo o más lejos si hay espacio. Dejá el ruido habitual del lugar."
        else -> "PRUEBA · UNA CAPTURA NUEVA" to
            "Volvé a una distancia habitual y repetí el sonido en una toma nueva."
    }

    fun rejection(level: SoundLabLevel, ambientDb: Double): String? = when {
        level.clipped * 100 > level.samples -> "Saturado. Probá más lejos o con menor intensidad."
        level.rmsDb < -48 -> "Demasiado débil. Acercá el teléfono un poco."
        level.rmsDb - ambientDb < 8 -> "El sonido se mezcla con el fondo. Probá cuando baje el ruido."
        else -> null
    }

    fun similarity(first: FloatArray, second: FloatArray): Double {
        if (first.size != second.size) return 0.0
        val dot = first.indices.sumOf { first[it].toDouble() * second[it] }
        val norm = sqrt(first.sumOf { it.toDouble() * it } * second.sumOf { it.toDouble() * it })
        return if (norm > 0 && dot.isFinite()) dot / norm else 0.0
    }

    fun isBackground(sample: FloatArray, background: List<FloatArray>): Boolean =
        background.any { similarity(sample, it) >= .94 }

    fun validates(test: GuidedExample, examples: List<GuidedExample>, ambient: GuidedExample?): Boolean =
        validatesAgainstBackground(test, examples, listOfNotNull(ambient))

    fun validatesAgainstBackground(test: GuidedExample, examples: List<GuidedExample>, negatives: List<GuidedExample>): Boolean {
        if (examples.size < examplesRequired) return false
        val compatible = examples.map { similarity(test.embedding, it.embedding) }.sortedDescending()[1]
        val background = negatives.maxOfOrNull { similarity(test.embedding, it.embedding) } ?: 0.0
        val recognizes = PersonalSoundFeatures.match(test.spectrum, mapOf("target" to examples.map { it.spectrum })) != null
        return recognizes && compatible >= .72 && compatible - background >= .07 &&
            !isBackground(test.spectrum, negatives.map { it.spectrum })
    }
}

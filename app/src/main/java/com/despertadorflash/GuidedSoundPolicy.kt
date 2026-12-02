package com.despertadorflash

import kotlin.math.sqrt

internal data class GuidedExample(val spectrum: FloatArray, val embedding: FloatArray)

internal object GuidedSoundPolicy {
    const val examplesRequired = 3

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

    fun validates(test: GuidedExample, examples: List<GuidedExample>, ambient: GuidedExample?): Boolean {
        if (examples.size < examplesRequired) return false
        val compatible = examples.map { similarity(test.embedding, it.embedding) }.sortedDescending()[1]
        val background = ambient?.let { similarity(test.embedding, it.embedding) } ?: 0.0
        val recognizes = PersonalSoundFeatures.match(test.spectrum, mapOf("target" to examples.map { it.spectrum })) != null
        return recognizes && compatible >= .72 && compatible - background >= .07 &&
            !isBackground(test.spectrum, listOfNotNull(ambient?.spectrum))
    }
}

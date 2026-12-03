package com.despertadorflash

import kotlin.math.roundToInt

/** Bounded few-shot profiles with corroborating spectral and background evidence. */
internal object SoundEmbeddingProfiles {
    fun valid(vector: FloatArray): Boolean =
        vector.size == YamnetDualOutput.embeddingDimensions && vector.all(Float::isFinite) &&
            vector.sumOf { it.toDouble() * it } in .99..1.01

    fun match(embedding: FloatArray, spectra: List<FloatArray>, profiles: List<LearnedSound>): PersonalSoundHit? {
        if (!valid(embedding) || spectra.isEmpty()) return null
        val ranks = profiles.mapNotNull { profile ->
            val similarities = profile.embeddingPositive.map { dot(embedding, it) }.sortedDescending()
            val oneExample = similarities.size == 1
            val positive = similarities.getOrNull(if (oneExample) 0 else 1) ?: return@mapNotNull null
            val negative = profile.embeddingNegative.maxOfOrNull { dot(embedding, it) } ?: 0.0
            if (positive < (if (oneExample) .93 else .72) - profile.sensitivity * .025 || positive - negative < .07) return@mapNotNull null
            val spectral = spectra.asSequence()
                .filterNot { GuidedSoundPolicy.isBackground(it, profile.background) }
                .map { value -> profile.samples.maxOfOrNull { dot(value, it) } ?: 0.0 }
                .maxOrNull() ?: return@mapNotNull null
            if (spectral < (if (oneExample) .88 else .72) - profile.sensitivity * .025) return@mapNotNull null
            profile to minOf(positive, spectral + .10)
        }.sortedByDescending { it.second }
        val best = ranks.firstOrNull() ?: return null
        if (best.second - (ranks.getOrNull(1)?.second ?: 0.0) < .07) return null
        return PersonalSoundHit(best.first, (best.second.coerceIn(0.0, 1.0) * 100).roundToInt())
    }

    private fun dot(left: FloatArray, right: FloatArray): Double =
        if (left.size == right.size) left.indices.sumOf { left[it].toDouble() * right[it] } else 0.0
}

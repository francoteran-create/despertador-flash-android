package com.despertadorflash

import java.io.InputStream
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal data class SoundLabLevel(val rms: Double, val peak: Double, val clipped: Int, val samples: Int) {
    val rmsDb get() = 20 * log10(rms.coerceAtLeast(0.000001))
    val peakDb get() = 20 * log10(peak.coerceAtLeast(0.000001))
    val usable get() = rmsDb >= -48.0 && clipped * 100 <= samples

    companion object {
        fun measure(pcm: FloatArray): SoundLabLevel {
            var energy = 0.0
            var peak = 0.0
            var clipped = 0
            for (sample in pcm) {
                val magnitude = abs(sample.toDouble())
                energy += magnitude * magnitude
                peak = maxOf(peak, magnitude)
                if (magnitude >= 32767.0 / 32768) clipped++
            }
            return SoundLabLevel(sqrt(energy / pcm.size.coerceAtLeast(1)), peak, clipped, pcm.size)
        }
    }
}

/** Reads a bounded PCM16 WAV on demand. The original URI and bytes are never persisted. */
internal object SoundLabWav {
    private const val maxBytes = 8 * 1024 * 1024
    private const val maxSeconds = 20

    fun decode(input: InputStream): FloatArray {
        val buffer = input.readNBytesCompat(maxBytes + 1)
        require(buffer.size in 44..maxBytes) { "El WAV debe ocupar menos de 8 MiB." }
        require(buffer.tag(0) == "RIFF" && buffer.tag(8) == "WAVE") { "Elegí un WAV PCM de 16 bits." }
        var format = -1
        var data = -1
        var dataSize = 0
        var cursor = 12
        while (cursor + 8 <= buffer.size) {
            val size = buffer.integer(cursor + 4, 4)
            val start = cursor + 8
            require(size in 0..(buffer.size - start)) { "WAV truncado." }
            when (buffer.tag(cursor)) {
                "fmt " -> if (size >= 16) format = start
                "data" -> if (data < 0) { data = start; dataSize = size }
            }
            cursor = start + size + (size and 1)
        }
        require(format >= 0 && data >= 0 && buffer.integer(format, 2) == 1 &&
            buffer.integer(format + 14, 2) == 16) { "Usá WAV PCM lineal de 16 bits." }
        val channels = buffer.integer(format + 2, 2)
        val rate = buffer.integer(format + 4, 4)
        require(channels in 1..2 && rate in 8000..96000) { "Usá mono o estéreo entre 8 y 96 kHz." }
        val frames = dataSize / (channels * 2)
        require(frames in 1..(rate * maxSeconds)) { "Elegí un WAV de hasta 20 segundos." }
        val mono = FloatArray(frames) { frame ->
            val offset = data + frame * channels * 2
            val left = buffer.integer(offset, 2).toShort().toInt()
            if (channels == 1) left / 32768f
            else (left + buffer.integer(offset + 2, 2).toShort().toInt()) / 65536f
        }
        val targetRate = SoundAudioCapturePolicy.SAMPLE_RATE_HZ
        if (rate == targetRate) return mono
        // Integrating across the source interval attenuates aliasing when downsampling.
        return FloatArray((frames.toLong() * targetRate / rate).toInt().coerceAtLeast(1)) { index ->
            val start = index.toDouble() * rate / targetRate
            val end = minOf(frames.toDouble(), (index + 1.0) * rate / targetRate)
            var position = start
            var sum = 0.0
            while (position < end) {
                val next = minOf(end, position.toInt() + 1.0)
                sum += mono[position.toInt()] * (next - position)
                position = next
            }
            (sum / (end - start)).toFloat()
        }
    }

    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (output.size() < limit) {
            val count = read(chunk, 0, minOf(chunk.size, limit - output.size()))
            if (count <= 0) break
            output.write(chunk, 0, count)
        }
        return output.toByteArray()
    }
    private fun ByteArray.tag(offset: Int) = String(this, offset, 4, Charsets.US_ASCII)
    private fun ByteArray.integer(offset: Int, bytes: Int): Int =
        (0 until bytes).fold(0) { value, index ->
            value or ((this[offset + index].toInt() and 255) shl (index * 8))
        }
}

internal object PersonalSoundFeatures {
    const val minimumSamples = 1
    const val maximumSamples = 12
    const val dimensions = 64

    /** Relative spectrum over the sample, plus variation between short segments. */
    fun extract(pcm: FloatArray): FloatArray? {
        if (pcm.size < 4096 || !SoundLabLevel.measure(pcm).usable) return null
        val steps = 8
        val bands = Array(steps) { segment ->
            val end = 1024 + (pcm.size - 1024) * segment / (steps - 1)
            LiveAudioSpectrum.fromPcm(pcm.copyOfRange(end - 1024, end)).bands
        }
        return FloatArray(dimensions) { index ->
            val band = index % LiveAudioSpectrum.BANDS
            val mean = bands.sumOf { it[band].toDouble() } / steps
            if (index < LiveAudioSpectrum.BANDS) mean.toFloat()
            else sqrt(bands.sumOf { (it[band] - mean) * (it[band] - mean) } / steps).toFloat()
        }.let { features ->
            val norm = sqrt(features.sumOf { (it * it).toDouble() })
            if (norm < .01) null else FloatArray(features.size) { (features[it] / norm).toFloat() }
        }
    }

    fun match(sample: FloatArray, candidates: Map<String, List<FloatArray>>): String? = rank(sample, candidates)?.first

    fun rank(sample: FloatArray, candidates: Map<String, List<FloatArray>>,
             sensitivity: Map<String, Int> = emptyMap()): Pair<String, Double>? {
        if (!valid(sample)) return null
        val ranks = candidates.mapNotNull { (name, training) ->
            val usable = training.filter(::valid)
            if (usable.size < minimumSamples) return@mapNotNull null
            val scores = usable.map { dot(it, sample) }
            if (usable.size == 1) return@mapNotNull name to scores[0]
            var agreement = 0.0
            for (first in usable.indices) {
                for (second in first + 1 until usable.size) {
                    if (dot(usable[first], usable[second]) >= .80) {
                        agreement = maxOf(agreement, minOf(scores[first], scores[second]))
                    }
                }
            }
            name to agreement
        }.sortedByDescending { it.second }
        val first = ranks.firstOrNull() ?: return null
        val threshold = if (candidates[first.first]?.count(::valid) == 1) .97 else .88
        return first.takeIf { first.second >= threshold - (sensitivity[first.first] ?: 0) * .015 && first.second - (ranks.getOrNull(1)?.second ?: 0.0) >= .07 }
    }

    fun valid(features: FloatArray): Boolean =
        features.size == dimensions && features.all { it.isFinite() } &&
            dot(features, features) in .99..1.01

    private fun dot(first: FloatArray, second: FloatArray): Double =
        first.indices.sumOf { (first[it] * second[it]).toDouble() }
}

package com.despertadorflash

import android.content.Context
import android.media.AudioRecord
import kotlin.math.sqrt

/** The same microphone selection, sample rate conversion and feature window in all personal sound modes. */
internal object PersonalSoundWindow {
    const val blockSize = 8000

    fun openInput(context: Context): SoundRecordingRoute {
        val voice = context.getSharedPreferences("aurora", Context.MODE_PRIVATE).getBoolean("sound_voice_input", false)
        if (!voice) {
            runCatching { SoundRecordingRoute.openMusicInput(context, SoundRecordingRoute.Source.MIC, false, MusicSpectrum.RATE) }
                .getOrNull()?.let { return it }
        }
        return SoundRecordingRoute.openMusicInput(context, SoundRecordingRoute.Source.VOICE_RECOGNITION, false, 16000)
    }

    fun waveform(previous: FloatArray, current: FloatArray): FloatArray =
        FloatArray(SoundModelOutput.WINDOW_SAMPLES).also {
            val prefix = it.size - current.size
            previous.copyInto(it, 0, previous.size - prefix)
            current.copyInto(it, prefix)
        }

    class Reader(private val input: AudioRecord) {
        private val converter = SoundRateAdapter(input.sampleRate)
        private val chunk = ShortArray(MusicSpectrum.FRAME)
        private val remaining = ArrayDeque<Float>()

        fun block(active: () -> Boolean, display: (ShortArray) -> Unit = {}): FloatArray? {
            val result = FloatArray(blockSize)
            var offset = 0
            while (offset < result.size && active()) {
                while (remaining.isNotEmpty() && offset < result.size) result[offset++] = remaining.removeFirst()
                if (offset == result.size) break
                val count = input.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (!active()) return null
                check(count > 0) { "Lectura del micrófono: $count" }
                val actual = if (count == chunk.size) chunk else chunk.copyOf(count)
                display(actual)
                converter.offer(actual) { sample ->
                    if (offset < result.size) result[offset++] = sample else remaining.addLast(sample)
                }
            }
            return result.takeIf { offset == result.size }
        }
    }
}

/** Peak-aligned energy contour for short sounds. No PCM is retained by the profile. */
internal object SoundAttackFingerprint {
    const val dimensions = 14
    private const val width = 320

    fun extract(pcm: FloatArray): FloatArray? {
        val energy = DoubleArray(pcm.size / width) { index ->
            val start = index * width
            var sum = 0.0
            for (i in start until start + width) sum += pcm[i].toDouble() * pcm[i]
            sum / width
        }
        if (energy.size < dimensions) return null
        val peak = energy.indices.maxBy { energy[it] }
        val lead = 3
        if (peak < lead || peak + dimensions - lead > energy.size) return null
        val floor = energy.sorted()[energy.size / 2]
        if (energy[peak] < maxOf(.000025, floor * 8)) return null
        val values = FloatArray(dimensions) {
            sqrt(((energy[peak - lead + it] - floor) / energy[peak]).coerceAtLeast(0.0)).toFloat()
        }
        // A nearly bare peak is not distinctive enough to be a fingerprint.
        return values.takeIf { it.count { value -> value >= .20f } >= 2 }
    }

    fun valid(vector: FloatArray): Boolean = vector.size == dimensions && vector.all { it in 0f..1f }

    fun similarity(first: FloatArray, second: FloatArray): Double =
        (-1..1).maxOf { shift ->
            var product = 0.0
            var left = 0.0
            var right = 0.0
            for (index in first.indices) {
                val a = first[index].toDouble()
                val b = second.getOrNull(index + shift)?.toDouble() ?: 0.0
                product += a * b
                left += a * a
                right += b * b
            }
            product / sqrt(left * right).coerceAtLeast(.001)
        }
}

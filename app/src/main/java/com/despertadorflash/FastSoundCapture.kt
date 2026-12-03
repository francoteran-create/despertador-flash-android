package com.despertadorflash

import android.content.Context
import android.media.AudioRecord
import android.os.SystemClock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** Preserves fractional phase across mic reads and low-passes before downsampling. */
internal class SoundRateAdapter(private val rate: Int) {
    private var fill = 0
    private var sum = 0.0

    fun offer(samples: ShortArray, emit: (Float) -> Unit) {
        for (sample in samples) {
            var portion = 16000
            while (portion > 0) {
                val take = min(portion, rate - fill)
                sum += sample.toDouble() * take
                fill += take
                portion -= take
                if (fill == rate) {
                    emit((sum / (rate * 32768.0)).toFloat())
                    fill = 0
                    sum = 0.0
                }
            }
        }
    }

    companion object {
        fun forDisplay(samples: ShortArray): ShortArray {
            if (samples.size == MusicSpectrum.FRAME) return samples
            return ShortArray(MusicSpectrum.FRAME) { index ->
                val point = index.toDouble() * samples.size / MusicSpectrum.FRAME
                val left = point.toInt()
                val right = min(left + 1, samples.lastIndex)
                (samples[left] + (samples[right] - samples[left]) * (point - left)).toInt().toShort()
            }
        }
    }
}

/** A slow model or UI must not delay the microphone read. Queues contain RAM-only PCM. */
internal class FastSoundCapture(
    context: Context,
    private val rate: Int,
    private val personal: PersonalSoundLive,
    private val onFrame: LiveSoundInference.Listener,
    private val onError: LiveSoundInference.ErrorListener,
    private val onSpectrum: SpectrumListener,
    private val onBlock: BlockListener
) : AutoCloseable {
    fun interface SpectrumListener { fun accept(result: MusicSpectrum.Result, readAt: Long) }
    fun interface BlockListener { fun accept(block: FloatArray, timestamp: Long) }
    private data class Chunk(val data: ShortArray, val index: Long, val timestamp: Long, val readAt: Long)
    private val visual = ArrayBlockingQueue<Chunk>(1)
    private val inference = ArrayBlockingQueue<Chunk>(28)
    private val length = if (rate == MusicSpectrum.RATE) MusicSpectrum.FRAME else 743
    private var readSamples = 0L
    private var clockBase = -1L
    @Volatile private var closed = false
    @Volatile var droppedChunks = 0L
        private set

    private val displayThread = Thread({
        val dsp = MusicSpectrum()
        val preferences = context.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        try {
            while (!closed) {
                val next = visual.poll(200, TimeUnit.MILLISECONDS) ?: continue
                val displayed = SoundRateAdapter.forDisplay(next.data)
                val result = dsp.analyze(displayed, displayed.size, next.readAt,
                    preferences.getInt("music_threshold", -42).coerceIn(-65, -15),
                    preferences.getInt("music_sensitivity", 2).coerceIn(0, 2))
                if (!closed) onSpectrum.accept(result, next.readAt)
            }
        } catch (_: InterruptedException) {
            // Capture closed.
        }
    }, "Aurora spectrum")

    private val inferenceThread = Thread({
        var engine: LiveSoundInference? = null
        var resampler = SoundRateAdapter(rate)
        var buffer = FloatArray(SoundAudioCapturePolicy.BLOCK_SAMPLES)
        var offset = 0
        var expected = -1L
        var time = -1L
        try {
            while (!closed) {
                val chunk = inference.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (expected != chunk.index) {
                    engine?.close()
                    engine = LiveSoundInference(context, onFrame, onError)
                    personal.resetEvidence()
                    resampler = SoundRateAdapter(rate)
                    offset = 0
                    time = chunk.timestamp
                }
                expected = chunk.index + chunk.data.size
                resampler.offer(chunk.data) { value ->
                    buffer[offset++] = value
                    if (offset == buffer.size) {
                        personal.observe(buffer, time)
                        onBlock.accept(buffer, time)
                        if (!closed) engine?.offer(buffer, time)
                        time += SoundAudioCapturePolicy.blockDurationMs()
                        buffer = FloatArray(buffer.size)
                        offset = 0
                    }
                }
            }
        } catch (_: InterruptedException) {
            // Capture closed.
        } catch (error: RuntimeException) {
            if (!closed) onError.onError(error)
        } finally {
            runCatching { engine?.close() }
        }
    }, "Aurora YAMNet")

    init {
        displayThread.start()
        inferenceThread.start()
    }

    fun read(input: AudioRecord): Int {
        val pcm = ShortArray(length)
        var offset = 0
        while (offset < pcm.size) {
            val count = input.read(pcm, offset, pcm.size - offset, AudioRecord.READ_BLOCKING)
            if (count <= 0) {
                if (count < 0 || offset > 0) error("Lectura de micrófono interrumpida")
                return 0
            }
            offset += count
        }
        val now = SystemClock.elapsedRealtime()
        if (clockBase < 0) clockBase = (SystemClock.uptimeMillis() - pcm.size * 1000L / rate).coerceAtLeast(0)
        val chunk = Chunk(pcm, readSamples, clockBase + readSamples * 1000 / rate, now)
        readSamples += pcm.size
        if (!visual.offer(chunk)) {
            visual.poll()
            visual.offer(chunk)
        }
        if (!inference.offer(chunk)) {
            inference.poll()
            inference.offer(chunk)
            droppedChunks++
        }
        return pcm.size
    }

    override fun close() {
        closed = true
        visual.clear()
        inference.clear()
        displayThread.interrupt()
        inferenceThread.interrupt()
    }
}

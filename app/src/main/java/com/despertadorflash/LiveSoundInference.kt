package com.despertadorflash

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.core.RunningMode
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.components.containers.AudioData

/** One graph per live stream. The original MediaPipe path is opened only on failure. */
internal class LiveSoundInference(
    private val context: Context,
    private val onFrame: Listener,
    private val onFallbackError: ErrorListener
) : AutoCloseable {
    fun interface Listener {
        fun onFrame(frame: SoundModelOutput.Frame, inferenceMs: Double)
    }
    fun interface ErrorListener {
        fun onError(error: RuntimeException)
    }

    private var dual = try {
        YamnetDualOutput(context)
    } catch (error: Exception) {
        Log.w("AURORA", "No se abrió la salida doble de YAMNet", error)
        null
    } catch (error: LinkageError) {
        Log.w("AURORA", "LiteRT no está disponible; se conserva MediaPipe", error)
        null
    }
    private val windows = LiveSoundWindows()
    private var fallback: AudioClassifier? = null
    @Volatile private var closed = false

    fun offer(capture: SoundPcmCapture) = offer(capture.pcm(), capture.timestamp(), capture::block)

    fun offer(pcm: FloatArray, timestamp: Long) = offer(pcm, timestamp) {
        val data = AudioData.create(AudioData.AudioDataFormat.builder()
            .setNumOfChannels(1).setSampleRate(16000f).build(), pcm.size)
        data.load(pcm)
        data
    }

    private fun offer(pcm: FloatArray, timestamp: Long, fallbackData: () -> AudioData) {
        if (closed) return
        val engine = dual
        if (engine != null) {
            val frames = ArrayList<Pair<SoundModelOutput.Frame, Double>>(2)
            try {
                windows.offer(pcm, timestamp) { pcm, at ->
                    val start = System.nanoTime()
                    val frame = engine.frame(pcm, at)
                    frames.add(frame to (System.nanoTime() - start) / 1_000_000.0)
                }
            } catch (error: RuntimeException) {
                disableDual(engine, error)
            } catch (error: LinkageError) {
                disableDual(engine, error)
            }
            if (dual != null) {
                frames.forEach { (frame, elapsed) -> onFrame.onFrame(frame, elapsed) }
                return
            }
        }
        val original = fallback ?: openFallback().also { fallback = it }
        original.classifyAsync(fallbackData(), timestamp)
    }

    private fun disableDual(engine: YamnetDualOutput, error: Throwable) {
        Log.w("AURORA", "YAMNet continúa con la salida original", error)
        dual = null
        runCatching { engine.close() }
    }

    private fun openFallback(): AudioClassifier {
        val base = BaseOptions.builder().setModelAssetPath("yamnet.tflite").build()
        val options = SoundModelOutput.allScores(AudioClassifier.AudioClassifierOptions.builder().setBaseOptions(base))
            .setRunningMode(RunningMode.AUDIO_STREAM)
            .setResultListener { result ->
                if (!closed) SoundModelOutput.frames(result).forEach { onFrame.onFrame(it, -1.0) }
            }
            .setErrorListener { error -> if (!closed) onFallbackError.onError(error) }
            .build()
        return AudioClassifier.createFromOptions(context, options)
    }

    override fun close() {
        closed = true
        try { dual?.close() } finally { fallback?.close() }
    }
}

/** A reusable 975 ms PCM window. Adjacent windows start 480 ms apart. */
internal class LiveSoundWindows {
    private val samples = FloatArray(SoundModelOutput.WINDOW_SAMPLES)
    private var offset = 0
    private var at = -1L

    fun offer(block: FloatArray, timestamp: Long, consume: (FloatArray, Long) -> Unit) {
        if (at < 0) at = timestamp
        var from = 0
        while (from < block.size) {
            val copied = minOf(samples.size - offset, block.size - from)
            block.copyInto(samples, offset, from, from + copied)
            from += copied
            offset += copied
            if (offset == samples.size) {
                consume(samples, at)
                val hop = SoundModelOutput.OVERLAP_HOP_SAMPLES
                offset = samples.size - hop
                samples.copyInto(samples, 0, hop)
                at += hop * 1000L / SoundAudioCapturePolicy.SAMPLE_RATE_HZ
            }
        }
    }
}

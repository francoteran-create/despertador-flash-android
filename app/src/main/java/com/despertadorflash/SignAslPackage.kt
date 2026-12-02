package com.despertadorflash

import android.content.Context
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs

internal object SignTemporalInput {
    const val steps = 20
    const val width = 126

    /** Normalized coordinates and two hand-presence masks, in chronological order. */
    fun encode(window: List<SignFrame>): FloatArray? {
        if (window.size < 6 || window.count(SignFrame::hasHands) < 6) return null
        val start = window.first().time
        val span = window.last().time - start
        if (span !in 750..1850L) return null
        val values = FloatArray(steps * width)
        var index = 0
        repeat(steps) { step ->
            val time = start + span.toDouble() * step / (steps - 1)
            while (index < window.lastIndex && abs(window[index + 1].time - time) < abs(window[index].time - time)) index++
            val frame = window[index]
            val offset = step * width
            frame.left?.takeIf { it.size == 62 }?.copyInto(values, offset)?.let { values[offset + 62] = 1f }
            frame.right?.takeIf { it.size == 62 }?.copyInto(values, offset + 63)?.let { values[offset + 125] = 1f }
        }
        if (values.any { !it.isFinite() }) return null
        return values
    }

    fun decide(scores: FloatArray, labels: List<String>, rejectIndex: Int, threshold: Float, margin: Float): SignPrediction {
        if (scores.size != labels.size || scores.any { !it.isFinite() || it !in 0f..1f }) return SignPrediction(null)
        val ranked = scores.indices.sortedByDescending { scores[it] }
        val first = ranked.firstOrNull() ?: return SignPrediction(null)
        val next = ranked.getOrNull(1) ?: return SignPrediction(null)
        if (first == rejectIndex || scores[first] < threshold - .10f) return SignPrediction(null)
        val accepted = labels[first].takeIf { scores[first] >= threshold && scores[first] - scores[next] >= margin }
        val options = ranked.filter { it != rejectIndex && scores[it] >= .16f && scores[first] - scores[it] <= .27f }
            .take(3).map(labels::get)
        return SignPrediction(accepted, options)
    }
}

/** A package is offered only when its versioned manifest and verified model are installed. */
internal class AslSignPackage private constructor(
    private val context: Context,
    private val names: List<String>,
    private val rejectIndex: Int,
    private val threshold: Float,
    private val margin: Float,
    private val hash: String
) : SignLanguagePackage, AutoCloseable {
    override val language = SignLanguageId.ASL
    val knownSigns = names.filterIndexed { index, _ -> index != rejectIndex }
    val vocabulary = knownSigns.size
    private var runtime: Interpreter? = null
    private var closed = false
    private var invalid = false
    private var input: ByteBuffer? = null
    private var output: Array<FloatArray>? = null

    override fun identify(windows: List<List<SignFrame>>) = predict(windows).accepted

    @Synchronized override fun predict(windows: List<List<SignFrame>>): SignPrediction {
        if (closed || invalid) return SignPrediction(null)
        val landmarks = windows.lastOrNull()?.let(SignTemporalInput::encode) ?: return SignPrediction(null)
        try {
            val model = runtime ?: open().also { runtime = it }
            val buffer = input ?: ByteBuffer.allocateDirect(landmarks.size * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder()).also { input = it }
            val scores = output ?: arrayOf(FloatArray(names.size)).also { output = it }
            buffer.clear()
            buffer.asFloatBuffer().put(landmarks)
            model.run(buffer, scores)
            return SignTemporalInput.decide(scores[0], names, rejectIndex, threshold, margin)
        } catch (_: Exception) {
            invalid = true
            runtime?.close()
            runtime = null
            return SignPrediction(null)
        } catch (_: LinkageError) {
            invalid = true
            return SignPrediction(null)
        }
    }

    private fun open(): Interpreter {
        val bytes = context.assets.open("$directory/model.tflite").use { it.readBytes() }
        require(bytes.size in 1..2_000_000 && digest(bytes) == hash)
        val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes)
            rewind()
        }
        val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(1))
        try {
            require(interpreter.getInputTensor(0).shape().contentEquals(intArrayOf(1, SignTemporalInput.steps, SignTemporalInput.width)))
            require(interpreter.getOutputTensor(0).shape().contentEquals(intArrayOf(1, names.size)))
        } catch (failure: Exception) {
            interpreter.close()
            throw failure
        }
        return interpreter
    }

    @Synchronized override fun close() {
        closed = true
        runtime?.close()
        runtime = null
        input = null
        output = null
    }

    companion object {
        private const val directory = "sign/packages/ase"

        fun load(context: Context): AslSignPackage? = runCatching {
            val assets = context.assets.list(directory).orEmpty()
            if (!listOf("manifest.json", "model.tflite", "NOTICE.txt").all { it in assets }) return null
            val manifest = context.assets.open("$directory/manifest.json").bufferedReader().use { JSONObject(it.readText()) }
            require(manifest.getInt("schema") == 1 && manifest.getString("language") == "ase")
            val raw = manifest.getJSONArray("labels")
            require(raw.length() in 2..251)
            val labels = List(raw.length()) { raw.getString(it) }
            val other = labels.indexOf("other")
            require(other >= 0 && labels.distinct().size == labels.size)
            val threshold = manifest.getDouble("threshold").toFloat()
            val margin = manifest.getDouble("margin").toFloat()
            val hash = manifest.getString("sha256")
            require(threshold in .5f..1f && margin in .1f..1f && hash.matches(Regex("[0-9a-f]{64}")))
            AslSignPackage(context.applicationContext, labels.map {
                when (it) {
                    "hello" -> context.getString(R.string.sign_asl_hello)
                    "yes" -> context.getString(R.string.sign_asl_yes)
                    "no" -> context.getString(R.string.sign_asl_no)
                    else -> it
                }
            }, other, threshold, margin, hash)
        }.getOrNull()

        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

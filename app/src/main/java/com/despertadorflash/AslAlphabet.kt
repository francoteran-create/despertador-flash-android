package com.despertadorflash

import android.content.Context
import org.json.JSONObject
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.exp

/** On-device ASL handshape classification. J and Z use the tracked path of the finger. */
internal class AslAlphabet private constructor(
    private val context: Context, private val manifest: Manifest
) : SignLanguagePackage, AutoCloseable {
    override val language = SignLanguageId.ASL_ALPHABET
    private var runtime: Interpreter? = null
    private val input = ByteBuffer.allocateDirect(63 * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    private val scores = arrayOf(FloatArray(letters.length + 1))
    @Volatile var failed = false
        private set
    private var closed = false

    override fun identify(windows: List<List<SignFrame>>) = predict(windows).accepted

    @Synchronized override fun predict(windows: List<List<SignFrame>>): SignPrediction {
        if (closed || failed) return SignPrediction(null)
        val history = windows.lastOrNull().orEmpty()
        val hand = history.lastOrNull()?.alphabet ?: return SignPrediction(null)
        try {
            val model = runtime ?: open().also { runtime = it }
            AslLetterMotion.detect(history)?.let { return SignPrediction(it, listOf(it), completedMotion = true) }
            input.clear()
            input.asFloatBuffer().put(hand.normalized())
            model.run(input, scores)
            return decide(scores[0], AslLetterMotion.steady(history), manifest.confidence, manifest.margin)
        } catch (_: Exception) {
            failed = true
        } catch (_: LinkageError) {
            failed = true
        }
        return SignPrediction(null)
    }

    private fun open(): Interpreter {
        val bytes = context.assets.open("$assetDirectory/model.tflite").use { it.readBytes() }
        require(bytes.size == manifest.size)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(digest == manifest.hash)
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
        return Interpreter(buffer, Interpreter.Options().setNumThreads(1)).also { model ->
            try {
                check(model.getInputTensorCount() == 1 && model.getOutputTensorCount() == 1)
                check(model.getInputTensor(0).shape().contentEquals(intArrayOf(1, 63)))
                check(model.getOutputTensor(0).shape().contentEquals(intArrayOf(1, letters.length + 1)))
                check(model.getInputTensor(0).dataType() == DataType.FLOAT32 &&
                    model.getOutputTensor(0).dataType() == DataType.FLOAT32)
            } catch (failure: Exception) {
                model.close()
                throw failure
            }
        }
    }

    @Synchronized override fun close() {
        closed = true
        runtime?.close()
        runtime = null
    }

    private data class Manifest(val size: Int, val hash: String, val confidence: Double, val margin: Double)

    companion object {
        internal const val assetDirectory = "sign/packages/asl-alphabet"
        internal const val letters = "ABCDEFGHIKLMNOPQRSTUVWXY"

        fun load(context: Context): AslAlphabet? = runCatching {
            val application = context.applicationContext
            val files = application.assets.list(assetDirectory).orEmpty()
            if (!listOf("manifest.json", "model.tflite", "NOTICE.txt").all { it in files }) return null
            val manifest = application.assets.open("$assetDirectory/manifest.json").bufferedReader().use {
                JSONObject(it.readText())
            }
            require(manifest.getInt("schema") == 1 && manifest.getString("language") == "ase" &&
                manifest.getString("letters") == letters)
            val size = manifest.getInt("bytes")
            val hash = manifest.getString("sha256")
            val confidence = manifest.getDouble("confidence")
            val margin = manifest.getDouble("margin")
            require(size in 1..256_000 && hash.matches(Regex("[0-9a-f]{64}")) &&
                confidence in .5..1.0 && margin in .1..1.0)
            AslAlphabet(application, Manifest(size, hash, confidence, margin))
        }.getOrNull()

        internal fun decide(logits: FloatArray, steady: Boolean, threshold: Double, margin: Double): SignPrediction {
            if (logits.size != letters.length + 1 || logits.any { !it.isFinite() }) return SignPrediction(null)
            val ranks = logits.indices.sortedByDescending { logits[it] }
            val best = ranks.first()
            val label = letters.getOrNull(best)?.toString() ?: return SignPrediction(null)
            val sum = logits.sumOf { exp((it - logits[best]).toDouble()) }
            val probability = 1.0 / sum
            val runnerUp = exp((logits[ranks[1]] - logits[best]).toDouble()) / sum
            if (probability < .45) return SignPrediction(null)
            return SignPrediction(label.takeIf { steady && probability >= threshold && probability - runnerUp >= margin },
                listOf(label))
        }
    }
}

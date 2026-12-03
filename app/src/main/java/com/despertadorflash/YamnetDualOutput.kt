package com.despertadorflash

import android.content.Context
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.tensorflow.lite.Interpreter
import kotlin.math.sqrt

/** Adds the original pooled tensor as a second output of the exact packaged model. */
internal class YamnetDualOutput(context: Context) : AutoCloseable {
    private val asset = context.assets.open("yamnet.tflite").use { stream ->
        val original = stream.readBytes()
        dual(original) to labels(original)
    }
    private val model = asset.first
    private val classes = asset.second
    private val engine = Interpreter(model, Interpreter.Options().setNumThreads(1))
    private val input = buffer(15600)
    private val scores = buffer(521)
    private val embedding = buffer(1024)

    fun analyze(pcm: FloatArray): FloatArray? {
        invoke(pcm)
        return normalizedEmbedding()
    }

    fun frame(pcm: FloatArray, timestamp: Long): SoundModelOutput.Frame {
        invoke(pcm)
        val raw = scores.asFloatBuffer()
        val values = LinkedHashMap<String, Float>(classes.size)
        for (label in classes) {
            val value = raw.get()
            check(value.isFinite() && value in 0f..1f) { "Puntuaciones YAMNet inválidas" }
            values[label] = value
        }
        return SoundModelOutput.Frame(timestamp, values, normalizedEmbedding())
    }

    private fun invoke(pcm: FloatArray) {
        require(pcm.size == 15600)
        input.clear()
        input.asFloatBuffer().put(pcm)
        scores.clear()
        embedding.clear()
        engine.runForMultipleInputsOutputs(arrayOf(input), mapOf(0 to scores, 1 to embedding))
        scores.rewind()
        embedding.rewind()
    }

    private fun normalizedEmbedding(): FloatArray? {
        val values = FloatArray(embeddingDimensions).also { embedding.asFloatBuffer().get(it) }
        val norm = sqrt(values.sumOf { it.toDouble() * it })
        return if (norm.isFinite() && norm > 0) FloatArray(1024) { (values[it] / norm).toFloat() } else null
    }

    override fun close() = engine.close()

    companion object {
        const val embeddingDimensions = 1024
        private const val labelsOffset = 4120440
        private const val outputsField = 3836216
        private const val outputVector = 4126812
        private const val sha = "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"

        internal fun dual(original: ByteArray): ByteBuffer {
            val actual = MessageDigest.getInstance("SHA-256").digest(original)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            require(actual == sha)
            return ByteBuffer.allocateDirect(outputVector + 12).order(ByteOrder.LITTLE_ENDIAN).apply {
                put(original)
                putInt(outputsField, outputVector - outputsField)
                putInt(outputVector, 2)
                putInt(outputVector + 4, 120) // original 521 scores
                putInt(outputVector + 8, 115) // average pooling preceding the classifier
                rewind()
            }
        }

        // The hash-verified model ends with its original, stored MediaPipe labels ZIP.
        private fun labels(original: ByteArray): List<String> =
            ZipInputStream(ByteArrayInputStream(original, labelsOffset, original.size - labelsOffset)).use { zip ->
                require(zip.nextEntry.name == "yamnet_label_list.txt")
                zip.bufferedReader(Charsets.UTF_8).readLines().also { values ->
                    require(values.size == SoundModelOutput.MODEL_CLASSES && values.toSet().size == values.size &&
                        values.none(String::isBlank))
                }
            }

        private fun buffer(floats: Int) = ByteBuffer.allocateDirect(floats * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    }
}

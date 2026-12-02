package com.despertadorflash

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.tensorflow.lite.Interpreter
import kotlin.math.sqrt

/** Adds the original pooled tensor as a second output of the exact packaged model. */
internal class YamnetDualOutput(context: Context) : AutoCloseable {
    private val model = context.assets.open("yamnet.tflite").use { dual(it.readBytes()) }
    private val engine = Interpreter(model, Interpreter.Options().setNumThreads(1))
    private val input = buffer(15600)
    private val scores = buffer(521)
    private val embedding = buffer(1024)

    fun analyze(pcm: FloatArray): FloatArray? {
        require(pcm.size == 15600)
        input.clear()
        input.asFloatBuffer().put(pcm)
        scores.clear()
        embedding.clear()
        engine.runForMultipleInputsOutputs(arrayOf(input), mapOf(0 to scores, 1 to embedding))
        embedding.rewind()
        val values = FloatArray(1024).also { embedding.asFloatBuffer().get(it) }
        val norm = sqrt(values.sumOf { it.toDouble() * it })
        return if (norm.isFinite() && norm > 0) FloatArray(1024) { (values[it] / norm).toFloat() } else null
    }

    override fun close() = engine.close()

    companion object {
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
        private fun buffer(floats: Int) = ByteBuffer.allocateDirect(floats * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    }
}

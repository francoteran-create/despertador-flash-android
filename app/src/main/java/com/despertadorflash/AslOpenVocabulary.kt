package com.despertadorflash

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import kotlin.math.exp

internal object AslWideInput {
    const val points = 543
    const val coordinates = points * 3
    const val frames = 16

    fun pack(face: List<FloatArray>, left: List<FloatArray>, pose: List<FloatArray>, right: List<FloatArray>): FloatArray {
        val values = FloatArray(coordinates) { Float.NaN }
        fun append(group: List<FloatArray>, start: Int, maximum: Int) {
            for (index in 0 until minOf(group.size, maximum)) {
                val point = group[index]
                for (axis in 0..2) values[(start + index) * 3 + axis] = point[axis]
            }
        }
        append(face, 0, 468)
        append(left, 468, 21)
        append(pose, 489, 33)
        append(right, 522, 21)
        return values
    }

    fun decide(logits: FloatArray, labels: List<String>): SignPrediction {
        if (logits.size != labels.size || logits.size < 2 || logits.any { !it.isFinite() }) return SignPrediction(null)
        val winner = logits.indices.maxBy { logits[it] }
        val top = logits[winner].toDouble()
        val runnerUp = logits.indices.filter { it != winner }.maxOf { logits[it].toDouble() }
        val sum = logits.sumOf { exp(it.toDouble() - top) }
        val confidence = 1.0 / sum
        val margin = (1.0 - exp(runnerUp - top)) / sum
        return SignPrediction(labels[winner].takeIf { confidence >= .90 && margin >= .30 })
    }
}

internal class AslOpenVocabulary(private val context: Context) : SignLanguagePackage, AutoCloseable {
    override val language = SignLanguageId.ASL250
    private val file = AtomicFile(File(context.noBackupFilesDir, "asl250-evaluation.tflite"))
    val installed get() = file.baseFile.isFile
    val entries by lazy {
        context.assets.open("sign/reference/asl250_es.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1).mapIndexed { index, row ->
                val columns = row.split('\t')
                require(columns.size == 3 && columns[0].toInt() == index && columns[2].isNotBlank())
                columns[1] to columns[2]
            }.toList().also { require(it.size == 250) }
        }
    }
    private val input = ByteBuffer.allocateDirect(AslWideInput.frames * AslWideInput.coordinates * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
    private val output = FloatArray(250)
    private var runtime: Interpreter? = null
    private var failed = false

    fun install(source: InputStream) {
        val data = source.readBounded()
        open(data).use { engine ->
            // Verify the dynamic input and float outputs on this device before enabling the option.
            val rng = java.util.Random(448)
            input.clear()
            val view = input.asFloatBuffer()
            repeat(view.capacity()) { view.put(rng.nextFloat()) }
            engine.run(input, output)
            require(output.all { it.isFinite() })
        }
        val stream = file.startWrite()
        try {
            stream.write(data)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    fun remove() = file.delete()

    @Synchronized override fun close() {
        runtime?.close()
        runtime = null
        failed = true
    }

    override fun identify(windows: List<List<SignFrame>>) = predict(windows).accepted

    @Synchronized override fun predict(windows: List<List<SignFrame>>): SignPrediction {
        if (failed) return SignPrediction(null)
        val window = windows.lastOrNull().orEmpty().mapNotNull { it.aslWide }
        if (window.size < 8) return SignPrediction(null)
        return try {
            val engine = runtime ?: file.openRead().use { open(it.readBounded()) }.also { runtime = it }
            input.clear()
            val view = input.asFloatBuffer()
            repeat(AslWideInput.frames) { step ->
                view.put(window[step * (window.size - 1) / (AslWideInput.frames - 1)])
            }
            engine.run(input, output)
            AslWideInput.decide(output, entries.map { it.second })
        } catch (_: Exception) {
            close()
            SignPrediction(null)
        } catch (_: LinkageError) {
            close()
            SignPrediction(null)
        }
    }

    private fun open(data: ByteArray): Interpreter {
        require(data.size == bytes && MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) } == hash)
        val model = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply { put(data); rewind() }
        val engine = Interpreter(model, Interpreter.Options().setNumThreads(1))
        try {
            require(engine.inputTensorCount == 1 && engine.outputTensorCount == 1)
            require(engine.getInputTensor(0).shapeSignature().contentEquals(intArrayOf(-1, AslWideInput.points, 3)))
            engine.resizeInput(0, intArrayOf(AslWideInput.frames, AslWideInput.points, 3), true)
            engine.allocateTensors()
            require(engine.getInputTensor(0).dataType() == DataType.FLOAT32 &&
                engine.getOutputTensor(0).dataType() == DataType.FLOAT32 &&
                engine.getOutputTensor(0).shape().contentEquals(intArrayOf(250)))
            return engine
        } catch (failure: Throwable) {
            engine.close()
            throw failure
        }
    }

    private fun InputStream.readBounded(): ByteArray {
        val data = ByteArray(bytes)
        var position = 0
        while (position < data.size) {
            val count = read(data, position, data.size - position)
            require(count > 0)
            position += count
        }
        require(read() == -1)
        return data
    }

    companion object {
        private const val bytes = 11242036
        private const val hash = "f55a2bb1ebe6d1e912a98e31c6ef3f995c9ae261f408fe115f2008099d3f0bb7"
    }
}

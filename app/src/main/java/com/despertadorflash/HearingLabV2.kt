package com.despertadorflash

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

/** Evaluates the two audited models without connecting them to live alerts. */
internal class HearingLabV2(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "hearing-lab-v2.zip"))
    val installed get() = file.baseFile.exists()

    fun install(input: InputStream) {
        val zip = input.bounded(15_000_000)
        readModels(zip.inputStream()).infer(FloatArray(15600))
        val stream = file.startWrite()
        try {
            stream.write(zip)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    fun remove() = file.delete()

    fun evaluate(pcm: FloatArray): Result = file.openRead().use { readModels(it).infer(pcm) }

    internal data class Result(val labels: List<Pair<String, Int>>, val windows: Int, val medianMs: Double)

    fun openLive(): Live {
        val models = file.openRead().use(::readModels)
        return Live(models.open())
    }

    internal class Live internal constructor(private val predictor: Predictor) : AutoCloseable {
        private val windows = HearingWindows()

        fun offer(samples: FloatArray): Result? {
            var result: Result? = null
            windows.offer(samples) { frame ->
                val (scores, elapsed) = predictor.run(frame, 0)
                result = Result(matches(scores), 1, elapsed / 1_000_000.0)
            }
            return result
        }

        override fun close() = predictor.close()
    }

    internal class Predictor internal constructor(
        private val feature: Interpreter,
        private val head: Interpreter
    ) : AutoCloseable {
        private val wave = buffer(15600)
        private val embedding = buffer(1024)
        private val output = buffer(8)

        fun run(pcm: FloatArray, offset: Int): Pair<FloatArray, Long> {
            wave.clear()
            val floats = wave.asFloatBuffer()
            for (i in 0 until 15600) floats.put(pcm.getOrElse(offset + i) { 0f })
            embedding.clear()
            output.clear()
            val began = System.nanoTime()
            feature.run(wave, embedding)
            embedding.rewind()
            head.run(embedding, output)
            val elapsed = System.nanoTime() - began
            output.rewind()
            val scores = output.asFloatBuffer()
            val values = FloatArray(labels.size) { scores.get() }
            require(values.all { it in 0f..1f })
            return values to elapsed
        }

        override fun close() {
            try { head.close() } finally { feature.close() }
        }
    }

    private data class Models(val extractor: ByteArray, val classifier: ByteArray) {
        fun open(): Predictor {
            val feature = interpreter(extractor)
            try {
                val head = interpreter(classifier)
                try {
                    checkTensors(feature, intArrayOf(15600), intArrayOf(1, 1024))
                    checkTensors(head, intArrayOf(1, 1024), intArrayOf(1, 8))
                    return Predictor(feature, head)
                } catch (error: Throwable) {
                    head.close()
                    throw error
                }
            } catch (error: Throwable) {
                feature.close()
                throw error
            }
        }

        fun infer(pcm: FloatArray): Result {
            require(pcm.isNotEmpty() && pcm.size <= 20 * 16000 && pcm.all { it.isFinite() })
            val best = FloatArray(labels.size)
            val times = mutableListOf<Long>()
            open().use { predictor ->
                var offset = 0
                do {
                    val (values, elapsed) = predictor.run(pcm, offset)
                    times.add(elapsed)
                    best.indices.forEach { i -> best[i] = maxOf(best[i], values[i]) }
                    if (offset + 15600 >= pcm.size) break
                    offset += 7680
                } while (offset < pcm.size)
            }
            return Result(matches(best), times.size, times.sorted()[times.size / 2] / 1_000_000.0)
        }
    }

    private fun readModels(input: InputStream): Models {
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && entry.name !in files)
                val limit = when (entry.name) {
                    "extractor.tflite" -> 13_000_000
                    "head.tflite" -> 150_000
                    else -> error("Entrada de paquete inesperada")
                }
                files[entry.name] = zip.bounded(limit)
                zip.closeEntry()
            }
        }
        val extractor = files.getValue("extractor.tflite")
        val classifier = files.getValue("head.tflite")
        require(digest(extractor) == extractorHash && digest(classifier) == headHash)
        return Models(extractor, classifier)
    }

    companion object {
        private const val extractorHash = "76710d8b202dd07dc5f023bb2f040ebd3e288d7bf641bd97d403800ee58a10a1"
        private const val headHash = "7621d8f57e5765486ca6c6441db2b4038b3f4cc2ef629577e0434876a4bfa2f6"
        private val labels = listOf("Alarma", "Timbre", "Golpe de puerta", "Bocina", "Ladrido", "Llanto", "Sirena", "Voz")
        private val thresholds = floatArrayOf(.81f, .93f, .75f, .78f, .86f, .73f, .98f, .65f)

        private fun matches(scores: FloatArray) = labels.indices.filter { scores[it] >= thresholds[it] }
            .map { labels[it] to (100 * scores[it]).toInt() }

        private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }

        private fun InputStream.bounded(max: Int): ByteArray {
            val output = ByteArrayOutputStream()
            val scratch = ByteArray(8192)
            while (true) {
                val count = read(scratch)
                if (count == -1) return output.toByteArray()
                require(count <= max - output.size())
                output.write(scratch, 0, count)
            }
        }

        private fun buffer(size: Int) = ByteBuffer.allocateDirect(size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
        private fun interpreter(data: ByteArray) = Interpreter(
            ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply { put(data); rewind() },
            Interpreter.Options().setNumThreads(1)
        )

        private fun checkTensors(runtime: Interpreter, input: IntArray, output: IntArray) {
            require(runtime.inputTensorCount == 1 && runtime.outputTensorCount == 1)
            val first = runtime.getInputTensor(0)
            val last = runtime.getOutputTensor(0)
            require(first.shape().contentEquals(input) && last.shape().contentEquals(output))
            require(first.dataType() == DataType.FLOAT32 && last.dataType() == DataType.FLOAT32)
            runtime.allocateTensors()
        }
    }
}


/** Accumulates only the current window, reusing the 7.920 samples shared by consecutive windows. */
internal class HearingWindows {
    private val frame = FloatArray(15600)
    private var used = 0

    fun offer(samples: FloatArray, ready: (FloatArray) -> Unit) {
        var from = 0
        while (from < samples.size) {
            val count = minOf(frame.size - used, samples.size - from)
            samples.copyInto(frame, used, from, from + count)
            used += count
            from += count
            if (used == frame.size) {
                ready(frame)
                frame.copyInto(frame, 0, 7680)
                used -= 7680
            }
        }
    }
}

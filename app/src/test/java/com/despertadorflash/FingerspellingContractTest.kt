package com.despertadorflash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.exp

/** Synthetic checks for the future LiteRT adapter. No model or camera is required. */
class FingerspellingContractTest {
    private data class Decoded(val text: String, val confidence: Double)

    private fun decode(logits: List<FloatArray>, validFrames: Int, alphabet: List<String>): Decoded? {
        if (validFrames !in 1..logits.size) return null
        val blank = alphabet.size
        val text = StringBuilder()
        val peaks = mutableListOf<Double>()
        var previous = -1
        for (frame in logits.take(validFrames)) {
            if (frame.size != blank + 1 || frame.any { !it.isFinite() }) return null
            val token = frame.indices.maxBy { frame[it] }
            if (token != blank) {
                val peak = 1.0 / frame.sumOf { exp(it.toDouble() - frame[token].toDouble()) }
                if (token == previous) {
                    peaks[peaks.lastIndex] = maxOf(peaks.last(), peak)
                } else {
                    text.append(alphabet[token])
                    peaks.add(peak)
                }
            }
            previous = token
        }
        return Decoded(text.toString(), if (peaks.isEmpty()) 0.0 else peaks.average())
    }

    @Test
    fun collapsesRunsBeforeRemovingBlankAndIgnoresPadding() {
        val a = floatArrayOf(5f, 0f, 0f)
        val strongerA = floatArrayOf(8f, 0f, 0f)
        val b = floatArrayOf(0f, 5f, 0f)
        val blank = floatArrayOf(0f, 0f, 5f)
        val logits = listOf(a, strongerA, blank, a, b, b, floatArrayOf(Float.NaN))
        val result = requireNotNull(decode(logits, 6, listOf("a", "b")))
        assertEquals("aab", result.text)
        assertEquals((1 / (1 + 2 * exp(-8.0)) + 2 / (1 + 2 * exp(-5.0))) / 3, result.confidence, 1e-7)
        assertNull(decode(logits, 7, listOf("a", "b")))
    }

    @Test
    fun blankOnlyAndTiedLogitsMatchPythonGreedyDecoding() {
        val blank = floatArrayOf(0f, 0f, 5f)
        val tied = floatArrayOf(0f, 0f, 0f)
        val alphabet = listOf("a", "b")
        assertEquals(Decoded("", 0.0), decode(listOf(blank), 1, alphabet))
        assertEquals(Decoded("a", 1.0 / 3), decode(listOf(tied), 1, alphabet))
        assertNull(decode(listOf(blank), 0, alphabet))
        assertNull(decode(listOf(blank), 2, alphabet))
    }
}

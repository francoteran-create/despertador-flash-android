package com.despertadorflash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Functional448Test {
    @Test fun aslInputPreservesGroupOffsetsAndMissingPoints() {
        val point = listOf(floatArrayOf(1f, 2f, 3f))
        val packed = AslWideInput.pack(emptyList(), point, emptyList(), point)
        assertEquals(1629, packed.size)
        assertTrue(packed[0].isNaN())
        assertEquals(2f, packed[468 * 3 + 1], 0f)
        assertTrue(packed[489 * 3].isNaN())
        assertEquals(3f, packed[522 * 3 + 2], 0f)
    }

    @Test fun aslRejectsUncertainAndInvalidPredictions() {
        val labels = listOf("Hola", "Adiós")
        assertNull(AslWideInput.decide(floatArrayOf(1f, 1f), labels).accepted)
        assertNull(AslWideInput.decide(floatArrayOf(Float.NaN, 0f), labels).accepted)
        assertEquals("Hola", AslWideInput.decide(floatArrayOf(8f, 0f), labels).accepted)
    }

    @Test fun hearingWindowsOverlapAcrossRecorderBlocks() {
        val ranges = mutableListOf<Pair<Float, Float>>()
        val windows = HearingWindows()
        for (chunk in 0..2) {
            windows.offer(FloatArray(8000) { (chunk * 8000 + it).toFloat() }) { frame ->
                ranges += frame.first() to frame.last()
            }
        }
        assertEquals(listOf(0f to 15599f, 7680f to 23279f), ranges)
    }
}

package com.despertadorflash

import kotlin.math.abs
import kotlin.math.hypot

/** HandLandmarker image coordinates plus aspect ratio, kept only in the live frame buffer. */
internal data class AslHand(val points: FloatArray, val aspect: Float, val side: String) {
    fun x(index: Int) = points[index * 3] * aspect
    fun y(index: Int) = points[index * 3 + 1]
    fun distance(first: Int, second: Int) = hypot(x(first) - x(second), y(first) - y(second))
    val scale get() = distance(0, 9)

    fun normalized(): FloatArray {
        val divisor = scale.coerceAtLeast(.012f)
        val flip = if (side == "Left") -1f else 1f
        return FloatArray(63) { index ->
            val delta = points[index] - points[index % 3]
            val value = when (index % 3) {
                0 -> delta * aspect * flip
                1 -> delta
                else -> delta * aspect * .5f
            }
            (value / divisor).coerceIn(-4f, 4f)
        }
    }

    fun extends(finger: Int): Boolean {
        val base = finger * 4 + 1
        return distance(base, base + 3) > distance(base, base + 1) * 1.65f &&
            distance(0, base + 3) > distance(0, base + 1) * 1.16f
    }
}

internal object AslLetterMotion {
    private data class Point(val x: Float, val y: Float)
    private data class Movement(val at: Long, val hand: AslHand)

    fun steady(history: List<SignFrame>): Boolean {
        val track = sameHand(history, 720)
        if (track.size < 3 || track.last().at - track.first().at < 310) return false
        val newest = track.last()
        val held = track.filter { newest.at - it.at <= 510 }
        if (held.last().at - held.first().at < 265) return false
        val reference = held.first().hand
        val scale = newest.hand.scale
        return held.all { frame ->
            // Measure finger movement as well as palm translation, regardless of camera mirror.
            listOf(0, 8, 12, 16, 20).all { index -> hypot(frame.hand.x(index) - reference.x(index),
                frame.hand.y(index) - reference.y(index)) <= scale * .34f }
        }
    }

    fun detect(history: List<SignFrame>): String? {
        val track = sameHand(history, 1550)
        if (track.size < 4) return null
        val end = track.last().at
        for (start in 0..track.size - 4) {
            val recent = track.subList(start, track.size)
            if (end - recent.first().at !in 260..1450) continue
            val scale = recent.map { it.hand.scale }.sorted()[recent.size / 2]
            if (scale < .025f) continue
            val startingPose = recent.take(3)
            // Establish the correct finger near the start. Its shape may change during a stroke.
            if (startingPose.any { it.hand.extends(4) && !it.hand.extends(1) && !it.hand.extends(2) && !it.hand.extends(3) } &&
                drawsJ(points(recent, 20, scale))) return "J"
            if (startingPose.any { it.hand.extends(1) && !it.hand.extends(2) && !it.hand.extends(3) && !it.hand.extends(4) } &&
                drawsZ(points(recent, 8, scale))) return "Z"
        }
        return null
    }

    private fun sameHand(history: List<SignFrame>, duration: Int): List<Movement> {
        val latest = history.lastOrNull() ?: return emptyList()
        val side = latest.alphabet?.side ?: return emptyList()
        var next = latest.time
        return history.asReversed().takeWhile {
            val contiguous = it.alphabet != null && it.alphabet.side == side &&
                latest.time - it.time <= duration && next - it.time <= 320
            next = it.time
            contiguous
        }.asReversed().mapNotNull { frame -> frame.alphabet?.let { Movement(frame.time, it) } }
    }

    private fun points(track: List<Movement>, finger: Int, scale: Float) = track.map {
        Point(it.hand.x(finger) / scale, it.hand.y(finger) / scale)
    }

    private fun drawsJ(points: List<Point>): Boolean {
        val lowest = points.indices.maxBy { points[it].y }
        if (lowest !in 1 until points.lastIndex) return false
        val first = points.first()
        val low = points[lowest]
        val last = points.last()
        return low.y - first.y >= .60f && low.y - last.y >= .27f &&
            abs(last.x - low.x) >= .34f &&
            abs(low.x - first.x) <= (low.y - first.y) * .85f
    }

    private fun drawsZ(points: List<Point>): Boolean {
        val start = points.first()
        val end = points.last()
        for (first in 1 until points.lastIndex - 1) {
            val upper = points[first]
            val top = upper.x - start.x
            if (abs(top) < .44f || abs(upper.y - start.y) > abs(top) * .80f) continue
            for (second in first + 1 until points.lastIndex) {
                val lower = points[second]
                val diagonal = lower.x - upper.x
                val bottom = end.x - lower.x
                if (top * diagonal >= 0 || top * bottom <= 0 ||
                    abs(diagonal) < .44f || abs(bottom) < .42f) continue
                if (lower.y - upper.y >= .32f && abs(end.y - lower.y) <= abs(bottom) * .80f) return true
            }
        }
        return false
    }
}

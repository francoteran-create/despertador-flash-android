package com.despertadorflash

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.google.mediapipe.tasks.vision.holisticlandmarker.HolisticLandmarkerResult
import kotlin.math.hypot

private val expressionFeatures = listOf("browInnerUp", "browDownLeft", "browDownRight", "eyeBlinkLeft",
    "eyeBlinkRight", "jawOpen", "mouthPucker", "mouthSmileLeft", "mouthSmileRight")

internal fun HolisticLandmarkerResult.signFrame(time: Long, aspect: Float, includeAslWide: Boolean = false): SignFrame {
    val pose = poseLandmarks()
    val left = leftHandLandmarks()
    val right = rightHandLandmarks()
    val detected = (if (left.size == 21) 1 else 0) + (if (right.size == 21) 1 else 0)
    val raw = if (includeAslWide && (left.size == 21 || right.size == 21)) {
        fun points(group: List<NormalizedLandmark>) = group.map { floatArrayOf(it.x(), it.y(), it.z()) }
        AslWideInput.pack(points(faceLandmarks()), points(left), points(pose), points(right))
    } else null
    val shoulderA = pose.getOrNull(11)
    val shoulderB = pose.getOrNull(12)
    if (shoulderA == null || shoulderB == null ||
        shoulderA.visibility().orElse(.0f) < .5f || shoulderB.visibility().orElse(.0f) < .5f) {
        return SignFrame(time, null, null, null, raw, detected)
    }
    val torsoX = (shoulderA.x() + shoulderB.x()) * .5f
    val torsoY = (shoulderA.y() + shoulderB.y()) * .5f
    val width = hypot((shoulderA.x() - shoulderB.x()) * aspect, shoulderA.y() - shoulderB.y())
    if (!width.isFinite() || width < .055f) return SignFrame(time, null, null, null, raw, detected)
    val expressions = faceBlendshapes().orElse(emptyList()).associate { it.categoryName() to it.score() }
    val expression = if (expressions.keys.containsAll(expressionFeatures))
        FloatArray(expressionFeatures.size) { expressions.getValue(expressionFeatures[it]) } else null

    return SignFrame(time, handFeatures(left, aspect, torsoX, torsoY, width),
        handFeatures(right, aspect, torsoX, torsoY, width), expression, raw, detected)
}

internal fun HolisticLandmarkerResult.overlayHands() = listOf(leftHandLandmarks(), rightHandLandmarks())

internal fun HandLandmarkerResult.personalFrame(time: Long, aspect: Float): SignFrame {
    val raw = landmarks()
    val samples = raw.mapIndexedNotNull { index, hand ->
        // Camera coordinates for wrist motion, and palm-relative shape for finger articulation.
        val features = handFeatures(hand, aspect, .5f, .5f, .3f) ?: return@mapIndexedNotNull null
        val side = handedness().getOrNull(index)?.firstOrNull()
        val points = FloatArray(63) { i ->
            val point = hand[i / 3]
            when (i % 3) {
                0 -> point.x()
                1 -> point.y()
                else -> point.z()
            }
        }
        HandCandidate(side?.categoryName(), side?.score() ?: 0f, features, points)
    }.sortedByDescending { it.confidence }
    var left: FloatArray? = null
    var right: FloatArray? = null
    for (hand in samples) {
        when {
            hand.side.equals("Left", ignoreCase = true) && left == null -> left = hand.features
            hand.side.equals("Right", ignoreCase = true) && right == null -> right = hand.features
            left == null -> left = hand.features
            right == null -> right = hand.features
        }
    }
    val alphabet = samples.singleOrNull()?.let { AslHand(it.points, aspect, it.side.orEmpty()) }
    return SignFrame(time, left, right, null, detectedHands = raw.count { it.size == 21 }, alphabet = alphabet)
}

private data class HandCandidate(
    val side: String?, val confidence: Float, val features: FloatArray, val points: FloatArray
)

internal fun handFeatures(hand: List<NormalizedLandmark>, aspect: Float, centerX: Float,
                         centerY: Float, width: Float): FloatArray? {
    if (hand.size != 21 || hand.any { !it.x().isFinite() || !it.y().isFinite() || !it.z().isFinite() }) return null
    val wrist = hand[0]
    if (wrist.x() !in 0f..1f || wrist.y() !in 0f..1f) return null
    val knuckle = hand[9]
    val scale = hypot((knuckle.x() - wrist.x()) * aspect, knuckle.y() - wrist.y())
    if (scale < .018f) return null
    val values = FloatArray(2 + 20 * 3)
    values[0] = ((wrist.x() - centerX) * aspect / width).coerceIn(-3f, 3f)
    values[1] = ((wrist.y() - centerY) / width).coerceIn(-3f, 3f)
    for (index in 1..20) {
        val point = hand[index]
        val base = 2 + (index - 1) * 3
        values[base] = (((point.x() - wrist.x()) * aspect) / scale).coerceIn(-3f, 3f)
        values[base + 1] = ((point.y() - wrist.y()) / scale).coerceIn(-3f, 3f)
        values[base + 2] = ((point.z() - wrist.z()) * aspect * .5f / scale).coerceIn(-3f, 3f)
    }
    return values
}

package com.despertadorflash

import kotlin.math.sqrt

/** Isolated hand-shape templates with no frames, biometrics service, or sign dictionary sharing. */
internal class PersonalGestureProfiles(private val store: SignDictionaryStore) {
    fun load(): SignExamples = store.load().examples

    fun add(name: String, pose: SignFrame): SignExamples {
        val previous = load()
        require(name.isNotBlank() && name.length <= maxName && previous.size < maxProfiles)
        require(previous.keys.none { it.equals(name, ignoreCase = true) })
        val matcher = PersonalSignPackage().apply { restore(previous) }
        check(matcher.teach(name, listOf(pose)))
        store.save(SignDictionary(examples = matcher.snapshot()))
        return load().also { check(it[name]?.size == 1) }
    }

    fun delete(name: String): SignExamples {
        store.save(SignDictionary(examples = load() - name))
        return load().also { check(name !in it) }
    }

    companion object {
        const val maxName = 40
        const val maxProfiles = 24
    }
}

/** The sample is the component-wise median of a brief stable hold. */
internal object GesturePose {
    fun sample(frames: List<SignFrame>): SignFrame? {
        if (frames.size < 4 || frames.last().time - frames.first().time < 650) return null
        val hands = frames.mapNotNull { it.left }
        if (hands.size != frames.size || hands.any { it.size != dimensions }) return null
        val median = FloatArray(dimensions) { index -> hands.map { it[index] }.sorted()[hands.size / 2] }
        if (hands.any { distance(it, median) > .13 }) return null
        return SignFrame(frames.last().time, median, null, null)
    }

    private fun distance(a: FloatArray, b: FloatArray): Double = sqrt(
        (2 until dimensions).sumOf { i ->
            val delta = a[i].toDouble() - b[i]
            delta * delta
        } / (dimensions - 2)
    )

    private const val dimensions = 62
}

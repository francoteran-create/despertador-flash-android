package com.despertadorflash

/** A short, isolated rise in the measured envelope. This evidence carries no sound class. */
internal object SoundTransient {
    fun present(pcm: FloatArray): Boolean {
        val width = 320
        val count = pcm.size / width
        if (count < 12) return false
        val energy = DoubleArray(count) { band ->
            val start = band * width
            var sum = 0.0
            for (index in start until start + width) sum += pcm[index].toDouble() * pcm[index]
            sum / width
        }
        val peak = energy.max()
        val floor = energy.sorted()[count / 2]
        if (!peak.isFinite() || peak < .000025 || peak < floor * 10) return false
        val high = peak * .15
        return energy.count { it >= high } <= 9
    }
}

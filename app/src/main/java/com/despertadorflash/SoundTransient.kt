package com.despertadorflash

/** A short rise carries no sound class. */
internal object SoundTransient {
    fun present(pcm: FloatArray): Boolean = SoundPeak.offsetMs(pcm) >= 0
}

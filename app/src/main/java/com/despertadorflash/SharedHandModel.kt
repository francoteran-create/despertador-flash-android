package com.despertadorflash

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Rebuilds the official task in app-private cache, only when legacy Señas opens its detector. */
internal object SharedHandModel {
    private const val digest = "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"
    private const val taskBytes = 7_819_105L
    private const val gestureLandmarkOffset = 2_340_044
    private const val landmarkBytes = 5_478_949
    private var verified = false

    @Synchronized
    fun load(context: Context): ByteBuffer {
        val file = context.cacheDir.resolve("hand-landmarker-${digest.take(12)}.task")
        if (!verified || file.length() != taskBytes) {
            val cachedDigest = if (file.length() == taskBytes) file.inputStream().use(::sha256) else null
            if (cachedDigest != digest) build(context, AtomicFile(file))
            verified = true
        }
        return RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, taskBytes) }
    }

    private fun build(context: Context, cache: AtomicFile) {
        val hash = MessageDigest.getInstance("SHA-256")
        val file = cache.startWrite()
        val output = DigestOutputStream(file, hash)
        try {
            context.assets.open("sign/hand_model_prefix.bin").use { it.copyTo(output) }
            DataInputStream(context.assets.open("gestures/gesture_recognizer.task")).use { gesture ->
                check(gesture.skipBytes(gestureLandmarkOffset) == gestureLandmarkOffset)
                val buffer = ByteArray(32 * 1024)
                var remaining = landmarkBytes
                while (remaining > 0) {
                    val size = minOf(remaining, buffer.size)
                    gesture.readFully(buffer, 0, size)
                    output.write(buffer, 0, size)
                    remaining -= size
                }
            }
            context.assets.open("sign/hand_model_suffix.bin").use { it.copyTo(output) }
            check(file.channel.size() == taskBytes && hex(hash.digest()) == digest) { "Hand Landmarker: integridad inválida" }
            cache.finishWrite(file)
        } catch (error: Exception) {
            cache.failWrite(file)
            throw error
        }
    }

    private fun sha256(input: InputStream): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return hex(hash.digest())
            hash.update(buffer, 0, read)
        }
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

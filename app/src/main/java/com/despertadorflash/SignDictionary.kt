package com.despertadorflash

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

internal typealias SignExamples = Map<String, List<List<SignFrame>>>

internal data class SignDictionary(val examples: SignExamples = emptyMap(), val favorites: List<String> = emptyList()) {
    companion object {
        const val maxText = 240
        const val maxFavorites = 12
    }
}

internal interface SignDictionaryStore {
    fun load(): SignDictionary
    fun save(dictionary: SignDictionary)
}

internal class PrivateSignDictionary(
    context: Context, fileName: String = "personal_signs.dat"
) : SignDictionaryStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, fileName))

    override fun load(): SignDictionary = try {
        file.openRead().use(SignDictionaryCodec::read)
    } catch (failure: FileNotFoundException) {
        if (file.baseFile.exists()) throw failure
        SignDictionary()
    }

    override fun save(dictionary: SignDictionary) {
        if (dictionary.examples.isEmpty() && dictionary.favorites.isEmpty()) {
            file.delete()
            val base = file.baseFile
            check(!base.exists() && !File(base.path + ".bak").exists() && !File(base.path + ".new").exists())
            return
        }
        val stream = file.startWrite()
        try {
            SignDictionaryCodec.write(stream, dictionary)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }
}

internal object SignDictionaryCodec {
    private const val schema = 0x41534701

    fun write(stream: OutputStream, value: SignDictionary) {
        val data = DataOutputStream(stream)
        require(value.examples.size <= PersonalSignPackage.maxLabels && value.favorites.size <= SignDictionary.maxFavorites)
        data.writeInt(schema)
        data.writeInt(value.examples.size)
        for ((text, examples) in value.examples) {
            require(text.isNotBlank() && text.length <= SignDictionary.maxText)
            data.writeUTF(text)
            data.writeInt(examples.size)
            for (sample in examples) {
                require(sample.size == PersonalSignPackage.steps)
                for (frame in sample) {
                    require((frame.left?.size ?: 62) == 62 && (frame.right?.size ?: 62) == 62 &&
                        (frame.expression?.size ?: 9) == 9)
                    data.writeFeatures(frame.left)
                    data.writeFeatures(frame.right)
                    data.writeFeatures(frame.expression)
                }
            }
        }
        data.writeInt(value.favorites.size)
        value.favorites.forEach(data::writeUTF)
        data.flush()
    }

    fun read(stream: InputStream): SignDictionary {
        val data = DataInputStream(stream)
        require(data.readInt() == schema)
        val entries = data.readInt()
        require(entries in 0..PersonalSignPackage.maxLabels)
        val examples = linkedMapOf<String, List<List<SignFrame>>>()
        repeat(entries) {
            val label = data.readText()
            require(label !in examples)
            val count = data.readInt()
            require(count in 1..PersonalSignPackage.maxSamples)
            examples[label] = List(count) {
                List(PersonalSignPackage.steps) { step ->
                    SignFrame(step * 100L, data.readFeatures(62), data.readFeatures(62), data.readFeatures(9))
                }
            }
        }
        val favorites = data.readInt()
        require(favorites in 0..SignDictionary.maxFavorites)
        return SignDictionary(examples, List(favorites) { data.readText() }.distinct())
    }

    private fun DataInputStream.readText(): String = readUTF().also {
        require(it.isNotBlank() && it.length <= SignDictionary.maxText)
    }

    private fun DataInputStream.readFeatures(size: Int): FloatArray? =
        if (!readBoolean()) null else FloatArray(size) {
            readFloat().also { require(it.isFinite() && it in -3f..3f) }
        }

    private fun DataOutputStream.writeFeatures(features: FloatArray?) {
        writeBoolean(features != null)
        features?.forEach { require(it.isFinite() && it in -3f..3f); writeFloat(it) }
    }
}

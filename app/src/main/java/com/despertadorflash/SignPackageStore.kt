package com.despertadorflash

import android.content.Context
import android.util.AtomicFile
import android.os.SystemClock
import org.json.JSONObject
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import android.util.Base64
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

internal data class DownloadableSignPackage(
    val id: String, val name: String, val language: String, val kind: String, val version: Int,
    val license: String, val url: URI, val bytes: Int, val sha256: String, val minAppVersion: Int
)

internal class SignPackageStore(private val context: Context) {
    private val root = File(context.noBackupFilesDir, "language-packages")
    private val catalog = AtomicFile(File(root, "catalog.json"))
    private val trust by lazy {
        context.assets.list("sign/catalog").orEmpty().takeIf { "trust.json" in it }?.let {
            val config = JSONObject(context.assets.open("sign/catalog/trust.json").use { stream ->
                stream.readBounded(8192).toString(Charsets.UTF_8)
            })
            val key = KeyFactory.getInstance("EC").generatePublic(
                X509EncodedKeySpec(Base64.decode(config.getString("publicKey"), Base64.DEFAULT))
            )
            httpsUri(config.getString("url")) to key
        }
    }

    val configured get() = trust != null

    fun cached(): List<DownloadableSignPackage> = synchronized(lock) {
        val (url, key) = trust ?: return@synchronized emptyList()
        cachedCatalog(url, key)?.entries.orEmpty()
    }

    fun refresh(): List<DownloadableSignPackage> {
        val (url, key) = requireNotNull(trust)
        val bytes = download(url, catalogLimit)
        val next = parseCatalog(bytes, url, key)
        return synchronized(lock) {
            val current = cachedCatalog(url, key)
            require(current == null || next.revision > current.revision ||
                (next.revision == current.revision && next.digest == current.digest))
            write(catalog, bytes)
            next.entries
        }
    }

    fun installed(): Map<String, Int> = synchronized(lock) {
        root.listFiles().orEmpty().mapNotNull { file ->
            if (file.extension != "zip" || !idPattern.matches(file.nameWithoutExtension)) return@mapNotNull null
            runCatching {
                val manifest = AtomicFile(file).openRead().use { inspectArchive(it).manifest }
                val id = file.nameWithoutExtension
                require(manifest.getString("id") == id)
                id to manifest.getInt("version")
            }.getOrNull()
        }.toMap()
    }

    fun install(entry: DownloadableSignPackage) {
        require(entry in cached() && entry.minAppVersion <= appVersion())
        val content = download(entry.url, entry.bytes)
        verifyRuntime(validatePackage(content, entry))
        synchronized(lock) {
            require(entry in cached() && entry.version >= (installed()[entry.id] ?: 0))
            write(packageFile(entry.id), content)
        }
    }

    fun remove(id: String) = synchronized(lock) { packageFile(id).delete() }

    private fun cachedCatalog(url: URI, key: PublicKey): ParsedCatalog? =
        try {
            parseCatalog(catalog.openRead().use { it.readBounded(catalogLimit) }, url, key)
        } catch (_: java.io.FileNotFoundException) {
            null
        }

    private fun packageFile(id: String): AtomicFile {
        require(idPattern.matches(id))
        return AtomicFile(File(root, "$id.zip"))
    }

    private fun appVersion(): Int {
        @Suppress("DEPRECATION")
        return context.packageManager.getPackageInfo(context.packageName, 0).versionCode
    }

    private fun write(file: AtomicFile, bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }

    companion object {
        private val lock = Any()
        private const val catalogLimit = 128 * 1024
        private const val modelLimit = 16 * 1024 * 1024
        private val idPattern = Regex("[a-z0-9][a-z0-9-]{0,63}")
        private val digestPattern = Regex("[a-f0-9]{64}")

        internal data class ParsedCatalog(val revision: Long, val digest: String, val entries: List<DownloadableSignPackage>)

        fun parseCatalog(envelope: ByteArray, origin: URI, key: PublicKey): ParsedCatalog {
            val wrapper = JSONObject(envelope.toString(Charsets.UTF_8))
            val payload = Base64.decode(wrapper.getString("payload"), Base64.DEFAULT)
            val signature = Base64.decode(wrapper.getString("signature"), Base64.DEFAULT)
            require(Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(payload)
                verify(signature)
            })
            val index = JSONObject(payload.toString(Charsets.UTF_8))
            require(index.getInt("schema") == 1)
            val revision = index.getLong("revision")
            val entries = index.getJSONArray("packages")
            require(revision > 0 && entries.length() <= 128)
            val packages = List(entries.length()) { i ->
                val row = entries.getJSONObject(i)
                val url = httpsUri(row.getString("url"))
                require(url.host.equals(origin.host, ignoreCase = true))
                DownloadableSignPackage(row.getString("id"), row.getString("name"), row.getString("language"),
                    row.getString("kind"), row.getInt("version"), row.getString("license"), url,
                    row.getInt("bytes"), row.getString("sha256"), row.getInt("minAppVersion")).also {
                    require(idPattern.matches(it.id) && it.name.isNotBlank() && it.name.length <= 100)
                    require(Locale.forLanguageTag(it.language).language.isNotBlank() && it.language.length <= 35)
                    require(it.kind in setOf("isolated-sign", "isolated-letter", "fingerspelling-ctc", "translation"))
                    require(it.version > 0 && it.minAppVersion > 0 && it.bytes in 1..modelLimit)
                    require(it.license in setOf("MIT", "Apache-2.0", "CC-BY-4.0", "CC0-1.0"))
                    require(digestPattern.matches(it.sha256))
                }
            }
            require(packages.map { it.id }.distinct().size == packages.size)
            return ParsedCatalog(revision, digest(payload), packages)
        }

        internal data class Archive(val manifest: JSONObject, val model: ByteArray)

        fun validatePackage(content: ByteArray, entry: DownloadableSignPackage): Archive {
            require(content.size == entry.bytes && digest(content) == entry.sha256)
            val archive = inspectArchive(content.inputStream())
            val meta = archive.manifest
            require(meta.getString("id") == entry.id && meta.getInt("version") == entry.version &&
                meta.getString("language") == entry.language && meta.getString("kind") == entry.kind &&
                meta.getString("license") == entry.license)
            return archive
        }

        private fun verifyRuntime(archive: Archive) {
            val bytes = ByteBuffer.allocateDirect(archive.model.size).order(ByteOrder.nativeOrder())
            bytes.put(archive.model)
            bytes.rewind()
            Interpreter(bytes, Interpreter.Options().setNumThreads(1)).use { runtime ->
                require(runtime.inputTensorCount == 1 && runtime.outputTensorCount == 1)
                for ((name, tensor) in listOf("input" to runtime.getInputTensor(0),
                    "output" to runtime.getOutputTensor(0))) {
                    val declared = archive.manifest.getJSONObject(name)
                    val dims = declared.getJSONArray("shape")
                    require(dims.length() in 1..5 && declared.getString("dtype") == "float32")
                    val expected = IntArray(dims.length()) { dims.getInt(it) }
                    require(expected.all { it in 1..65_536 })
                    var elements = 1
                    for (dimension in expected) {
                        require(elements <= modelLimit / Float.SIZE_BYTES / dimension)
                        elements *= dimension
                    }
                    require(tensor.shape().contentEquals(expected) && tensor.dataType() == DataType.FLOAT32)
                }
                runtime.allocateTensors()
                val inputSize = runtime.getInputTensor(0).numBytes()
                val outputSize = runtime.getOutputTensor(0).numBytes()
                require(inputSize in 1..modelLimit && outputSize in 1..modelLimit)
                val input = ByteBuffer.allocateDirect(inputSize).order(ByteOrder.nativeOrder())
                val output = ByteBuffer.allocateDirect(outputSize).order(ByteOrder.nativeOrder())
                runtime.run(input, output)
                output.rewind()
                val floats = output.asFloatBuffer()
                while (floats.hasRemaining()) require(floats.get().isFinite())
            }
        }

        private fun inspectArchive(stream: InputStream): Archive {
            val files = mutableMapOf<String, ByteArray>()
            ZipInputStream(stream).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val limit = when (entry.name) {
                        "manifest.json", "NOTICE.txt" -> 64 * 1024
                        "model.tflite" -> modelLimit
                        else -> error("Unexpected package entry")
                    }
                    require(!entry.isDirectory && entry.name !in files)
                    files[entry.name] = zip.readBounded(limit)
                    zip.closeEntry()
                }
            }
            val model = files.getValue("model.tflite")
            require(model.size > 8 && model.copyOfRange(4, 8).contentEquals("TFL3".toByteArray()))
            require(files.getValue("NOTICE.txt").toString(Charsets.UTF_8).isNotBlank())
            val meta = JSONObject(files.getValue("manifest.json").toString(Charsets.UTF_8))
            require(meta.getInt("schema") == 1 && meta.getString("sha256") == digest(model))
            return Archive(meta, model)
        }

        private fun httpsUri(value: String): URI = URI(value).also {
            require(it.scheme == "https" && it.host != null && it.port in listOf(-1, 443) &&
                it.userInfo == null && it.fragment == null)
        }

        private fun download(url: URI, limit: Int): ByteArray {
            val connection = url.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                require(connection.responseCode == 200)
                require(connection.getHeaderFieldLong("Content-Length", -1) <= limit)
                val deadline = SystemClock.elapsedRealtime() + 90_000L
                return connection.inputStream.use { it.readBounded(limit, deadline) }
            } finally {
                connection.disconnect()
            }
        }

        private fun InputStream.readBounded(limit: Int, deadline: Long? = null): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                require(deadline == null || SystemClock.elapsedRealtime() < deadline)
                val count = read(buffer)
                if (count < 0) return output.toByteArray()
                require(count <= limit - output.size())
                output.write(buffer, 0, count)
            }
        }

        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}

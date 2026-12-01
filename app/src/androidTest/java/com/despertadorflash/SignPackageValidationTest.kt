package com.despertadorflash

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class SignPackageValidationTest {
    private val origin = URI("https://packages.example.com/catalog.json")

    @Test
    fun acceptsCatalogOnlyWithMatchingSignatureAndOrigin() {
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        fun envelope(host: String, tamper: Boolean = false): ByteArray {
            val row = JSONObject().put("id", "asl-letters").put("name", "ASL")
                .put("language", "ase").put("kind", "isolated-letter").put("version", 1)
                .put("license", "MIT").put("url", "https://$host/asl.zip")
                .put("bytes", 512).put("sha256", "a".repeat(64)).put("minAppVersion", 85)
            val payload = JSONObject().put("schema", 1).put("revision", 10)
                .put("packages", JSONArray().put(row)).toString().toByteArray()
            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(payload)
                sign()
            }
            if (tamper) payload[0] = 0
            return JSONObject().put("payload", Base64.encodeToString(payload, Base64.NO_WRAP))
                .put("signature", Base64.encodeToString(signature, Base64.NO_WRAP)).toString().toByteArray()
        }
        assertEquals(10L, SignPackageStore.parseCatalog(envelope(origin.host), origin, key.public).revision)
        assertTrue(runCatching { SignPackageStore.parseCatalog(envelope(origin.host, true), origin, key.public) }.isFailure)
        assertTrue(runCatching { SignPackageStore.parseCatalog(envelope("wrong.example.com"), origin, key.public) }.isFailure)
    }

    @Test
    fun validatesArchiveHashAndRejectsUnexpectedEntries() {
        val model = "xxxxTFL3test".toByteArray()
        val manifest = JSONObject().put("schema", 1).put("id", "asl-letters").put("version", 1)
            .put("language", "ase").put("kind", "isolated-letter").put("license", "MIT")
            .put("sha256", digest(model)).toString().toByteArray()
        fun archive(modelName: String): ByteArray {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                mapOf("manifest.json" to manifest, modelName to model, "NOTICE.txt" to "MIT".toByteArray()).forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            return output.toByteArray()
        }
        val valid = archive("model.tflite")
        val entry = DownloadableSignPackage("asl-letters", "ASL", "ase", "isolated-letter", 1,
            "MIT", origin.resolve("asl.zip"), valid.size, digest(valid), 85)
        assertEquals("asl-letters", SignPackageStore.validatePackage(valid, entry).manifest.getString("id"))
        assertTrue(runCatching { SignPackageStore.validatePackage(valid, entry.copy(sha256 = "a".repeat(64))) }.isFailure)
        val invalid = archive("../model.tflite")
        assertTrue(runCatching {
            SignPackageStore.validatePackage(invalid, entry.copy(bytes = invalid.size, sha256 = digest(invalid)))
        }.isFailure)
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}

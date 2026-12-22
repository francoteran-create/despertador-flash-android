package com.despertadorflash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class LearnedSound(
    val name: String,
    val samples: List<FloatArray>,
    val vibration: Boolean = defaultSoundVibration(name),
    val flash: Boolean = false,
    val background: List<FloatArray> = emptyList(),
    val embeddingPositive: List<FloatArray> = emptyList(),
    val embeddingNegative: List<FloatArray> = emptyList(),
    val attacks: List<FloatArray> = emptyList(),
    val sensitivity: Int = 0
)

internal fun defaultSoundVibration(label: String): Boolean {
    val normalized = label.lowercase()
    return "timbre" in normalized || ("golp" in normalized && "puerta" in normalized)
}

internal class PersonalSounds(context: Context) {
    private val prefs = context.getSharedPreferences("learned_sound_features_v1", Context.MODE_PRIVATE)
    private var lastSource: Pair<String, String>? = null
    private var cache = emptyList<LearnedSound>()

    fun read(): List<LearnedSound> = synchronized(lock) {
        val source = (prefs.getString("profiles", "{}") ?: "{}") to (prefs.getString("alerts", "{}") ?: "{}")
        if (source == lastSource) return@synchronized cache
        val samples = runCatching { JSONObject(source.first) }.getOrElse { JSONObject() }
        val alerts = runCatching { JSONObject(source.second) }.getOrElse { JSONObject() }
        cache = samples.keys().asSequence().take(limit).mapNotNull { name ->
            val rows = samples.optJSONArray(name) ?: return@mapNotNull null
            val vectors = (0 until minOf(rows.length(), PersonalSoundFeatures.maximumSamples)).mapNotNull { i ->
                val row = rows.optJSONArray(i) ?: return@mapNotNull null
                if (row.length() != PersonalSoundFeatures.dimensions) null else
                    FloatArray(row.length()) { row.optDouble(it).toFloat() }.takeIf(PersonalSoundFeatures::valid)
            }
            val settings = alerts.optJSONObject(name)
            if (vectors.isEmpty()) null else LearnedSound(name, vectors,
                settings?.optBoolean("vibration", defaultSoundVibration(name)) ?: defaultSoundVibration(name),
                settings?.optBoolean("flash") == true,
                readVectors(settings?.optJSONArray("background"), 3, PersonalSoundFeatures.dimensions, PersonalSoundFeatures::valid),
                readVectors(settings?.optJSONArray("embeddingPositive"), PersonalSoundFeatures.maximumSamples, YamnetDualOutput.embeddingDimensions, SoundEmbeddingProfiles::valid),
                readVectors(settings?.optJSONArray("embeddingNegative"), 3, YamnetDualOutput.embeddingDimensions, SoundEmbeddingProfiles::valid),
                readVectors(settings?.optJSONArray("attacks"), PersonalSoundFeatures.maximumSamples, SoundAttackFingerprint.dimensions, SoundAttackFingerprint::valid),
                (settings?.optInt("sensitivity") ?: 0).coerceIn(-1, 1))
        }.toList()
        lastSource = source
        cache
    }

    fun update(change: (List<LearnedSound>) -> List<LearnedSound>?): Boolean = synchronized(lock) {
        val updated = change(read()) ?: return@synchronized false
        val profiles = JSONObject()
        val alerts = JSONObject()
        updated.forEach { profile ->
            profiles.put(profile.name, JSONArray().apply {
                profile.samples.forEach { sample -> put(JSONArray().apply { sample.forEach { put(it.toDouble()) } }) }
            })
            alerts.put(profile.name, JSONObject().put("vibration", profile.vibration).put("flash", profile.flash)
                .put("background", encodeVectors(profile.background.take(3)))
                .put("embeddingPositive", encodeVectors(profile.embeddingPositive.take(PersonalSoundFeatures.maximumSamples)))
                .put("embeddingNegative", encodeVectors(profile.embeddingNegative.takeLast(3)))
                .put("attacks", encodeVectors(profile.attacks.take(PersonalSoundFeatures.maximumSamples)))
                .put("sensitivity", profile.sensitivity))
        }
        prefs.edit().putString("profiles", profiles.toString()).putString("alerts", alerts.toString()).apply()
        true
    }

    private fun encodeVectors(vectors: List<FloatArray>) = JSONArray().apply {
        vectors.forEach { v -> put(JSONArray().apply { v.forEach { put(it.toDouble()) } }) }
    }

    private fun readVectors(rows: JSONArray?, limit: Int, size: Int, valid: (FloatArray) -> Boolean): List<FloatArray> {
        if (rows == null) return emptyList()
        return (0 until minOf(rows.length(), limit)).mapNotNull { i ->
            val row = rows.optJSONArray(i) ?: return@mapNotNull null
            if (row.length() != size) return@mapNotNull null
            FloatArray(size) { row.optDouble(it).toFloat() }.takeIf(valid)
        }
    }

    companion object {
        const val limit = 15
        private val lock = Any()
    }
}

internal data class PersonalSoundHit(val sound: LearnedSound, val score: Int, val confirmed: Boolean = true)

internal class PersonalSoundLive(context: Context) {
    private val profiles = PersonalSounds(context)
    private val observations = ArrayDeque<Pair<Long, PersonalSoundHit>>()
    private val spectra = ArrayDeque<Pair<Long, FloatArray>>()
    private val lastAlert = mutableMapOf<String, Long>()
    private var previous: String? = null
    private var previousPcm = FloatArray(PersonalSoundWindow.blockSize)
    private val attacks = ArrayDeque<Pair<Long, FloatArray>>()
    private val transients = ArrayDeque<Long>()
    private var previousEmbedding: Pair<Long, String>? = null

    @Volatile var diagnostic = "Esperando características acústicas."
        private set

    @Synchronized fun observe(pcm: FloatArray, timestamp: Long) {
        while (observations.firstOrNull()?.let { timestamp - it.first > 3500 } == true) observations.removeFirst()
        while (spectra.firstOrNull()?.let { timestamp - it.first > 3500 } == true) spectra.removeFirst()
        while (transients.firstOrNull()?.let { timestamp - it > 3500 } == true) transients.removeFirst()
        while (attacks.firstOrNull()?.let { timestamp - it.first > 3500 } == true) attacks.removeFirst()
        val peak = SoundPeak.offsetMs(pcm)
        if (peak >= 0) transients.addLast(timestamp + peak)
        val learned = profiles.read()
        if (learned.isEmpty()) { previous = null; return }
        if (learned.any { it.attacks.isNotEmpty() }) {
            val attack = SoundAttackFingerprint.extract(PersonalSoundWindow.waveform(previousPcm, pcm))
            if (attack != null) attacks.addLast(timestamp to attack)
            pcm.copyInto(previousPcm)
        }
        val match = PersonalSoundFeatures.extract(pcm)?.let { sample ->
            spectra.addLast(timestamp to sample)
            val eligible = learned.filterNot { GuidedSoundPolicy.isBackground(sample, it.background) }
            PersonalSoundFeatures.rank(sample, eligible.associate { it.name to it.samples },
                eligible.associate { it.name to it.sensitivity })
        }
        if (match != null && (previous == match.first || match.second >= .985)) {
            val profile = learned.first { it.name == match.first }
            observations.addLast(timestamp to PersonalSoundHit(profile, (match.second * 100).toInt()))
        }
        previous = match?.first
    }

    @Synchronized fun forWindow(timestamp: Long, embedding: FloatArray?): PersonalSoundHit? {
        if (timestamp < 0) return null
        val legacy = observations.lastOrNull { it.first in timestamp..(timestamp + 975) }?.second
        val inWindow = spectra.filter { (at, _) -> at < timestamp + 975 && at + 500 > timestamp }.map { it.second }
        val learned = profiles.read()
        val match = embedding?.let { SoundEmbeddingProfiles.match(it, inWindow, learned) }
        val previousMatch = previousEmbedding
        previousEmbedding = match?.let { timestamp to it.sound.name }
        val temporal = legacy?.let { hit ->
            attacks.asSequence().filter { (at, _) -> at < timestamp + 975 && at + 500 > timestamp }
                .flatMap { (_, value) -> hit.sound.attacks.asSequence().map { SoundAttackFingerprint.similarity(value, it) } }
                .maxOrNull()
        }
        val agreement = match != null && (previousMatch?.second == match.sound.name &&
            timestamp - previousMatch.first in 300L..1000L)
        val sameProfile = match != null && match.sound.name == legacy?.sound?.name
        val onset = hasTransient(timestamp)
        diagnostic = "Espectro: ${inWindow.size} bloque(s) · YAMNet: " +
            (if (embedding == null) "sin embedding" else match?.let { "${it.score}%" } ?: "sin coincidencia") +
            " · Transitorio: ${if (onset) "sí" else "no"} · Huella: " +
            (temporal?.let { "${(it * 100).toInt()}%" } ?: "sin comparación")
        if (match != null && (agreement || (onset && match.score >= 90 - match.sound.sensitivity * 2) ||
                (sameProfile && temporal != null && temporal >= .92))) return match
        if (embedding == null || legacy?.sound?.embeddingPositive?.isEmpty() == true) return legacy
        // An acoustic-only fallback is shown as a hypothesis whenever the neural path is available.
        return (match ?: legacy?.takeIf { temporal != null && temporal >= .92 })?.copy(confirmed = false)
    }

    @Synchronized fun hasTransient(timestamp: Long): Boolean =
        transients.any { SoundPeak.inside(timestamp, it) }

    @Synchronized fun resetEvidence() {
        transients.clear()
        observations.clear()
        spectra.clear()
        attacks.clear()
        previousPcm.fill(0f)
        previous = null
        previousEmbedding = null
    }

    @Synchronized fun allowAlert(hit: PersonalSoundHit, now: Long): Boolean {
        if (!hit.confirmed) return false
        val name = hit.sound.name
        if ((lastAlert[name] ?: Long.MIN_VALUE / 2) + 3500 > now) return false
        lastAlert[name] = now
        return true
    }
}

package com.despertadorflash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class LearnedSound(val name: String, val samples: List<FloatArray>, val vibration: Boolean = false, val flash: Boolean = false, val background: List<FloatArray> = emptyList())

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
            if (vectors.isEmpty()) null else LearnedSound(name, vectors,
                alerts.optJSONObject(name)?.optBoolean("vibration") == true,
                alerts.optJSONObject(name)?.optBoolean("flash") == true,
                decodeBackground(alerts.optJSONObject(name)))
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
                .put("background", JSONArray().apply {
                    profile.background.forEach { v -> put(JSONArray().apply { v.forEach { put(it.toDouble()) } }) }
                }))
        }
        prefs.edit().putString("profiles", profiles.toString()).putString("alerts", alerts.toString()).apply()
        true
    }

    private fun decodeBackground(profile: JSONObject?): List<FloatArray> {
        val rows = profile?.optJSONArray("background") ?: return emptyList()
        return (0 until minOf(rows.length(), 3)).mapNotNull { i ->
            val row = rows.optJSONArray(i) ?: return@mapNotNull null
            if (row.length() != PersonalSoundFeatures.dimensions) return@mapNotNull null
            FloatArray(row.length()) { row.optDouble(it).toFloat() }.takeIf(PersonalSoundFeatures::valid)
        }
    }

    companion object {
        const val limit = 15
        private val lock = Any()
    }
}

internal data class PersonalSoundHit(val sound: LearnedSound, val score: Int)

internal class PersonalSoundLive(context: Context) {
    private val profiles = PersonalSounds(context)
    private val observations = ArrayDeque<Pair<Long, PersonalSoundHit>>()
    private val lastAlert = mutableMapOf<String, Long>()
    private var previous: String? = null

    @Synchronized fun observe(pcm: FloatArray, timestamp: Long) {
        while (observations.firstOrNull()?.let { timestamp - it.first > 3500 } == true) observations.removeFirst()
        val learned = profiles.read()
        if (learned.isEmpty()) { previous = null; return }
        val match = PersonalSoundFeatures.extract(pcm)?.let { sample ->
            PersonalSoundFeatures.rank(sample, learned.filterNot { GuidedSoundPolicy.isBackground(sample, it.background) }
                .associate { it.name to it.samples })
        }
        if (match != null && (previous == match.first || match.second >= .985)) {
            val profile = learned.first { it.name == match.first }
            observations.addLast(timestamp to PersonalSoundHit(profile, (match.second * 100).toInt()))
        }
        previous = match?.first
    }

    @Synchronized fun forWindow(timestamp: Long): PersonalSoundHit? {
        if (timestamp < 0) return null
        return observations.lastOrNull { it.first in timestamp..(timestamp + 975) }?.second
    }

    @Synchronized fun allowAlert(hit: PersonalSoundHit, now: Long): Boolean {
        val name = hit.sound.name
        if ((lastAlert[name] ?: Long.MIN_VALUE / 2) + 3500 > now) return false
        lastAlert[name] = now
        return true
    }
}

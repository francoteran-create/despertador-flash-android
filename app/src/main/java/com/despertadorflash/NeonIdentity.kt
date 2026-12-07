package com.despertadorflash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import java.security.MessageDigest

internal enum class NeonGender(val label: String) {
    MAN("SOY HOMBRE"), WOMAN("SOY MUJER"), PRIVATE("PREFIERO NO DECIRLO")
}

internal data class NeonPortrait(
    val id: String, val label: String, val gender: NeonGender, val asset: String,
    val legacyIdHash: String? = null
)

internal data class NeonCatalog(val logo: String, val portraits: List<NeonPortrait>) {
    init {
        require(portraits.size == 32 && portraits.map { it.id }.distinct().size == 32)
        require(portraits.map { it.asset }.distinct().size == 32)
        require(portraits.none { it.gender == NeonGender.PRIVATE })
        require(portraits.map { it.gender }.toSet().size == 2)
        val legacyIds = portraits.mapNotNull { it.legacyIdHash }
        require(legacyIds.distinct().size == legacyIds.size)
    }

    fun forGender(gender: NeonGender): List<NeonPortrait> =
        if (gender == NeonGender.PRIVATE) portraits else portraits.filter { it.gender == gender }

    fun portraitFor(savedId: String): NeonPortrait? {
        portraits.firstOrNull { it.id == savedId }?.let { return it }
        val hash = MessageDigest.getInstance("SHA-256").digest(savedId.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        return portraits.firstOrNull { it.legacyIdHash == hash }
    }
}

internal data class NeonDraft(val gender: NeonGender? = null, val name: String = "", val avatar: String? = null) {
    fun canContinue(): Boolean = gender != null && name.trim().length in 1..100

    fun selectGender(value: NeonGender): NeonDraft =
        if (gender == value) this else copy(gender = value, avatar = null)

    fun validFor(catalog: NeonCatalog): Boolean =
        canContinue() && catalog.forGender(requireNotNull(gender)).any { it.id == avatar }
}

internal fun preferredDisplayName(explicit: String?, nickname: String?, name: String?): String =
    listOf(explicit, nickname, name).firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

internal object NeonIdentity {
    private var loaded = false
    private var cached: NeonCatalog? = null

    @Synchronized
    fun catalog(context: Context): NeonCatalog? {
        if (loaded) return cached
        loaded = true
        cached = runCatching {
            val files = context.assets.list("neon/avatares").orEmpty().toSet()
            val logo = context.getString(R.string.brand_logo_asset)
            context.assets.open("neon/$logo").close()
            val entries = context.assets.open("neon/" + context.getString(R.string.brand_art_catalog)).bufferedReader().use { JSONArray(it.readText()) }
            NeonCatalog(logo, (0 until entries.length()).map { index ->
                val entry = entries.getJSONObject(index)
                val asset = entry.getString("archivo")
                require(asset.startsWith("avatares/") && asset.substringAfter('/') in files)
                NeonPortrait(
                    entry.getString("id"),
                    entry.getString("nombre").also { require(it.isNotBlank()) },
                    when (entry.getString("genero")) {
                        "hombre" -> NeonGender.MAN
                        "mujer" -> NeonGender.WOMAN
                        else -> error("Género de catálogo desconocido")
                    },
                    asset,
                    entry.getString("legacy_id_sha256").also { require(it.matches(Regex("[a-f0-9]{64}"))) }
                )
            })
        }.getOrNull()
        return cached
    }

    @JvmStatic
    fun shouldWelcome(context: Context): Boolean =
        catalog(context) != null && !preferences(context).getBoolean("neon_welcome_complete", false)

    @JvmStatic
    fun menuPortrait(context: Context, pixels: Int): Bitmap? {
        return savedPortrait(context)?.let { bitmap(context, it.asset, pixels) }
    }

    private fun savedPortrait(context: Context): NeonPortrait? {
        val prefs = preferences(context)
        val savedId = prefs.getString("neon_avatar", null) ?: return null
        val portrait = catalog(context)?.portraitFor(savedId) ?: return null
        if (savedId != portrait.id) prefs.edit().putString("neon_avatar", portrait.id).apply()
        return portrait
    }

    @JvmStatic
    fun displayName(context: Context): String = preferences(context).let {
        preferredDisplayName(it.getString("display_name", null), it.getString("nickname", null), it.getString("name", null))
    }

    fun savedDraft(context: Context): NeonDraft {
        val prefs = preferences(context)
        val avatar = savedPortrait(context)?.id ?: prefs.getString("neon_avatar", null)
        return NeonDraft(
            NeonGender.entries.firstOrNull { it.name == prefs.getString("neon_gender", null) }
                ?: if (avatar != null) NeonGender.PRIVATE else null,
            displayName(context),
            avatar
        )
    }

    fun save(context: Context, draft: NeonDraft) {
        val prefs = preferences(context)
        val editor = prefs.edit()
        if (prefs.getString("name", "").isNullOrBlank()) editor.putString("name", draft.name.trim())
        editor.putString("display_name", draft.name.trim())
            .putString("neon_gender", draft.gender?.takeUnless { it == NeonGender.PRIVATE }?.name)
            .putString("neon_avatar", draft.avatar)
            .remove("neon_legacy_portrait")
            .putBoolean("neon_welcome_complete", true)
            .apply()
    }

    fun preferences(context: Context) = context.getSharedPreferences("aurora_profile", Context.MODE_PRIVATE)

    fun bitmap(context: Context, asset: String, pixels: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open("neon/$asset").use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= pixels.coerceAtLeast(1)) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.assets.open("neon/$asset").use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()
}

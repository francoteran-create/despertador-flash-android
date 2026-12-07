package com.despertadorflash

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract.Contacts as ContactTable
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONObject

internal class GesturePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("gesture_control_v1", Context.MODE_PRIVATE)

    var holdMs: Int
        get() = prefs.getInt("holdMs", 650).coerceIn(350, 1200)
        set(value) { prefs.edit().putInt("holdMs", value.coerceIn(350, 1200)).apply() }

    var sensitivity: Int
        get() = prefs.getInt("sensitivity", 1).coerceIn(0, 2)
        set(value) { prefs.edit().putInt("sensitivity", value.coerceIn(0, 2)).apply() }

    var backCamera: Boolean
        get() = prefs.getBoolean("backCamera", false)
        set(value) { prefs.edit().putBoolean("backCamera", value).apply() }

    var vibration: Boolean
        get() = prefs.getBoolean("vibration", true)
        set(value) { prefs.edit().putBoolean("vibration", value).apply() }

    fun remove(gesture: GestureCommand): Boolean =
        prefs.edit().remove(gesture.preferenceKey).commit()

    fun binding(gesture: GestureCommand): GestureBinding = runCatching {
        val data = JSONObject(prefs.getString(gesture.preferenceKey, "{}") ?: "{}")
        val action = GestureAction.entries.firstOrNull { it.name == data.optString("action") } ?: GestureAction.NONE
        val target = data.optString("package").takeIf { it.isNotEmpty() }
        val label = data.optString("label").takeIf { it.isNotEmpty() }
        GestureBinding(action, action != GestureAction.NONE && data.optBoolean("enabled"), target, label)
    }.getOrDefault(GestureBinding())

    fun save(gesture: GestureCommand, binding: GestureBinding) {
        val data = JSONObject()
            .put("action", binding.action.name)
            .put("enabled", binding.enabled)
            .put("package", binding.appPackage.orEmpty())
            .put("label", binding.appLabel.orEmpty())
        prefs.edit().putString(gesture.preferenceKey, data.toString()).apply()
    }
}

internal class GestureActions(private val activity: Activity) {
    data class LauncherApp(val packageName: String, val label: String)
    data class Favorite(val name: String, val lookupUri: Uri)
    data class Outcome(val succeeded: Boolean, val message: String)

    fun apps(): List<LauncherApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return activity.packageManager.queryIntentActivities(launcher, 0).map { match ->
            LauncherApp(match.activityInfo.packageName, match.loadLabel(activity.packageManager).toString())
        }.filter { it.packageName != activity.packageName }
            .distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun favorites(): List<Favorite> {
        val fields = arrayOf(ContactTable._ID, ContactTable.LOOKUP_KEY, ContactTable.DISPLAY_NAME_PRIMARY)
        return activity.contentResolver.query(ContactTable.CONTENT_URI, fields, "${ContactTable.STARRED}=?",
            arrayOf("1"), "${ContactTable.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC")?.use { cursor ->
            buildList {
                while (cursor.moveToNext() && size < 500) {
                    val name = cursor.getString(2).orEmpty().ifBlank { "Contacto sin nombre" }
                    val uri = ContactTable.getLookupUri(cursor.getLong(0), cursor.getString(1)) ?: continue
                    add(Favorite(name, uri))
                }
            }
        }.orEmpty()
    }

    fun route(binding: GestureBinding): Intent? = when (binding.action) {
        GestureAction.APP -> binding.appPackage?.let(activity.packageManager::getLaunchIntentForPackage)
        GestureAction.WHATSAPP -> sequenceOf("com.whatsapp", "com.whatsapp.w4b")
            .mapNotNull(activity.packageManager::getLaunchIntentForPackage).firstOrNull()
        GestureAction.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        GestureAction.GALLERY -> Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        GestureAction.SOUND -> Intent(activity, SenseActivity::class.java)
            .putExtra(SenseActivity.EXTRA_MODE, SenseActivity.MODE_SOUND)
            .putExtra(SenseActivity.EXTRA_START_FROM_GESTURE, true)
        GestureAction.SPEECH -> Intent(activity, SenseActivity::class.java)
            .putExtra(SenseActivity.EXTRA_MODE, SenseActivity.MODE_SPEECH)
        GestureAction.COUNTER -> Intent(activity, AuroraCounterActivity::class.java)
        GestureAction.ASSISTANT -> Intent(activity, AuroraAssistantActivity::class.java)
        else -> null
    }

    fun launch(intent: Intent?, name: String): Outcome {
        if (intent == null) return Outcome(false, "La aplicación elegida no está disponible.")
        return try {
            activity.startActivity(intent)
            Outcome(true, name)
        } catch (_: RuntimeException) { Outcome(false, "Android no encontró una aplicación compatible o no pudo abrirla.") }
    }

    fun media(action: GestureAction): Outcome {
        val audio = activity.getSystemService(AudioManager::class.java)
            ?: return Outcome(false, "El volumen multimedia no está disponible.")
        if (audio.isVolumeFixed) return Outcome(false, "Android mantiene fijo el volumen multimedia.")
        val direction = when (action) {
            GestureAction.VOLUME_UP -> AudioManager.ADJUST_RAISE
            GestureAction.VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            GestureAction.VOLUME_MUTE -> AudioManager.ADJUST_MUTE
            GestureAction.VOLUME_UNMUTE -> AudioManager.ADJUST_UNMUTE
            else -> return Outcome(false, "No se pudo identificar la acción de volumen.")
        }
        return try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val message = if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) "Multimedia silenciada"
                else "Volumen multimedia $current de $maximum"
            Outcome(true, message)
        } catch (_: RuntimeException) { Outcome(false, "Android no permitió cambiar el volumen multimedia.") }
    }

    fun brightness(increase: Boolean): Outcome {
        if (!Settings.System.canWrite(activity)) return Outcome(false, "Autorizá el cambio de brillo desde Configuración de gestos.")
        val resolver = activity.contentResolver
        return try {
            val mode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                return Outcome(false, "El brillo es adaptable. Elegí brillo manual en Ajustes de Android.")
            }
            val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            val next = (current + if (increase) 25 else -25).coerceIn(12, 255)
            if (Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)) {
                Outcome(true, "Brillo del sistema ${next * 100 / 255}%")
            } else Outcome(false, "Android no guardó el cambio de brillo.")
        } catch (_: RuntimeException) { Outcome(false, "Android no permitió cambiar el brillo.") }
    }
}

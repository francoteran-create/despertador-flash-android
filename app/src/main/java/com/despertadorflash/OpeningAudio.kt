package com.despertadorflash

import android.app.Activity
import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/** One foreground playback session for the entry, welcome, home and arcade. */
internal object OpeningAudio : DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {
    private const val preferenceKey = "opening_audio_enabled"
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private class Session(val app: Application, val player: MediaPlayer, val audio: AudioManager) {
        var prepared = false
        var logoVisible = false
        var abandonFocus: (() -> Unit)? = null
    }

    private var session: Session? = null

    private fun preferences(context: Context) =
        context.getSharedPreferences(MainActivity.PREF, Context.MODE_PRIVATE)

    @JvmStatic
    fun isAvailable(context: Context): Boolean =
        runCatching { context.assets.openFd("private/opening.mp3").use { it.length > 0 } }.getOrDefault(false)

    @JvmStatic
    fun isEnabled(context: Context): Boolean = preferences(context).getBoolean(preferenceKey, true)

    @JvmStatic
    @MainThread
    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(preferenceKey, enabled).apply()
        if (!enabled) stop()
    }

    @MainThread
    fun prepare(context: Context) {
        if (session != null || !isAvailable(context) || !isEnabled(context) || AlarmEffectsService.activeId >= 0) return
        val app = context.applicationContext as Application
        val audio = app.getSystemService(AudioManager::class.java) ?: return

        try {
            val player = MediaPlayer()
            val current = Session(app, player, audio)
            session = current
            player.setAudioAttributes(attributes)
            player.setOnPreparedListener {
                current.prepared = true
                startWhenReady(current)
            }
            player.setOnCompletionListener { if (session === current) stop() }
            player.setOnErrorListener { _, _, _ ->
                if (session === current) stop()
                true
            }
            app.assets.openFd("private/opening.mp3").use { source ->
                player.setDataSource(source.fileDescriptor, source.startOffset, source.length)
            }
            app.registerActivityLifecycleCallbacks(this)
            ProcessLifecycleOwner.get().lifecycle.addObserver(this)
            player.prepareAsync()
        } catch (error: Exception) {
            stop()
            Log.w("Aurora", "No se pudo preparar el audio de apertura", error)
        }
    }

    @MainThread
    fun onLogoVisible() {
        val current = session ?: return
        current.logoVisible = true
        startWhenReady(current)
    }

    override fun onResume(owner: LifecycleOwner) {
        session?.let(::startWhenReady)
    }

    override fun onPause(owner: LifecycleOwner) {
        stop()
    }

    private fun onScreenEntered(activity: Activity) {
        when (activity) {
            is AuroraEntryActivity, is NeonWelcomeActivity, is MainActivity, is NeonGamesActivity -> Unit
            else -> stop()
        }
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) = onScreenEntered(activity)
    override fun onActivityResumed(activity: Activity) = onScreenEntered(activity)
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private fun startWhenReady(current: Session) {
        if (session !== current || !current.prepared || !current.logoVisible || current.abandonFocus != null ||
            !ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        try {
            val recording = runCatching { current.audio.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false)
            if (AlarmEffectsService.activeId >= 0 || recording) {
                stop()
                return
            }
            current.abandonFocus = requestFocus(current)
            if (current.abandonFocus == null) stop()
            else current.player.start()
        } catch (error: RuntimeException) {
            stop()
            Log.w("Aurora", "No se pudo iniciar el audio de apertura", error)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestFocus(current: Session): (() -> Unit)? {
        val callback = AudioManager.OnAudioFocusChangeListener { change ->
            if (change < 0 && session === current) stop()
        }
        val audio = current.audio
        if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(callback, Handler(Looper.getMainLooper()))
                .build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
            return { audio.abandonAudioFocusRequest(request) }
        }
        if (audio.requestAudioFocus(callback, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
        return { audio.abandonAudioFocus(callback) }
    }

    @JvmStatic
    @MainThread
    fun stop() {
        val current = session ?: return
        session = null
        current.app.unregisterActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.removeObserver(this)
        runCatching { current.player.release() }
        runCatching { current.abandonFocus?.invoke() }
    }
}

package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Voluntary recognition while the home menu is visible and has focus. */
internal class HomeGestureControl(
    private val activity: ComponentActivity,
    private val shortcut: View,
    private val panel: LinearLayout,
    private val status: TextView,
    private val criticalAlert: () -> Boolean
) {
    companion object {
        const val CAMERA_PERMISSION = 154
    }

    private val preferences = GesturePreferences(activity)
    private val actions = GestureActions(activity)
    private var camera: GestureCamera? = null
    private var preview: PreviewView? = null
    private var loading: Job? = null
    private var watch: Job? = null
    private var generation = 0
    private var closingCamera = false
    private var actionPending = false
    private var requestedPermission = false
    private var permissionReady = false
    private var ownsSecureFlag = false
    private val power = activity.getSystemService(PowerManager::class.java)

    private fun tooHot(): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_SEVERE

    fun toggle() {
        if (camera != null || loading != null || actionPending || requestedPermission || permissionReady) {
            cancel("Control gestual cancelado.")
            return
        }
        if (closingCamera) {
            tell("Android está liberando la cámara.")
            return
        }
        if (criticalAlert()) {
            tell("La alerta activa tiene prioridad.")
            return
        }
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else {
            requestedPermission = true
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION)
        }
    }

    fun permissionResult(granted: Boolean) {
        if (!requestedPermission) return
        requestedPermission = false
        if (granted) {
            permissionReady = true
            foreground()
        } else tell("Autorizá Cámara en Ajustes de Android para usar el acceso rápido.")
    }

    fun foreground() {
        if (!permissionReady || !canRun()) return
        permissionReady = false
        start()
    }

    fun background() {
        if (!requestedPermission && !permissionReady) cancel()
    }

    fun cancel(message: String? = null) {
        generation++
        requestedPermission = false
        permissionReady = false
        actionPending = false
        val wasActive = camera != null || loading != null
        close()
        if (message != null || wasActive) tell(message ?: "Cámara apagada.")
    }

    private fun canRun(): Boolean =
        activity.hasWindowFocus() && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            panel.isAttachedToWindow && !criticalAlert()

    private fun start(confirmation: GestureConfirmation? = null) {
        if (!canRun()) return
        if (tooHot()) {
            cancel("Cámara apagada · Temperatura alta.")
            return
        }
        val ticket = ++generation
        tell("Preparando control gestual…")
        shortcut.contentDescription = "Control gestual continuo · Desactivar"
        shortcut.isSelected = true
        loading = activity.lifecycleScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching { PersonalGestureProfiles(PrivateSignDictionary(activity, "personal_gestures.dat")).load() }
            }
            if (generation != ticket) return@launch
            loading = null
            if (!canRun()) {
                cancel("Cámara apagada.")
                return@launch
            }
            val examples = stored.getOrDefault(emptyMap())
            val bindings = (HandCommand.entries + examples.keys.map(::PersonalHandCommand))
                .associateWith(preferences::binding).filterValues { it.enabled }
            if (bindings.isEmpty()) {
                cancel(if (stored.isFailure) "No se pudieron leer los gestos personales. Revisá Control gestual."
                    else "Habilitá un gesto y asignale una acción en Control gestual.")
                return@launch
            }
            val enabledExamples = examples.filterKeys { PersonalHandCommand(it) in bindings }
            val matcher = enabledExamples.takeIf { it.isNotEmpty() }?.let { PersonalSignPackage().apply { restore(it) } }
            val confirm = confirmation ?: GestureConfirmation(preferences.holdMs.toLong())
            if (bindings.values.any { it.action.usesTorch }) GestureTorch.prepare(activity)
            ownsSecureFlag = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            val view = PreviewView(activity).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            preview = view
            val height = (120 * activity.resources.displayMetrics.density + .5f).toInt()
            panel.addView(view, LinearLayout.LayoutParams(-1, height))
            tell("Abriendo cámara…")
            var lastFrame = SystemClock.elapsedRealtime()
            var lastOutcome: String? = null
            camera = GestureCamera(activity, preferences.backCamera, gestureConfidence(preferences.sensitivity),
                matcher, false, { frame ->
                    if (camera == null || generation != ticket || !canRun()) return@GestureCamera
                    lastFrame = SystemClock.elapsedRealtime()
                    if (lastFrame - frame.at > 450L) return@GestureCamera
                    val selection = selectGesture(frame.gesture, frame.personal, bindings, false)
                    val command = selection.command
                    val name = when (command) {
                        is HandCommand -> activity.getString(command.title)
                        is PersonalHandCommand -> command.name
                        null -> null
                    }
                    val result = confirm.update(command, frame.hands, frame.at)
                    val verified = result.confirmed
                    if (verified != null && name != null) {
                        val binding = bindings.getValue(verified)
                        if (binding.action in localActions) {
                            val outcome = actions.execute(binding, ::openFavorites)
                            lastOutcome = "$name · ${outcome.message}"
                            if (outcome.succeeded && preferences.vibration) vibrateGestureConfirmation(activity)
                        } else {
                            complete(ticket, name, binding, confirm)
                            return@GestureCamera
                        }
                    }
                    tell(when {
                        result.lowerHand -> "Cámara activa · ${lastOutcome?.let { "$it · " }.orEmpty()}Bajá la mano"
                        selection.ambiguous -> "Cámara activa · Dos gestos coinciden"
                        name != null -> "Cámara activa · $name"
                        frame.hands > 1 -> "Cámara activa · Mostrá una sola mano"
                        else -> "Cámara activa · Mostrá un gesto habilitado"
                    })
                }, { error -> if (generation == ticket) cancel(error) })
            camera?.renderHandTracks = false
            camera?.minimumFrameIntervalMs = if (power?.isPowerSaveMode == true) 185L else 125L
            camera?.attach(view)
            watch = activity.lifecycleScope.launch {
                while (camera != null && generation == ticket) {
                    delay(500)
                    if (criticalAlert()) cancel("Control gestual detenido por la alerta activa.")
                    else if (tooHot()) cancel("Cámara apagada · Temperatura alta.")
                    else if (SystemClock.elapsedRealtime() - lastFrame > 8000L) cancel("La cámara no entregó cuadros. Volvé a intentar.")
                }
            }
        }
    }

    private val localActions = setOf(
        GestureAction.VOLUME_UP, GestureAction.VOLUME_DOWN, GestureAction.VOLUME_MUTE,
        GestureAction.VOLUME_UNMUTE, GestureAction.BRIGHT_UP, GestureAction.BRIGHT_DOWN
    )

    private fun openFavorites(): GestureActions.Outcome {
        val intent = Intent(activity, GestureControlActivity::class.java)
            .putExtra(GestureControlActivity.EXTRA_FAVORITES, true)
        return actions.launch(intent, "Contactos favoritos")
    }

    private fun complete(ticket: Int, name: String, binding: GestureBinding, confirm: GestureConfirmation) {
        actionPending = true
        tell("$name · Cerrando cámara…")
        close { released ->
            if (generation != ticket || !canRun()) return@close
            if (!released) {
                cancel("$name · Android todavía estaba cerrando la cámara. Volvé a intentar.")
                return@close
            }
            actionPending = false
            val outcome = actions.execute(binding, ::openFavorites)
            if (outcome.succeeded && preferences.vibration) vibrateGestureConfirmation(activity)
            if (binding.action.usesTorch || !outcome.succeeded) {
                start(confirm)
            } else {
                cancel("$name · ${outcome.message} · Cámara apagada")
            }
        }
    }

    private fun close(released: ((Boolean) -> Unit)? = null) {
        loading?.cancel()
        loading = null
        watch?.cancel()
        watch = null
        val current = camera
        camera = null
        preview?.let(panel::removeView)
        preview = null
        if (!actionPending) {
            shortcut.contentDescription = "Control gestual continuo · Activar"
            shortcut.isSelected = false
        }
        if (current != null) {
            closingCamera = true
            current.close { closed ->
                closingCamera = false
                if (ownsSecureFlag) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                ownsSecureFlag = false
                released?.invoke(closed)
            }
        }
    }

    private fun tell(message: String) {
        panel.visibility = View.VISIBLE
        if (status.text != message) status.text = message
    }
}

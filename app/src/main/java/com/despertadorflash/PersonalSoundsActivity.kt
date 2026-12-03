package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PersonalSoundsActivity : ComponentActivity() {
    private val store by lazy { PersonalSounds(this) }
    private var profiles by mutableStateOf(emptyList<LearnedSound>())
    private var name by mutableStateOf("")
    private var selected by mutableStateOf<String?>(null)
    private var sample by mutableStateOf<FloatArray?>(null)
    private var busy by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var remove by mutableStateOf<String?>(null)
    @Volatile private var capturing = false
    @Volatile private var recorder: AudioRecord? = null
    private var practice = false

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startCapture() else status = "Autorizá el micrófono para grabar o practicar."
    }
    private val camera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) status = "La linterna requiere permiso de cámara."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profiles = store.read()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan)) {
                Surface(Modifier.fillMaxSize()) { Screen() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        profiles = store.read()
    }

    override fun onPause() {
        if (busy && capturing) stopCapture()
        super.onPause()
    }

    private fun stopCapture() {
        capturing = false
    }

    override fun onDestroy() {
        stopCapture()
        runCatching { recorder?.stop() }
        super.onDestroy()
    }

    private fun requestCapture(test: Boolean) {
        if (busy) return
        practice = test
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startCapture()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startCapture() {
        if (busy || isFinishing) return
        val target = selected
        val testing = practice
        if (!testing) sample = null
        busy = true
        capturing = true
        status = if (testing) "Hacé el sonido para practicar." else "Grabando características. Hacé el sonido."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    SoundRecordingRoute.open(this@PersonalSoundsActivity, SoundRecordingRoute.Source.VOICE_RECOGNITION,
                        false, null, SoundRecordingRoute.Effect.DEFAULT, SoundRecordingRoute.Effect.DEFAULT).use { route ->
                        val input = route.recorder()
                        recorder = input
                        try {
                            val capture = SoundPcmCapture(input)
                            if (!capturing) return@use null
                            input.startRecording()
                            check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                            var strongest = 0.0
                            var candidate: FloatArray? = null
                            for (block in 0 until 16) {
                                if (!capturing || capture.read(input) <= 0) break
                                val pcm = capture.pcm()
                                val level = SoundLabLevel.measure(pcm)
                                if (level.rms > strongest && level.usable) {
                                    PersonalSoundFeatures.extract(pcm)?.let { vector ->
                                        strongest = level.rms
                                        candidate = vector
                                    }
                                }
                            }
                            candidate
                        } finally { recorder = null }
                    }
                }
            }
            capturing = false
            busy = false
            val captured = result.getOrNull()
            if (captured == null) {
                status = if (result.isFailure) "No se pudo usar el micrófono. Revisá los permisos e intentá de nuevo."
                         else "No hubo una muestra válida. Acercá el sonido e intentá de nuevo."
            } else if (testing) {
                val hit = PersonalSoundFeatures.match(captured, store.read().associate { it.name to it.samples })
                status = when (hit) {
                    target -> "Coincidió con «$target»."
                    null -> "Sin coincidencia confiable."
                    else -> "Coincidió con «$hit»."
                }
            } else {
                sample = captured
                status = "Muestra lista. Escribí un nombre y tocá Guardar."
            }
        }
    }

    private fun edit(change: (List<LearnedSound>) -> List<LearnedSound>?) {
        if (store.update(change)) {
            profiles = store.read()
            status = "Cambios guardados en este teléfono."
        } else status = "Revisá el nombre o el límite de sonidos."
    }

    private fun save() {
        val clean = name.trim()
        val current = selected
        val captured = sample
        if (clean.isEmpty() || (current == null && captured == null)) return
        if (store.update { old ->
            if (old.any { it.name.equals(clean, ignoreCase = true) && it.name != current }) return@update null
            val existing = old.firstOrNull { it.name == current }
            if (existing == null && (old.size >= PersonalSounds.limit || captured == null)) return@update null
            val samples = (existing?.samples.orEmpty() + listOfNotNull(captured)).takeLast(PersonalSoundFeatures.maximumSamples)
            val next = existing?.copy(name = clean, samples = samples) ?: LearnedSound(clean, samples)
            if (existing == null) old + next else old.map { if (it.name == current) next else it }
        }) {
            profiles = store.read()
            selected = clean
            sample = null
            status = "«$clean» guardado."
        } else status = "Ese nombre ya existe o se alcanzó el límite de sonidos."
    }

    @Composable private fun Screen() {
        val current = profiles.firstOrNull { it.name == selected }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
            NeonHeader("Mis sonidos", ::finish)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Solo se guardan características acústicas en este teléfono.")
                OutlinedButton(onClick = { startActivity(Intent(this@PersonalSoundsActivity, GuidedSoundActivity::class.java)) },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("ENTRENAMIENTO GUIADO") }
                Button(onClick = { if (busy) stopCapture() else requestCapture(false) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "DETENER" else "GRABAR SONIDO")
                }
                OutlinedTextField(name, { name = it.take(60) }, enabled = !busy, singleLine = true,
                    label = { Text("Nombre del sonido") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = ::save, enabled = !busy && name.isNotBlank() && (sample != null || current?.name != name.trim() && current != null),
                    modifier = Modifier.fillMaxWidth()) { Text("GUARDAR") }
                if (status.isNotBlank()) Text(status)
                if (current != null) {
                    Text("${current.samples.size} muestra(s). Grabá otra desde una distancia distinta para ampliar los ejemplos.")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Vibración")
                        Switch(current.vibration, enabled = !busy, onCheckedChange = { enabled ->
                            edit { old -> old.map { if (it.name == current.name) it.copy(vibration = enabled) else it } }
                        })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Linterna")
                        Switch(current.flash, enabled = !busy, onCheckedChange = { enabled ->
                            edit { old -> old.map { if (it.name == current.name) it.copy(flash = enabled) else it } }
                            if (enabled && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                                camera.launch(Manifest.permission.CAMERA)
                        })
                    }
                    OutlinedButton(onClick = {
                        startActivity(Intent(this@PersonalSoundsActivity, GuidedSoundActivity::class.java)
                            .putExtra(GuidedSoundActivity.EXTRA_PROFILE, current.name))
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("MEJORAR ESTE SONIDO")
                    }
                    TextButton(onClick = { requestCapture(true) }, enabled = !busy) { Text("Practicar") }
                    TextButton(onClick = { remove = current.name }, enabled = !busy) { Text("Eliminar sonido") }
                }
                Text("Sonidos guardados", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { selected = null; name = ""; sample = null; status = "" }, enabled = !busy) {
                    Text("Nuevo sonido")
                }
                profiles.forEach { profile ->
                    OutlinedButton(onClick = { selected = profile.name; name = profile.name; sample = null; status = "" },
                        enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(profile.name) }
                }
            }
            SoundApproximationNotice(Modifier.padding(vertical = 8.dp))
        }
        remove?.let { label ->
            AlertDialog(onDismissRequest = { remove = null }, title = { Text("¿Eliminar «$label»?") },
                confirmButton = { TextButton(onClick = {
                    edit { old -> old.filterNot { it.name == label } }
                    selected = null; name = ""; sample = null; remove = null
                }) { Text("Eliminar") } },
                dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } })
        }
    }
}

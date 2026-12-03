package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.os.Bundle
import android.os.SystemClock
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
    private var sampleEmbedding: FloatArray? = null
    private var previewFeedback: SoundEventFeedback? = null

    private data class Capture(val spectrum: FloatArray, val embedding: FloatArray?)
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
        previewFeedback?.stop()
        super.onPause()
    }

    private fun stopCapture() {
        capturing = false
    }

    override fun onDestroy() {
        stopCapture()
        runCatching { recorder?.stop() }
        previewFeedback?.stop()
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
        if (practice && target != null) {
            startPractice(target)
            return
        }
        sample = null
        sampleEmbedding = null
        busy = true
        capturing = true
        status = "Grabando características. Hacé el sonido."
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
                            var waveform: FloatArray? = null
                            val previous = FloatArray(8000)
                            for (block in 0 until 16) {
                                if (!capturing || capture.read(input) <= 0) break
                                val pcm = capture.pcm()
                                val level = SoundLabLevel.measure(pcm)
                                if (level.rms > strongest && level.usable) {
                                    PersonalSoundFeatures.extract(pcm)?.let { vector ->
                                        strongest = level.rms
                                        candidate = vector
                                        waveform = FloatArray(15600).also {
                                            previous.copyInto(it, 0, 400)
                                            pcm.copyInto(it, 7600)
                                        }
                                    }
                                }
                                pcm.copyInto(previous)
                            }
                            val strongestWindow = waveform
                            candidate?.let { features ->
                                val embedding = if (strongestWindow == null) null else runCatching {
                                    YamnetDualOutput(this@PersonalSoundsActivity).use { it.analyze(strongestWindow) }
                                }.getOrNull()
                                Capture(features, embedding)
                            }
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
            } else {
                sample = captured.spectrum
                sampleEmbedding = captured.embedding
                status = "Muestra lista. Escribí un nombre y tocá Guardar."
            }
        }
    }

    private fun startPractice(target: String) {
        busy = true
        capturing = true
        status = "Abriendo micrófono…"
        val personal = PersonalSoundLive(this)
        val match = java.util.concurrent.atomic.AtomicReference<PersonalSoundHit>()
        val heard = java.util.concurrent.atomic.AtomicBoolean()
        val error = java.util.concurrent.atomic.AtomicBoolean()
        val settings = getSharedPreferences("aurora", MODE_PRIVATE)
        val voice = settings.getBoolean("sound_voice_input", false)
        lifecycleScope.launch {
            val completed = withContext(Dispatchers.IO) {
                runCatching {
                    openPracticeRoute(voice).use { route ->
                        val input = route.recorder()
                        recorder = input
                        try {
                            if (!capturing) return@use
                            input.startRecording()
                            check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                            runOnUiThread { if (capturing) status = "Escuchando… Hacé sonar «$target»." }
                            FastSoundCapture(this@PersonalSoundsActivity, input.sampleRate, personal,
                                { frame, _ ->
                                    val hit = personal.forWindow(frame.timestampMs, frame.embedding)
                                    if (hit != null) match.set(hit)
                                }, { error.set(true) }, { reading, _ ->
                                    if (reading.db >= -48 && heard.compareAndSet(false, true)) {
                                        runOnUiThread { if (capturing) status = "Sonido detectado. Buscando coincidencia…" }
                                    }
                                }, { _, _ -> }).use { capture ->
                                val ending = SystemClock.elapsedRealtime() + 8000L
                                while (capturing && !(match.get()?.let { it.confirmed && it.sound.name == target } ?: false) &&
                                    !error.get() && SystemClock.elapsedRealtime() < ending && capture.read(input) > 0) {
                                    // Capture, feedback and inference advance independently.
                                }
                            }
                        } finally { recorder = null }
                    }
                }.isSuccess
            }
            val hit = match.get()
            capturing = false
            busy = false
            status = when {
                !completed || error.get() -> "No se pudo completar la prueba. Revisá el micrófono."
                hit?.confirmed == true && hit.sound.name == target -> "Coincidencia con «$target»."
                hit?.confirmed == true -> "Sonido detectado. Coincidió con «${hit.sound.name}»."
                hit != null -> "Hipótesis: «${hit.sound.name}». Faltó evidencia para confirmar."
                heard.get() -> "Sonido detectado, sin coincidencia confiable."
                else -> "No se detectó un sonido claro."
            }
            if (hit?.confirmed == true && hit.sound.name == target &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                previewFeedback?.stop()
                val feedback = SoundEventFeedback(this@PersonalSoundsActivity)
                previewFeedback = feedback
                feedback.onPersonal(target, hit.sound.vibration, hit.sound.flash)
            }
        }
    }

    private fun openPracticeRoute(voice: Boolean): SoundRecordingRoute {
        if (!voice) {
            runCatching { SoundRecordingRoute.openMusicInput(this, SoundRecordingRoute.Source.MIC, false, MusicSpectrum.RATE) }
                .getOrNull()?.let { return it }
        }
        return SoundRecordingRoute.openMusicInput(this, SoundRecordingRoute.Source.VOICE_RECOGNITION, false, 16000)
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
            if (captured != null && (existing?.samples?.size ?: 0) >= PersonalSoundFeatures.maximumSamples) return@update null
            val samples = existing?.samples.orEmpty() + listOfNotNull(captured)
            val embeddings = existing?.embeddingPositive.orEmpty() + if (captured == null) emptyList() else listOfNotNull(sampleEmbedding)
            val next = (existing ?: LearnedSound(clean, samples)).copy(name = clean, samples = samples, embeddingPositive = embeddings)
            if (existing == null) old + next else old.map { if (it.name == current) next else it }
        }) {
            profiles = store.read()
            selected = clean
            sample = null
            status = "«$clean» guardado."
        } else status = "Ese nombre ya existe o se alcanzó el límite de sonidos o muestras."
    }

    @Composable private fun Screen() {
        val current = profiles.firstOrNull { it.name == selected }
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
            NeonHeader("Mis sonidos", ::finish)
            Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current != null) {
                    Button(onClick = { requestCapture(true) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("PROBAR SONIDO") }
                }
                if (status.isNotBlank()) Text(status)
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
                    TextButton(onClick = { remove = current.name }, enabled = !busy) { Text("Eliminar sonido") }
                }
                Text("Sonidos guardados", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { selected = null; name = ""; sample = null; status = "" }, enabled = !busy) {
                    Text("Nuevo sonido")
                }
                profiles.forEach { profile ->
                    OutlinedButton(onClick = {
                        selected = profile.name
                        name = profile.name
                        sample = null
                        status = ""
                        scope.launch { scroll.scrollTo(0) }
                    },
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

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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
    private var sampleAttack: FloatArray? = null
    private var diagnosis by mutableStateOf("")
    private var vibrationDiagnosis by mutableStateOf("")
    private var previewFeedback: SoundEventFeedback? = null

    private data class Capture(val spectrum: FloatArray, val embedding: FloatArray?, val attack: FloatArray?)
    private var busy by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var remove by mutableStateOf<String?>(null)
    @Volatile private var capturing = false
    @Volatile private var recorder: AudioRecord? = null
    private var practice = false
    private var exerciseSuggestion by mutableStateOf<String?>(null)
    private var quickTarget by mutableStateOf<SoundCheck.Target?>(null)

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
        previewFeedback = null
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

    private fun requestCapture(test: Boolean, quick: SoundCheck.Target? = null) {
        if (busy) return
        exerciseSuggestion = null
        practice = test
        quickTarget = quick
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startCapture()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startCapture() {
        if (busy || isFinishing) return
        val target = quickTarget?.title ?: selected
        if (practice) {
            if (target != null) startPractice(target)
            return
        }
        OpeningAudio.stop()
        sample = null
        sampleEmbedding = null
        sampleAttack = null
        diagnosis = ""
        busy = true
        capturing = true
        status = "Grabando características. Hacé el sonido."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PersonalSoundWindow.openInput(this@PersonalSoundsActivity).use { route ->
                        val input = route.recorder()
                        recorder = input
                        try {
                            val capture = PersonalSoundWindow.Reader(input)
                            if (!capturing) return@use null
                            input.startRecording()
                            check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                            var strongest = 0.0
                            var candidate: FloatArray? = null
                            var waveform: FloatArray? = null
                            val previous = FloatArray(8000)
                            for (block in 0 until 16) {
                                if (!capturing) break
                                val pcm = capture.block({ capturing }) ?: break
                                val level = SoundLabLevel.measure(pcm)
                                if (level.rms > strongest && level.usable) {
                                    PersonalSoundFeatures.extract(pcm)?.let { vector ->
                                        strongest = level.rms
                                        candidate = vector
                                        waveform = PersonalSoundWindow.waveform(previous, pcm)
                                    }
                                }
                                pcm.copyInto(previous)
                            }
                            val strongestWindow = waveform
                            candidate?.let { features ->
                                val embedding = if (strongestWindow == null) null else runCatching {
                                    YamnetDualOutput(this@PersonalSoundsActivity).use { it.analyze(strongestWindow) }
                                }.getOrNull()
                                Capture(features, embedding, strongestWindow?.let(SoundAttackFingerprint::extract))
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
                sampleAttack = captured.attack
                diagnosis = "Muestra: espectro válido · " +
                    (if (captured.embedding == null) "YAMNet sin embedding" else "embedding válido") +
                    (if (captured.attack == null) " · sin huella transitoria" else " · huella transitoria válida")
                status = "Muestra lista. Escribí un nombre y tocá Guardar."
            }
        }
    }

    private fun startPractice(target: String) {
        OpeningAudio.stop()
        busy = true
        capturing = true
        status = "Abriendo micrófono…"
        val personal = PersonalSoundLive(this)
        val trial = SoundPractice()
        val quick = quickTarget?.let { SoundCheck(it) }
        val error = java.util.concurrent.atomic.AtomicBoolean()
        val finished = java.util.concurrent.CountDownLatch(1)
        val confirmed = java.util.concurrent.atomic.AtomicBoolean()
        var best: PersonalSoundHit? = null
        var evidence = ""
        var lost = 0L
        var format = ""
        var open = true
        diagnosis = ""
        vibrationDiagnosis = ""
        lifecycleScope.launch {
            val completed = withContext(Dispatchers.IO) {
                runCatching {
                    PersonalSoundWindow.openInput(this@PersonalSoundsActivity).use { route ->
                        val input = route.recorder()
                        recorder = input
                        try {
                            if (!capturing) return@use
                            format = "Micrófono de ${input.sampleRate} Hz a 16.000 Hz"
                            FastSoundCapture(this@PersonalSoundsActivity, input.sampleRate, personal,
                                { frame, _ ->
                                    val hit = if (quick == null) personal.forWindow(frame.timestampMs, frame.embedding) else null
                                    synchronized(trial) {
                                        if (open && capturing) {
                                            trial.frame(frame.timestampMs)
                                            if (quick != null) {
                                                confirmed.set(quick.observe(frame.scores, frame.timestampMs,
                                                    personal.hasTransient(frame.timestampMs)))
                                            } else if (hit != null && betterHit(hit, best, target)) {
                                                best = hit
                                                evidence = personal.diagnostic
                                                confirmed.set(hit.confirmed && hit.sound.name == target)
                                            }
                                            if (confirmed.get() || trial.covered()) finished.countDown()
                                        }
                                    }
                                }, { error.set(true); finished.countDown() }, { _, _ -> },
                                { pcm, at ->
                                    val level = SoundLabLevel.measure(pcm)
                                    trial.block(at, level.rmsDb, level.clipped * 100 > level.samples)
                                }).use { capture ->
                                input.startRecording()
                                check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                                val start = SystemClock.elapsedRealtime()
                                var displayed = -1
                                while (capturing && !confirmed.get() && !error.get()) {
                                    val elapsed = SystemClock.elapsedRealtime() - start
                                    if (elapsed >= SoundPractice.CAPTURE_MS || trial.covered()) break
                                    val left = ((SoundPractice.ACTION_MS - elapsed + 999) / 1000).toInt()
                                    if (left != displayed) {
                                        displayed = left
                                        runOnUiThread {
                                            if (capturing) status = if (left > 0)
                                                when (quickTarget) {
                                                    SoundCheck.Target.CRY -> "Usá una grabación de llanto. Quedan $left s."
                                                    SoundCheck.Target.CLAP -> "Aplaudí varias veces. Quedan $left s."
                                                    else -> "Hacé sonar «$target». Quedan $left s."
                                                }
                                            else "Terminando la escucha…"
                                        }
                                    }
                                    check(capture.read(input) > 0)
                                }
                                input.stop()
                                lost = capture.droppedChunks
                                // The queue may still contain the last sound. Never read more PCM while waiting.
                                val deadline = SystemClock.elapsedRealtime() + SoundPractice.DRAIN_MS
                                while (capturing && SystemClock.elapsedRealtime() < deadline &&
                                    !finished.await(50, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                                    // Check cancellation even if the model never calls back.
                                }
                                synchronized(trial) { open = false }
                            }
                        } finally { recorder = null }
                    }
                }.isSuccess
            }
            val hit = synchronized(trial) { open = false; best }
            val result = trial.result(!capturing, !completed || error.get(), lost,
                confirmed.get() || hit?.confirmed == true || quick?.other() != null,
                confirmed.get(), hit != null || quick?.partial() == true)
            capturing = false
            busy = false
            if (quick != null) {
                evidence = "Mayor puntaje para «$target» ${quick.bestScore()}/100. No es una probabilidad."
            }
            diagnosis = listOf(format, trial.summary(), "Fragmentos perdidos $lost", evidence)
                .filter { it.isNotBlank() }.joinToString("\n")
            status = when (result) {
                SoundPractice.Result.CANCELLED -> "Prueba cancelada."
                SoundPractice.Result.ERROR -> "Falló el micrófono o el detector. Cerrá otras apps de audio y reintentá."
                SoundPractice.Result.INCOMPLETE -> "La prueba quedó incompleta. Esperá un momento y volvé a probar."
                SoundPractice.Result.MATCH -> if (quick == null) "Reconocí «$target»."
                    else "Coincidencia con «$target». Prueba sin avisos ni registro."
                SoundPractice.Result.OTHER -> "Buscaba «$target». Detecté «${hit?.sound?.name ?: quick?.other()}»."
                SoundPractice.Result.QUIET -> "Se escuchó muy bajo. Acercá el teléfono al sonido y probá de nuevo."
                SoundPractice.Result.CLIPPED -> "El audio se saturó. Alejá el teléfono o bajá el volumen."
                SoundPractice.Result.PARTIAL -> "Se parece a «${hit?.sound?.name ?: target}». Faltó confirmación. Probá una vez más."
                SoundPractice.Result.UNKNOWN -> if (quick == null)
                    "Hubo sonido, pero no coincidió. Usá «Mejorar este sonido» desde esta distancia."
                else "Se escuchó algo, pero no reconocí «$target». Probá con menos ruido de fondo."
                else -> "Prueba incompleta."
            }
            if (quick != null && result in setOf(SoundPractice.Result.UNKNOWN,
                    SoundPractice.Result.PARTIAL, SoundPractice.Result.OTHER)) {
                exerciseSuggestion = when (quickTarget) {
                    SoundCheck.Target.BELL -> "Mi timbre"
                    SoundCheck.Target.IMPACT -> "Golpes en la puerta"
                    SoundCheck.Target.CLAP -> "Aplausos"
                    SoundCheck.Target.BARK -> "Perro"
                    SoundCheck.Target.CRY -> "Llanto"
                    SoundCheck.Target.PHONE -> "Mi teléfono"
                    null -> null
                }
            }
            if (result == SoundPractice.Result.MATCH && hit != null &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                previewVibration(hit.sound, hit.sound.flash)
            }
        }
    }

    private fun betterHit(hit: PersonalSoundHit, prior: PersonalSoundHit?, target: String): Boolean {
        if (prior == null) return true
        if (hit.confirmed != prior.confirmed) return hit.confirmed
        if ((hit.sound.name == target) != (prior.sound.name == target)) return hit.sound.name == target
        return hit.score > prior.score
    }

    private fun previewVibration(profile: LearnedSound, flash: Boolean = false) {
        val feedback = previewFeedback ?: SoundEventFeedback(this).also { previewFeedback = it }
        feedback.onPersonal(profile.name, profile.vibration, flash) { result ->
            vibrationDiagnosis = when (result) {
                SoundEventFeedback.VibrationStatus.REQUESTED -> "Android recibió el pedido de vibración. Comprobá si la sentiste."
                SoundEventFeedback.VibrationStatus.DISABLED -> "Vibración desactivada para este sonido."
                SoundEventFeedback.VibrationStatus.UNAVAILABLE -> "Android no encontró un vibrador disponible."
                SoundEventFeedback.VibrationStatus.BLOCKED -> "Android rechazó el pedido de vibración."
                SoundEventFeedback.VibrationStatus.COOLDOWN -> "Esperá unos segundos entre pruebas de vibración."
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
            if (captured != null && (existing?.samples?.size ?: 0) >= PersonalSoundFeatures.maximumSamples) return@update null
            val samples = existing?.samples.orEmpty() + listOfNotNull(captured)
            val embeddings = existing?.embeddingPositive.orEmpty() + if (captured == null) emptyList() else listOfNotNull(sampleEmbedding)
            val attacks = existing?.attacks.orEmpty() + if (captured == null) emptyList() else listOfNotNull(sampleAttack)
            val next = (existing ?: LearnedSound(clean, samples)).copy(name = clean, samples = samples,
                embeddingPositive = embeddings, attacks = attacks)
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
        var chooseSound by remember { mutableStateOf(false) }
        var showDiagnosis by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
            NeonHeader("Mis sonidos", ::finish)
            Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busy && practice && quickTarget != null) {
                    Button(onClick = ::stopCapture, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text("DETENER PRUEBA")
                    }
                } else if (!busy) {
                    OutlinedButton(onClick = { chooseSound = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text("PRUEBA RÁPIDA DEL ENTORNO")
                    }
                }
                if (current != null && !(busy && quickTarget != null)) {
                    Button(onClick = { if (busy) stopCapture() else requestCapture(true) }, enabled = !busy || practice,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(if (busy && practice) "DETENER PRUEBA" else "PROBAR SONIDO") }
                }
                if (status.isNotBlank()) Text(status, modifier = Modifier.semantics {
                    if (!busy) liveRegion = LiveRegionMode.Polite
                })
                exerciseSuggestion?.let { exercise ->
                    OutlinedButton(onClick = {
                        exerciseSuggestion = null
                        startActivity(Intent(this@PersonalSoundsActivity, GuidedSoundActivity::class.java)
                            .putExtra(GuidedSoundActivity.EXTRA_EXERCISE, exercise))
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Entrenar «$exercise» con muestras nuevas")
                    }
                }
                if (vibrationDiagnosis.isNotBlank()) Text(vibrationDiagnosis)
                TextButton(onClick = { showDiagnosis = !showDiagnosis },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("DIAGNÓSTICO DE SONIDO") }
                if (showDiagnosis) {
                    if (diagnosis.isNotBlank()) Text(diagnosis)
                    current?.let {
                        Text("Perfil: ${it.samples.size} espectro(s), ${it.embeddingPositive.size} embedding(s), " +
                            "${it.attacks.size} huella(s), ${it.background.size} referencia(s) de fondo.")
                        OutlinedButton(onClick = { previewVibration(it) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("PROBAR VIBRACIÓN") }
                    }
                }
                Text("Solo se guardan características acústicas en este teléfono.")
                OutlinedButton(onClick = { startActivity(Intent(this@PersonalSoundsActivity, GuidedSoundActivity::class.java)) },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("ENTRENAMIENTO GUIADO") }
                if (!busy || !practice) Button(onClick = { if (busy) stopCapture() else requestCapture(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (busy) "DETENER" else "GRABAR SONIDO")
                }
                OutlinedTextField(name, { name = it.take(60) }, enabled = !busy, singleLine = true,
                    label = { Text("Nombre del sonido") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = ::save, enabled = !busy && name.isNotBlank() && (sample != null || current?.name != name.trim() && current != null),
                    modifier = Modifier.fillMaxWidth()) { Text("GUARDAR") }
                if (current != null) {
                    Text("${current.samples.size} muestra(s). Grabá otra desde una distancia distinta para ampliar los ejemplos.")
                    Text("Sensibilidad de este sonido")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-1 to "Baja", 0 to "Media", 1 to "Alta").forEach { (level, title) ->
                            FilterChip(selected = current.sensitivity == level, enabled = !busy,
                                onClick = { edit { old -> old.map { if (it.name == current.name) it.copy(sensitivity = level) else it } } },
                                label = { Text(title) })
                        }
                    }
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
                TextButton(onClick = { exerciseSuggestion = null; selected = null; name = ""; sample = null; status = "" }, enabled = !busy) {
                    Text("Nuevo sonido")
                }
                profiles.forEach { profile ->
                    OutlinedButton(onClick = {
                        exerciseSuggestion = null
                        selected = profile.name
                        name = profile.name
                        sample = null
                        status = ""
                        diagnosis = ""
                        vibrationDiagnosis = ""
                        scope.launch { scroll.scrollTo(0) }
                    },
                        enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(profile.name) }
                }
            }
            SoundApproximationNotice(Modifier.padding(vertical = 8.dp))
        }
        if (chooseSound) {
            AlertDialog(onDismissRequest = { chooseSound = false },
                title = { Text("¿Qué querés probar?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("Elegí un sonido y hacelo al empezar la cuenta. Sensibilidad media. La prueba no activa avisos ni guarda audio.")
                        SoundCheck.Target.values().forEach { kind ->
                            OutlinedButton(onClick = {
                                chooseSound = false
                                requestCapture(true, kind)
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(kind.title) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { chooseSound = false }) { Text("Cancelar") } })
        }
        remove?.let { label ->
            AlertDialog(onDismissRequest = { remove = null }, title = { Text("¿Eliminar «$label»?") },
                confirmButton = { TextButton(onClick = {
                    edit { old -> old.filterNot { it.name == label } }
                    exerciseSuggestion = null; selected = null; name = ""; sample = null; remove = null
                }) { Text("Eliminar") } },
                dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } })
        }
    }
}

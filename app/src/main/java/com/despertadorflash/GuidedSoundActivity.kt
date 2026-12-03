package com.despertadorflash

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class GuidedSoundActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PROFILE = "guided_sound_profile"
    }

    private data class Draft(
        val exercise: String,
        val examples: List<GuidedExample> = emptyList(),
        val background: List<GuidedExample> = emptyList()
    )

    private data class Attempt(
        val background: List<GuidedExample>,
        val captured: GuidedExample? = null,
        val failure: String = "No se detectó el sonido. Probá acercar el teléfono."
    )

    private val exercises = GuidedSoundPolicy.exercises
    private val profiles by lazy { PersonalSounds(this) }
    private val drafts by lazy { getSharedPreferences("guided_sound_features_v1", MODE_PRIVATE) }
    private var exercise by mutableStateOf(exercises.keys.first())
    private var title by mutableStateOf(exercise)
    private var instruction by mutableStateOf("COLOCÁ EL TELÉFONO A 3 O 4 METROS")
    private var detail by mutableStateOf("Elegí un sonido. La sesión mide primero el ruido ambiente.")
    private var count by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var awaitingPlacement by mutableStateOf(false)
    private var pulse by mutableStateOf(false)
    private val editingProfile by lazy { intent.getStringExtra(EXTRA_PROFILE)?.takeIf { it.isNotBlank() }?.take(60) }
    private var visualization: MusicSpectrumView? = null
    @Volatile private var going = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var placement: CompletableDeferred<Boolean>? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) start() else detail = "Autorizá el micrófono para comenzar."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editingProfile?.let { name ->
            title = name
            exercise = load(title).exercise
        }
        count = load(title).examples.size
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan, secondary = yellow)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) { Screen() }
            }
        }
    }

    override fun onPause() { pause(); super.onPause() }

    private fun pause() {
        going = false
        placement?.complete(false)
        runCatching { recorder?.stop() }
    }

    private fun load(name: String): Draft {
        val fallback = name.takeIf(exercises::containsKey) ?: exercises.keys.last()
        val stored = drafts.getString(name, null) ?: return Draft(fallback)
        fun vector(value: JSONArray, dimension: Int): FloatArray {
            require(value.length() == dimension)
            return FloatArray(dimension) { value.getDouble(it).toFloat() }.also { require(it.all(Float::isFinite)) }
        }
        fun decode(rows: JSONArray, limit: Int) = (0 until minOf(rows.length(), limit)).map {
            val entry = rows.getJSONObject(it)
            GuidedExample(vector(entry.getJSONArray("spectrum"), 64), vector(entry.getJSONArray("embedding"), 1024))
        }
        return runCatching {
            if (stored.startsWith("[")) Draft(fallback, decode(JSONArray(stored), GuidedSoundPolicy.examplesRequired))
            else {
                val entry = JSONObject(stored)
                val preset = entry.optString("exercise").takeIf(exercises::containsKey) ?: fallback
                Draft(preset, decode(entry.getJSONArray("examples"), GuidedSoundPolicy.examplesRequired),
                    decode(entry.getJSONArray("background"), 3))
            }
        }.getOrDefault(Draft(fallback))
    }

    private fun saveDraft(name: String, draft: Draft) {
        fun array(values: FloatArray) = JSONArray().apply { values.forEach { put(it.toDouble()) } }
        fun rows(values: List<GuidedExample>) = JSONArray().apply {
            values.forEach { put(JSONObject().put("spectrum", array(it.spectrum)).put("embedding", array(it.embedding))) }
        }
        val value = JSONObject().put("exercise", draft.exercise)
            .put("examples", rows(draft.examples)).put("background", rows(draft.background))
        drafts.edit().putString(name, value.toString()).apply()
    }

    private fun start() {
        if (busy || title.isBlank()) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val name = title.trim()
        if (!drafts.contains(name) && drafts.all.size >= PersonalSounds.limit) {
            detail = "Retomá o descartá un borrador antes de empezar otro."
            return
        }
        val preset = exercise
        val tactile = pulse
        going = true
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { session(name, preset, tactile) } }
            busy = false
            awaitingPlacement = false
            visualization?.reset()
            if (result.isFailure && going) {
                instruction = "SESIÓN INTERRUMPIDA"
                detail = "Revisá el micrófono. Los ejemplos aceptados quedan en el borrador."
            } else if (!going) {
                instruction = "SESIÓN EN PAUSA"
                detail = "Podés continuar con los ejemplos ya guardados."
            }
            going = false
        }
    }

    private fun update(message: String, info: String, vibrate: Boolean = false) {
        runOnUiThread {
            if (!going) return@runOnUiThread
            instruction = message
            detail = info
            if (vibrate) visualization?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private suspend fun awaitPlacement(sampleIndex: Int, note: String?): Boolean {
        if (!going) return false
        val confirmation = CompletableDeferred<Boolean>()
        placement = confirmation
        val (heading, info) = GuidedSoundPolicy.preparation(sampleIndex)
        runOnUiThread {
            if (!going) return@runOnUiThread
            visualization?.reset()
            instruction = heading
            detail = listOfNotNull(note, info).joinToString("\n")
            awaitingPlacement = true
        }
        return try {
            going && confirmation.await()
        } finally {
            placement = null
        }
    }

    private suspend fun session(name: String, preset: String, tactile: Boolean) {
        var draft = load(name).copy(exercise = preset)
        val preferences = getSharedPreferences("aurora", MODE_PRIVATE)
        val threshold = preferences.getInt("music_threshold", -42).coerceIn(-65, -15)
        val sensitivity = preferences.getInt("music_sensitivity", 2).coerceIn(0, 2)
        var note: String? = null
        YamnetDualOutput(this).use { engine ->
            SoundRecordingRoute.open(this, SoundRecordingRoute.Source.VOICE_RECOGNITION, false, null,
                SoundRecordingRoute.Effect.DEFAULT, SoundRecordingRoute.Effect.DEFAULT).use { route ->
                val input = route.recorder()
                recorder = input
                try {
                    for (trial in 0 until 12) {
                        val validating = draft.examples.size >= GuidedSoundPolicy.examplesRequired
                        if (!awaitPlacement(draft.examples.size, note)) return
                        if (!going) return
                        val result = capture(input, engine, exercises.getValue(preset), tactile, threshold, sensitivity) ?: return
                        if (!going) return
                        val candidate = result.captured
                        if (candidate == null) {
                            note = result.failure
                            continue
                        }
                        val negatives = (draft.background + result.background).takeLast(3)
                        if (validating) {
                            val accepted = GuidedSoundPolicy.validatesAgainstBackground(candidate, draft.examples, negatives)
                            if (!accepted) {
                                note = "La prueba todavía no coincide con los ejemplos. Repetí el sonido a una distancia similar."
                                continue
                            }
                            val saved = saveProfile(name, draft.examples, negatives)
                            if (saved) drafts.edit().remove(name).apply()
                            if (saved) runOnUiThread { count = 0 }
                            update(if (saved) "SONIDO VALIDADO Y GUARDADO" else "SIN ESPACIO PARA GUARDAR",
                                if (saved) "Ya aparece en Mis sonidos." else "Liberá un perfil y retomá el borrador.")
                            return
                        }
                        draft = draft.copy(examples = draft.examples + candidate, background = negatives)
                        saveDraft(name, draft)
                        val size = draft.examples.size
                        runOnUiThread { count = size }
                        note = "Muestra aceptada. Ejemplos guardados: $size."
                    }
                    update("EJEMPLOS GUARDADOS", "Podés retomar la sesión más tarde.")
                } finally { recorder = null }
            }
        }
    }

    private fun capture(
        input: AudioRecord, engine: YamnetDualOutput, cue: String, tactile: Boolean, threshold: Int, sensitivity: Int
    ): Attempt? {
        input.startRecording()
        try {
            check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val reader = GuidedAudio(input, threshold, sensitivity)
            fun example(block: FloatArray, previous: FloatArray): GuidedExample? {
                val spectrum = PersonalSoundFeatures.extract(block) ?: return null
                val waveform = FloatArray(15600)
                previous.copyInto(waveform, 0, previous.size - 7600)
                block.copyInto(waveform, 7600)
                return GuidedExample(spectrum, engine.analyze(waveform) ?: return null)
            }
            update("MIDIENDO RUIDO AMBIENTAL", "Esperá la indicación antes de hacer el sonido.")
            val ambient = ArrayList<FloatArray>(4)
            repeat(4) { ambient.add(reader.block() ?: return null) }
            val ambientDb = ambient.map { SoundLabLevel.measure(it).rmsDb }.sorted()[2]
            // Retain spectra and embeddings from valid windows of genuine background.
            val background = (1..ambient.lastIndex).mapNotNull { example(ambient[it], ambient[it - 1]) }
            val backgroundSpectra = background.map { it.spectrum }
            var previous = ambient.last()
            for (second in 3 downTo 1) {
                update(second.toString(), "Prepará el sonido. Esperá la indicación.")
                repeat(2) { previous = reader.block() ?: return null }
            }
            update(cue, "Señal de captura activa.", tactile)
            var failure = Attempt(background).failure
            var loudest = Double.NEGATIVE_INFINITY
            repeat(8) {
                val block = reader.block() ?: return null
                val level = SoundLabLevel.measure(block)
                val reason = GuidedSoundPolicy.rejection(level, ambientDb)
                if (reason == null) {
                    val candidate = example(block, previous)
                    if (candidate != null && !GuidedSoundPolicy.isBackground(candidate.spectrum, backgroundSpectra)) {
                        return Attempt(background, candidate)
                    }
                }
                // Trailing silence must not hide an earlier clipping or noise diagnosis.
                if (level.rmsDb > loudest) {
                    failure = reason ?: "Se parece al fondo. Esperá a que baje el ruido y repetí."
                    loudest = level.rmsDb
                }
                previous = block
            }
            return Attempt(background, failure = failure)
        } finally {
            runCatching { input.stop() }
        }
    }

    private fun saveProfile(name: String, examples: List<GuidedExample>, negatives: List<GuidedExample>): Boolean =
        profiles.update { old ->
            val existing = old.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (existing == null && old.size >= PersonalSounds.limit) return@update null
            val remaining = PersonalSoundFeatures.maximumSamples - (existing?.samples?.size ?: 0)
            if (remaining <= 0) return@update null
            val newExamples = examples.take(remaining)
            val learned = (existing ?: LearnedSound(name, emptyList())).copy(
                samples = (existing?.samples.orEmpty() + newExamples.map { it.spectrum }),
                background = (existing?.background.orEmpty() + negatives.map { it.spectrum }).takeLast(3),
                embeddingPositive = (existing?.embeddingPositive.orEmpty() + newExamples.map { it.embedding }),
                embeddingNegative = (existing?.embeddingNegative.orEmpty() + negatives.map { it.embedding }).takeLast(3)
            )
            if (existing == null) old + learned else old.map { if (it.name == existing.name) learned else it }
        }

    private inner class GuidedAudio(private val input: AudioRecord, private val threshold: Int, private val sensitivity: Int) {
        private val dsp = MusicSpectrum()
        private val chunk = FloatArray(743)
        private val pcm16 = ShortArray(chunk.size)
        private val display = ShortArray(MusicSpectrum.FRAME)

        fun block(): FloatArray? {
            val result = FloatArray(8000)
            var offset = 0
            while (offset < result.size && going) {
                val requested = minOf(chunk.size, result.size - offset)
                val read = if (input.audioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
                    input.read(chunk, 0, requested, AudioRecord.READ_BLOCKING)
                } else {
                    input.read(pcm16, 0, requested, AudioRecord.READ_BLOCKING).also { size ->
                        for (i in 0 until size) chunk[i] = pcm16[i] / 32768f
                    }
                }
                if (!going) return null
                check(read > 0)
                chunk.copyInto(result, offset, 0, read)
                offset += read
                val length = (read.toDouble() * MusicSpectrum.RATE / 16000).roundToInt().coerceAtMost(display.size)
                for (i in 0 until length) {
                    val point = i * 16000f / MusicSpectrum.RATE
                    val a = point.toInt().coerceAtMost(read - 1)
                    val b = minOf(a + 1, read - 1)
                    val value = chunk[a] + (chunk[b] - chunk[a]) * (point - a)
                    display[i] = (value * 32768).toInt().coerceIn(-32768, 32767).toShort()
                }
                val reading = dsp.analyze(display, length, SystemClock.elapsedRealtime(), threshold, sensitivity)
                runOnUiThread { if (going) visualization?.show(reading) }
            }
            return result.takeIf { going && offset == it.size }
        }
    }

    private fun choose(item: String) {
        exercise = item
        title = editingProfile ?: item
        count = load(title).examples.size
        instruction = "COLOCÁ EL TELÉFONO A 3 O 4 METROS"
        detail = "La sesión mide primero el ruido ambiente."
    }

    @Composable private fun Screen() {
        var resume by remember { mutableStateOf(false) }
        var chooseExercise by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            NeonHeader("Entrenador auditivo", ::finish)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(instruction, style = MaterialTheme.typography.headlineMedium, color = yellow,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(detail, style = MaterialTheme.typography.bodyLarge)
                AndroidView(factory = { MusicSpectrumView(it).also { view -> visualization = view } },
                    modifier = Modifier.fillMaxWidth().height(250.dp))
                Text("Ejemplos aceptados: $count de ${GuidedSoundPolicy.examplesRequired}")
                if (!busy) {
                    OutlinedButton(onClick = { chooseExercise = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Ejercicio: $exercise")
                    }
                    TextButton(onClick = {
                        val choices = exercises.keys.toList()
                        if (editingProfile != null || exercise == choices.last()) finish()
                        else choose(choices[choices.indexOf(exercise) + 1])
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Omitir este sonido") }
                    OutlinedTextField(title, { title = it.take(60); count = load(title.trim()).examples.size },
                        label = { Text("Nombre del perfil") }, readOnly = editingProfile != null, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    if (editingProfile == null && drafts.all.isNotEmpty()) TextButton(onClick = { resume = true },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Retomar un borrador") }
                    if (count > 0) TextButton(onClick = { drafts.edit().remove(title.trim()).apply(); count = 0 },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Descartar este borrador") }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Checkbox(pulse, onCheckedChange = { pulse = it })
                        Text("Vibrar al indicar cuándo hacer el sonido", Modifier.padding(top = 12.dp))
                    }
                }
            }
            Button(onClick = {
                val confirmation = placement
                if (awaitingPlacement && confirmation != null) {
                    awaitingPlacement = false
                    confirmation.complete(true)
                } else if (busy) pause() else start()
            }, enabled = busy || title.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(when {
                    awaitingPlacement -> "LISTO · INICIAR MUESTRA"
                    busy -> "PAUSAR Y GUARDAR EJEMPLOS"
                    count > 0 -> "CONTINUAR"
                    else -> "COMENZAR"
                })
            }
            if (awaitingPlacement) TextButton(onClick = ::pause,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Pausar y guardar ejemplos") }
            SoundApproximationNotice(Modifier.padding(vertical = 8.dp))
        }
        if (chooseExercise) AlertDialog(onDismissRequest = { chooseExercise = false }, title = { Text("Elegí un ejercicio") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    exercises.keys.forEach { item ->
                        TextButton(onClick = { choose(item); chooseExercise = false },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(item) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { chooseExercise = false }) { Text("Cerrar") } })
        if (resume) AlertDialog(onDismissRequest = { resume = false }, title = { Text("Borradores") }, text = {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                drafts.all.keys.sorted().forEach { name ->
                    TextButton(onClick = {
                        title = name
                        val draft = load(name)
                        exercise = draft.exercise
                        count = draft.examples.size
                        resume = false
                    }) { Text(name) }
                }
            }
        }, confirmButton = { TextButton(onClick = { resume = false }) { Text("Cerrar") } })
    }
}

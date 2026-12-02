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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class GuidedSoundActivity : ComponentActivity() {
    private val exercises = linkedMapOf(
        "Golpes en la puerta" to "GOLPEÁ AHORA",
        "Mi timbre" to "HACÉ SONAR EL TIMBRE",
        "Mi teléfono" to "HACÉ SONAR EL TELÉFONO",
        "Mi sonido" to "HACÉ EL SONIDO AHORA"
    )
    private val profiles by lazy { PersonalSounds(this) }
    private val drafts by lazy { getSharedPreferences("guided_sound_features_v1", MODE_PRIVATE) }
    private var exercise by mutableStateOf(exercises.keys.first())
    private var title by mutableStateOf(exercise)
    private var instruction by mutableStateOf("COLOCÁ EL TELÉFONO A 3 O 4 METROS")
    private var detail by mutableStateOf("Elegí un sonido. La sesión mide primero el ruido ambiente.")
    private var count by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var pulse by mutableStateOf(false)
    private var visualization: MusicSpectrumView? = null
    @Volatile private var going = false
    @Volatile private var recorder: AudioRecord? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) start() else detail = "Autorizá el micrófono para comenzar."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        count = load(title).size
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan, secondary = yellow)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) { Screen() }
            }
        }
    }

    override fun onPause() { pause(); super.onPause() }

    private fun pause() {
        going = false
        runCatching { recorder?.stop() }
    }

    private fun load(name: String): List<GuidedExample> = runCatching {
        val values = JSONArray(drafts.getString(name, "[]"))
        fun vector(value: JSONArray, dimension: Int): FloatArray {
            require(value.length() == dimension)
            return FloatArray(dimension) { value.getDouble(it).toFloat() }.also { require(it.all(Float::isFinite)) }
        }
        (0 until minOf(values.length(), GuidedSoundPolicy.examplesRequired)).map {
            val entry = values.getJSONObject(it)
            GuidedExample(vector(entry.getJSONArray("spectrum"), 64), vector(entry.getJSONArray("embedding"), 1024))
        }
    }.getOrDefault(emptyList())

    private fun saveDraft(name: String, examples: List<GuidedExample>) {
        fun array(values: FloatArray) = JSONArray().apply { values.forEach { put(it.toDouble()) } }
        val value = JSONArray().apply {
            examples.forEach { put(JSONObject().put("spectrum", array(it.spectrum)).put("embedding", array(it.embedding))) }
        }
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
        val cue = exercises.getValue(exercise)
        val tactile = pulse
        going = true
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { session(name, cue, tactile) } }
            busy = false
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

    private fun session(name: String, cue: String, tactile: Boolean) {
        val examples = load(name).toMutableList()
        val preferences = getSharedPreferences("aurora", MODE_PRIVATE)
        val threshold = preferences.getInt("music_threshold", -42).coerceIn(-65, -15)
        val sensitivity = preferences.getInt("music_sensitivity", 2).coerceIn(0, 2)
        YamnetDualOutput(this).use { engine ->
            SoundRecordingRoute.open(this, SoundRecordingRoute.Source.VOICE_RECOGNITION, false, null,
                SoundRecordingRoute.Effect.DEFAULT, SoundRecordingRoute.Effect.DEFAULT).use { route ->
                val input = route.recorder()
                recorder = input
                try {
                    if (!going) return
                    input.startRecording()
                    check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    val reader = GuidedAudio(input, threshold, sensitivity)
                    fun example(block: FloatArray, previous: FloatArray): GuidedExample? {
                        val spectrum = PersonalSoundFeatures.extract(block) ?: return null
                        val waveform = FloatArray(15600)
                        previous.copyInto(waveform, 0, previous.size - 7600)
                        block.copyInto(waveform, 7600)
                        return GuidedExample(spectrum, engine.analyze(waveform) ?: return null)
                    }
                    update("MIDIENDO RUIDO AMBIENTAL", "No hagas todavía el sonido.")
                    val background = ArrayList<FloatArray>()
                    repeat(4) { background.add(reader.block() ?: return) }
                    val ambientDb = background.map { SoundLabLevel.measure(it).rmsDb }.sorted()[2]
                    val ambient = example(background[2], background[1])
                    val negatives = background.mapNotNull(PersonalSoundFeatures::extract).take(3)
                    for (trial in 0 until 12) {
                        val validating = examples.size >= GuidedSoundPolicy.examplesRequired
                        val hint = when {
                            validating -> "Prueba independiente. Hacé otra vez el sonido."
                            examples.isEmpty() -> "Primera muestra. Colocá el teléfono a 3 o 4 metros."
                            examples.size == 1 -> "Hacé el sonido un poco más suave."
                            else -> "Cambiá un poco la distancia o probá con el ruido habitual."
                        }
                        var previous = FloatArray(8000)
                        for (second in 3 downTo 1) {
                            update(second.toString(), hint)
                            repeat(2) { previous = reader.block() ?: return }
                        }
                        update(cue, hint, tactile)
                        var failure = "No se detectó un evento. Intentá nuevamente."
                        var accepted: GuidedExample? = null
                        for (window in 0 until 8) {
                            val pcm = reader.block() ?: return
                            val reason = GuidedSoundPolicy.rejection(SoundLabLevel.measure(pcm), ambientDb)
                            if (reason == null) {
                                accepted = example(pcm, previous)
                                if (accepted != null && !GuidedSoundPolicy.isBackground(accepted.spectrum, negatives)) break
                                accepted = null
                                failure = "Se parece al fondo. Esperá a que baje el ruido."
                            } else failure = reason
                            previous = pcm
                        }
                        if (!going) return
                        if (accepted == null) {
                            update("REPETÍ ESTA MUESTRA", failure)
                            repeat(3) { reader.block() ?: return }
                            continue
                        }
                        if (validating) {
                            if (!GuidedSoundPolicy.validates(accepted, examples, ambient)) {
                                update("REPETÍ LA PRUEBA", "No hubo coincidencia clara. Probá con una distancia similar.")
                                repeat(3) { reader.block() ?: return }
                                continue
                            }
                            val saved = saveProfile(name, examples, negatives)
                            if (saved) drafts.edit().remove(name).apply()
                            if (saved) runOnUiThread { count = 0 }
                            update(if (saved) "SONIDO VALIDADO Y GUARDADO" else "SIN ESPACIO PARA GUARDAR",
                                if (saved) "Ya aparece en Mis sonidos." else "Liberá un perfil y retomá el borrador.")
                            return
                        }
                        examples.add(accepted)
                        saveDraft(name, examples)
                        val size = examples.size
                        runOnUiThread { count = size }
                        update("MUESTRA ACEPTADA", "Ejemplos aceptados: $size.")
                        repeat(3) { reader.block() ?: return }
                    }
                    update("EJEMPLOS GUARDADOS", "Podés retomar la sesión más tarde.")
                } finally { recorder = null }
            }
        }
    }

    private fun saveProfile(name: String, examples: List<GuidedExample>, negatives: List<FloatArray>): Boolean =
        profiles.update { old ->
            val existing = old.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (existing == null && old.size >= PersonalSounds.limit) return@update null
            val spectra = (existing?.samples.orEmpty() + examples.map { it.spectrum })
                .takeLast(PersonalSoundFeatures.maximumSamples)
            val learned = existing?.copy(samples = spectra, background = negatives) ?:
                LearnedSound(name, spectra, background = negatives)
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
        title = item
        count = load(item).size
        instruction = "COLOCÁ EL TELÉFONO A 3 O 4 METROS"
        detail = "La sesión mide primero el ruido ambiente."
    }

    @Composable private fun Screen() {
        var resume by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            NeonHeader("Entrenador auditivo", ::finish)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(instruction, style = MaterialTheme.typography.headlineMedium, color = yellow,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(detail, style = MaterialTheme.typography.bodyLarge)
                AndroidView(factory = { MusicSpectrumView(it).also { view -> visualization = view } },
                    modifier = Modifier.fillMaxWidth().height(250.dp))
                Text("Ejemplos aceptados: $count de 3")
                if (!busy) {
                    exercises.keys.forEach { item ->
                        OutlinedButton(onClick = { choose(item) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (exercise == item) "Elegido: $item" else item)
                        }
                    }
                    TextButton(onClick = {
                        val choices = exercises.keys.toList()
                        if (exercise == choices.last()) finish()
                        else choose(choices[choices.indexOf(exercise) + 1])
                    }) { Text("Omitir este sonido") }
                    OutlinedTextField(title, { title = it.take(60); count = load(title.trim()).size },
                        label = { Text("Nombre del perfil") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (drafts.all.isNotEmpty()) TextButton(onClick = { resume = true }) { Text("Retomar un borrador") }
                    if (count > 0) TextButton(onClick = { drafts.edit().remove(title.trim()).apply(); count = 0 }) { Text("Descartar este borrador") }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Checkbox(pulse, onCheckedChange = { pulse = it })
                        Text("Vibrar al indicar cuándo hacer el sonido", Modifier.padding(top = 12.dp))
                    }
                }
            }
            Button(onClick = { if (busy) pause() else start() }, enabled = busy || title.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(if (busy) "PAUSAR Y GUARDAR EJEMPLOS" else if (count > 0) "CONTINUAR" else "COMENZAR")
            }
            SoundApproximationNotice(Modifier.padding(vertical = 8.dp))
        }
        if (resume) AlertDialog(onDismissRequest = { resume = false }, title = { Text("Borradores") }, text = {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                drafts.all.keys.sorted().forEach { name ->
                    TextButton(onClick = {
                        title = name
                        exercise = name.takeIf(exercises::containsKey) ?: exercises.keys.last()
                        count = load(name).size
                        resume = false
                    }) { Text(name) }
                }
            }
        }, confirmButton = { TextButton(onClick = { resume = false }) { Text("Cerrar") } })
    }
}

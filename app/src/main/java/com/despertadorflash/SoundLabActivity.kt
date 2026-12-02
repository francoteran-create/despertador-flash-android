package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.AudioManager
import android.media.AudioFormat
import androidx.compose.ui.res.stringResource
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier.AudioClassifierOptions
import com.google.mediapipe.tasks.audio.core.RunningMode
import com.google.mediapipe.tasks.components.containers.AudioData
import com.google.mediapipe.tasks.core.BaseOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal class SoundLabActivity : ComponentActivity() {
    private val labSettings by lazy { getSharedPreferences("aurora", MODE_PRIVATE) }
    private val privateSounds by lazy { getSharedPreferences("learned_sound_features_v1", MODE_PRIVATE) }
    private var listening by mutableStateOf(false)
    private var status by mutableStateOf("Elegí qué querés medir.")
    private var reading by mutableStateOf<SoundLabLevel?>(null)
    private var format by mutableStateOf("")
    private var spectrum by mutableStateOf<List<FloatArray>>(emptyList())
    private var analysis by mutableStateOf<SoundLabFrame?>(null)
    private var fileResult by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var page by mutableIntStateOf(0)
    private var profiles by mutableStateOf<Map<String, List<FloatArray>>>(emptyMap())
    private var learningFeedback by mutableStateOf("")
    private var sensitivity by mutableIntStateOf(1)
    @Volatile private var captureOn = false
    @Volatile private var generation = 0
    @Volatile private var audioRecord: AudioRecord? = null
    private var microphoneJob: Job? = null
    private val requestedSample = AtomicReference<SampleRequest?>()
    private var capturePlan by mutableStateOf(LabCapturePlan())
    private var summaries by mutableStateOf<List<String>>(emptyList())
    private var currentMetrics: LabCaptureMetrics? = null
    private var routeDetails by mutableStateOf("")
    private var fileLabel = ""
    private var fileSensitivity = 1
    private val hearingLabV2 by lazy { HearingLabV2(this) }
    private var useExperimental by mutableStateOf(false)
    private var liveExperimentalResult by mutableStateOf("")
    private var experimentalInstalled by mutableStateOf(false)
    private var fileExperimental = false
    private val importHearingModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        busy = true
        lifecycleScope.launch {
            val installed = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use(hearingLabV2::install)
                        ?: error("Android no pudo leer el paquete.")
                }
            }.isSuccess
            experimentalInstalled = hearingLabV2.installed
            fileResult = getString(if (installed) R.string.hearing_lab_import_ok else R.string.hearing_lab_import_error)
            busy = false
        }
    }

    private sealed interface SampleRequest {
        data class Teach(val name: String) : SampleRequest
        data object Test : SampleRequest
    }

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMicrophone() else status = "Concedé permiso de micrófono para hacer una prueba en vivo."
    }
    private val selectWav = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        busy = true
        val selectedLabel = fileLabel
        val selectedSensitivity = fileSensitivity
        val experimental = fileExperimental
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val pcm = contentResolver.openInputStream(uri)?.use(SoundLabWav::decode)
                        ?: error("Android no pudo leer el archivo.")
                    if (experimental) {
                        val result = hearingLabV2.evaluate(pcm)
                        val classes = result.labels.joinToString { (label, score) -> "$label · $score/100" }
                            .ifBlank { getString(R.string.hearing_lab_no_matches) }
                        getString(R.string.hearing_lab_result, classes, result.windows, result.medianMs) to null
                    } else compareFile(pcm, selectedLabel, selectedSensitivity)
                }
            }.onSuccess { result ->
                fileResult = result.first
                analysis = result.second
            }.onFailure {
                if (experimental) useExperimental = false
                fileResult = if (experimental) getString(R.string.hearing_lab_fallback)
                    else it.message ?: "No se pudo analizar este WAV."
            }
            busy = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profiles = loadProfiles()
        experimentalInstalled = hearingLabV2.installed
        fileLabel = savedInstanceState?.getString("label").orEmpty()
        fileSensitivity = savedInstanceState?.getInt("sensitivity", 1) ?: 1
        fileExperimental = savedInstanceState?.getBoolean("file_experimental") ?: false
        sensitivity = labSettings.getInt("monitor_sensitivity", 1).coerceIn(0, 2)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = cyan, onPrimary = Color.Black, secondary = magenta, tertiary = yellow,
                background = Color.Black, surface = Color(0xFF10131B)
            )) {
                Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) { LabContent() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("label", fileLabel)
        outState.putInt("sensitivity", fileSensitivity)
        outState.putBoolean("file_experimental", fileExperimental)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        stopMicrophone()
        super.onStop()
    }

    private fun toggleMicrophone() {
        when {
            listening -> stopMicrophone()
            busy -> Unit
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            else -> startMicrophone()
        }
    }

    private fun startMicrophone() {
        if (microphoneJob?.isCompleted == false || busy) return
        if (labSettings.getBoolean(AuroraSoundMonitorService.KEY_ACTIVE, false)) {
            status = "La escucha continua está activa. Detenela antes de usar el micrófono del laboratorio."
            return
        }
        val plan = capturePlan
        val metrics = LabCaptureMetrics(plan)
        currentMetrics = metrics.takeIf { page == 0 }
        val preferred = getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            ?.firstOrNull { it.id == plan.deviceId }
        val run = ++generation
        val comparison = SoundLabComparison(sensitivity)
        val experimentalLive = useExperimental && experimentalInstalled
        liveExperimentalResult = ""
        val modelError = AtomicReference<String?>()
        val lastInference = AtomicLong(SystemClock.elapsedRealtime())
        captureOn = true
        listening = true
        spectrum = emptyList()
        analysis = null
        reading = null
        format = ""
        routeDetails = ""
        status = "Conectando el micrófono…"
        microphoneJob = lifecycleScope.launch(Dispatchers.IO) {
            var live: HearingLabV2.Live? = null
            fun fallBack() {
                runCatching { live?.close() }
                live = null
                runOnUiThread {
                    if (generation == run && captureOn) {
                        useExperimental = false
                        liveExperimentalResult = getString(R.string.hearing_lab_live_fallback)
                    }
                }
            }
            try {
                if (experimentalLive) {
                    live = runCatching { hearingLabV2.openLive() }.getOrElse { fallBack(); null }
                }
                val options = commonOptions(RunningMode.AUDIO_STREAM).setResultListener { output ->
                    if (generation == run && captureOn) {
                        lastInference.set(SystemClock.elapsedRealtime())
                        val frames = SoundModelOutput.frames(output)
                        val now = SystemClock.elapsedRealtime()
                        val uptime = SystemClock.uptimeMillis()
                        for (frame in frames) {
                            val compared = comparison.compare(frame.scores, frame.elapsedTime(now, uptime), true)
                            metrics.heard(compared.after)
                            runOnUiThread { if (generation == run && captureOn) analysis = compared }
                        }
                    }
                }.setErrorListener { modelError.set(it.message ?: "Error de YAMNet") }.build()
                AudioClassifier.createFromOptions(this@SoundLabActivity, options).use { classifier ->
                    if (!captureOn || generation != run) return@use
                    val route = SoundRecordingRoute.open(this@SoundLabActivity, plan.source, plan.speaker,
                        preferred, plan.gain, plan.noise)
                    val recorder = route.recorder()
                    audioRecord = recorder
                    try {
                        if (!captureOn) return@use
                        val capture = SoundPcmCapture(recorder)
                        recorder.startRecording()
                        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Android no habilitó el micrófono." }
                        var previousRead = 0L
                        var largestGap = 0L
                        var routeInfo = ""
                        var lastRouteUpdate = 0L
                        var emptyReads = 0
                        lastInference.set(SystemClock.elapsedRealtime())
                        var sample: SampleRequest? = null
                        var candidate: FloatArray? = null
                        var candidateVolume = Double.NEGATIVE_INFINITY
                        var remainingBlocks = 0
                        while (captureOn && generation == run) {
                            modelError.get()?.let { error(it) }
                            val count = capture.read(recorder)
                            if (count <= 0) {
                                check(++emptyReads < 12) { "Micrófono sin muestras." }
                                SystemClock.sleep(120)
                                continue
                            }
                            emptyReads = 0
                            val now = SystemClock.elapsedRealtime()
                            if (previousRead > 0L) largestGap = maxOf(largestGap, now - previousRead)
                            previousRead = now
                            val levels = SoundLabLevel.measure(capture.pcm())
                            if (now - lastRouteUpdate >= 1500) {
                                routeInfo = route.report()
                                lastRouteUpdate = now
                            }
                            val currentRoute = routeInfo
                            metrics.add(levels, currentRoute)
                            val pcm = capture.pcm()
                            val bands = (1..4).map { part ->
                                val end = pcm.size * part / 4
                                LiveAudioSpectrum.fromPcm(pcm.copyOfRange(end - 1024, end)).bands
                            }
                            var finished: SampleRequest? = null
                            var features: FloatArray? = null
                            if (sample != null) {
                                if (levels.usable && levels.rmsDb > candidateVolume) {
                                    PersonalSoundFeatures.extract(pcm)?.let {
                                        candidate = it
                                        candidateVolume = levels.rmsDb
                                    }
                                }
                                if (--remainingBlocks == 0) {
                                    finished = sample
                                    features = candidate
                                    sample = null
                                }
                            } else {
                                requestedSample.get()?.let {
                                    sample = it
                                    candidate = null
                                    candidateVolume = Double.NEGATIVE_INFINITY
                                    remainingBlocks = 4
                                }
                            }
                            classifier.classifyAsync(capture.block(), capture.timestamp())
                            if (live != null) {
                                runCatching { live?.offer(pcm) }.onSuccess { result ->
                                    if (result != null) {
                                        val found = result.labels.joinToString { (name, score) -> "$name $score/100" }
                                            .ifBlank { getString(R.string.hearing_lab_no_matches) }
                                        runOnUiThread {
                                            if (generation == run && captureOn)
                                                liveExperimentalResult = getString(R.string.hearing_lab_live_result, found, result.medianMs)
                                        }
                                    }
                                }.onFailure { fallBack() }
                            }
                            val encoding = if (recorder.audioFormat == AudioFormat.ENCODING_PCM_16BIT)
                                "PCM 16-bit" else "PCM float"
                            val captureReport = getString(R.string.capture_format_report, recorder.sampleRate,
                                encoding, capture.samples(), largestGap)
                            runOnUiThread {
                                if (generation == run && captureOn) {
                                    format = captureReport
                                    routeDetails = currentRoute
                                    reading = levels
                                    spectrum = (spectrum + bands).takeLast(56)
                                    status = "Midiendo · ninguna grabación se conserva"
                                    if (finished != null) {
                                        if (requestedSample.compareAndSet(finished, null)) useSample(finished, features)
                                    }
                                }
                            }
                            check(!SoundRecoveryPolicy.isStalled(lastInference.get(), now)) { "YAMNet dejó de responder." }
                        }
                    } finally {
                        route.close()
                        audioRecord = null
                    }
                }
            } catch (failure: Exception) {
                runOnUiThread {
                    if (generation == run) {
                        captureOn = false
                        saveSummary()
                        listening = false
                        requestedSample.set(null)
                        status = failure.message ?: "Error al abrir el laboratorio."
                    }
                }
            } finally {
                runCatching { live?.close() }
            }
        }
    }

    private fun stopMicrophone() {
        if (!listening) return
        ++generation
        captureOn = false
        saveSummary()
        listening = false
        requestedSample.set(null)
        runCatching { audioRecord?.stop() }
        status = "Micrófono detenido."
    }

    private fun saveSummary() {
        currentMetrics?.summary(this)?.let { summaries = (listOf(it) + summaries).take(12) }
        currentMetrics = null
    }

    private fun commonOptions(mode: RunningMode) = SoundModelOutput.allScores(AudioClassifierOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("yamnet.tflite").build()).setRunningMode(mode))

    private data class ClipResult(val before: Map<String, Long>, val after: Map<String, Long>, val frame: SoundLabFrame?)

    private fun compareFile(pcm: FloatArray, label: String, sensitivity: Int): Pair<String, SoundLabFrame?> {
        val size = SoundModelOutput.WINDOW_SAMPLES
        val format = AudioData.AudioDataFormat.builder()
            .setNumOfChannels(1).setSampleRate(SoundAudioCapturePolicy.SAMPLE_RATE_HZ.toFloat()).build()
        AudioClassifier.createFromOptions(this, commonOptions(RunningMode.AUDIO_CLIPS).build()).use { classifier ->
            fun compare(hop: Int): ClipResult {
                val comparison = SoundLabComparison(sensitivity)
                val before = linkedMapOf<String, Long>()
                val after = linkedMapOf<String, Long>()
                var detail: SoundLabFrame? = null
                var bestScore = -1f
                val data = AudioData.create(format, size)
                val starts = (0..(pcm.size - size).coerceAtLeast(0) step hop).toMutableList()
                if (starts.last() + size < pcm.size) starts.add(starts.last() + hop)
                for (offset in starts) {
                    data.load(pcm.copyOfRange(offset, minOf(offset + size, pcm.size)).copyOf(size))
                    val raw = SoundModelOutput.frames(classifier.classify(data)).firstOrNull()?.scores ?: continue
                    val endMs = (offset + size).toLong() * 1000 / SoundAudioCapturePolicy.SAMPLE_RATE_HZ
                    val frame = comparison.compare(raw, endMs, true)
                    frame.before.forEach { before.putIfAbsent(it, endMs) }
                    frame.after.forEach { after.putIfAbsent(it, endMs) }
                    val expectedScore = SoundEvidence.fromRawScores(raw, true)[label]
                        ?: 0f
                    if (expectedScore > bestScore) { bestScore = expectedScore; detail = frame }
                }
                return ClipResult(before, after, detail)
            }
            val nonOverlap = compare(size)
            val overlap = compare(SoundModelOutput.OVERLAP_HOP_SAMPLES)
            val level = SoundLabLevel.measure(pcm)
            fun describe(name: String, results: Map<String, Long>): String {
                val hit = results[label]
                val other = results.keys.filterNot { it == label }
                return "$name · " + (hit?.let { "etiqueta encontrada a ${it} ms desde el inicio" }
                    ?: "etiqueta sin detectar") + ". Otras clases: " + other.joinToString().ifBlank { "ninguna" }
            }
            return listOf(
                "Etiqueta: $label · ${levelLabel(level)}",
                describe("4.40, sin superposición", nonOverlap.before),
                describe("4.41, sin superposición", nonOverlap.after),
                describe("4.41, ventanas superpuestas", overlap.after),
                "Los tiempos incluyen el llenado de ventana. Otras clases quedan sin verificar. La tabla muestra la ventana más informativa para la etiqueta."
            ).joinToString("\n\n") to overlap.frame
        }
    }

    private fun loadProfiles(): Map<String, List<FloatArray>> = runCatching {
        val saved = JSONObject(privateSounds.getString("profiles", "{}") ?: "{}")
        saved.keys().asSequence().take(15).associateWith { name ->
            val samples = saved.getJSONArray(name)
            (0 until minOf(samples.length(), PersonalSoundFeatures.maximumSamples)).mapNotNull { index ->
                val vector = samples.getJSONArray(index)
                if (vector.length() != PersonalSoundFeatures.dimensions) null
                else FloatArray(vector.length()) { vector.getDouble(it).toFloat() }
            }
        }
    }.getOrDefault(emptyMap())

    private fun saveProfiles(value: Map<String, List<FloatArray>>) {
        val json = JSONObject()
        value.forEach { (name, features) ->
            json.put(name, JSONArray().also { list ->
                features.forEach { vector -> list.put(JSONArray().also { row -> vector.forEach { row.put(it.toDouble()) } }) }
            })
        }
        privateSounds.edit().putString("profiles", json.toString()).apply()
        profiles = value
    }

    private fun useSample(request: SampleRequest, features: FloatArray?) {
        if (features == null) {
            learningFeedback = "Evidencia insuficiente. Repetí el sonido con suficiente volumen, sin saturar."
            return
        }
        when (request) {
            is SampleRequest.Teach -> {
                val existing = profiles[request.name].orEmpty()
                val samples = (existing + listOf(features)).takeLast(PersonalSoundFeatures.maximumSamples)
                saveProfiles(profiles + (request.name to samples))
                learningFeedback = "${request.name}: ${samples.size} muestras. " +
                    if (samples.size < PersonalSoundFeatures.minimumSamples) "Todavía hay evidencia insuficiente." else "Probá con otra grabación del mismo sonido. Podés guardar ejemplos a distintas distancias y con ruido moderado."
            }
            SampleRequest.Test -> {
                val match = PersonalSoundFeatures.match(features, profiles)
                learningFeedback = match?.let { "Coincidencia tentativa: $it" }
                    ?: "Evidencia insuficiente para reconocer un sonido aprendido."
            }
        }
    }

    private fun requestSample(sample: SampleRequest) {
        if (!listening) {
            learningFeedback = "Iniciá el micrófono y volvé a tocar el botón."
            return
        }
        if (requestedSample.compareAndSet(null, sample)) learningFeedback = "Hacé el sonido ahora."
    }

    private fun cancelSampleOf(name: String) {
        requestedSample.updateAndGet { request ->
            if (request is SampleRequest.Teach && request.name == name) null else request
        }
    }

    @Composable
    private fun LabContent() {
        var expected by rememberSaveable { mutableStateOf("POSIBLE TIMBRE DE PUERTA") }
        var expectedMenu by remember { mutableStateOf(false) }
        var sensitivityMenu by remember { mutableStateOf(false) }
        var name by rememberSaveable { mutableStateOf("") }
        var renaming by rememberSaveable { mutableStateOf<String?>(null) }
        var removing by rememberSaveable { mutableStateOf<String?>(null) }
        var rawExpanded by rememberSaveable { mutableStateOf(false) }
        val activeAnalysis = analysis
        var routeOptions by rememberSaveable { mutableStateOf(false) }
        val devices = remember(routeOptions, listening) {
            getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_INPUTS).orEmpty().toList()
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { finish() }) { Text("‹ Volver") }
                NeonLogo(stringResource(R.string.brand_logo_asset), Modifier.width(100.dp).padding(top = 6.dp))
            }
            Text("Laboratorio de sonidos", color = yellow, fontFamily = graffiti, fontSize = 25.sp)
            Row {
                TextButton(onClick = { page = 0 }, modifier = Modifier.weight(1f)) {
                    Text("Diagnóstico", color = if (page == 0) cyan else Color.White)
                }
                TextButton(onClick = { page = 1 }, modifier = Modifier.weight(1f)) {
                    Text("Enseñar un sonido", color = if (page == 1) cyan else Color.White)
                }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp)) {
                item {
                    Text(status)
                    if (liveExperimentalResult.isNotBlank()) Text(liveExperimentalResult, color = cyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::toggleMicrophone, enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (listening) "Detener micrófono" else "Medir micrófono")
                        }
                        if (!listening && !busy && status.startsWith("La escucha continua")) {
                            TextButton(onClick = {
                                startService(Intent(this@SoundLabActivity, AuroraSoundMonitorService::class.java)
                                    .setAction(AuroraSoundMonitorService.STOP))
                                status = "Se solicitó detener la escucha. Tocá Medir micrófono."
                            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Detener escucha") }
                        }
                    }
                }
                if (page == 0) {
                    item {
                        if (format.isNotBlank()) Text(format, style = MaterialTheme.typography.bodySmall)
                        reading?.let { Text(levelLabel(it), color = cyan) }
                        if (routeDetails.isNotBlank()) Text(routeDetails, style = MaterialTheme.typography.bodySmall)
                        Text("dBFS digitales. El espectro indica intensidad relativa por frecuencia.",
                            style = MaterialTheme.typography.bodySmall)
                        SpectrumHistory(spectrum)
                    }
                    item {
                        TextButton(onClick = { routeOptions = !routeOptions }) { Text(stringResource(R.string.capture_lab_title)) }
                        if (routeOptions) LabCaptureControls(this@SoundLabActivity, capturePlan, !listening && !busy,
                            devices, expectedLabels) { capturePlan = it }
                        if (summaries.isNotEmpty()) {
                            Text(stringResource(R.string.capture_comparison_session), color = yellow)
                            summaries.forEach { summary ->
                                Text(summary, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    item {
                        Text("Comparar con un WAV etiquetado", color = yellow, style = MaterialTheme.typography.titleMedium)
                        Text("WAV PCM 16 bits, mono o estéreo, hasta 20 s y 8 MiB. AURORA no guarda el archivo.")
                        Text(stringResource(R.string.hearing_lab_scope), style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !listening && !busy, onClick = {
                            importHearingModel.launch(arrayOf("application/zip", "application/octet-stream"))
                        }) { Text(stringResource(R.string.hearing_lab_import)) }
                        if (experimentalInstalled) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = useExperimental, onCheckedChange = { useExperimental = it },
                                    enabled = !listening && !busy)
                                Text(stringResource(if (useExperimental) R.string.hearing_lab_v2 else R.string.hearing_lab_original),
                                    modifier = Modifier.padding(start = 8.dp))
                            }
                            TextButton(enabled = !listening && !busy, onClick = {
                                hearingLabV2.remove()
                                useExperimental = false
                                experimentalInstalled = false
                            }) { Text(stringResource(R.string.hearing_lab_remove)) }
                        }
                        Box {
                            TextButton(onClick = { sensitivityMenu = true }, enabled = !listening && !busy) {
                                Text("Sensibilidad · ${sensitivityNames[sensitivity]}")
                            }
                            DropdownMenu(expanded = sensitivityMenu, onDismissRequest = { sensitivityMenu = false }) {
                                sensitivityNames.forEachIndexed { index, label ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = {
                                        sensitivity = index; sensitivityMenu = false
                                    })
                                }
                            }
                        }
                        Box {
                            TextButton(onClick = { expectedMenu = true }, enabled = !busy) { Text(expected) }
                            DropdownMenu(expanded = expectedMenu, onDismissRequest = { expectedMenu = false }) {
                                expectedLabels.forEach { label ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { expected = label; expectedMenu = false })
                                }
                            }
                        }
                        Button(onClick = { fileLabel = expected; fileSensitivity = sensitivity
                            fileExperimental = useExperimental; selectWav.launch("audio/*") },
                            enabled = !listening && !busy && microphoneJob?.isCompleted != false,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(if (busy) "Analizando…" else "Elegir WAV") }
                        if (fileResult.isNotBlank()) Text(fileResult, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (activeAnalysis != null) {
                        item {
                            Text("Puntuaciones originales · ${activeAnalysis.classes.size}/521", color = yellow)
                            Text("4.40: ${activeAnalysis.before.joinToString().ifBlank { "sin evento" }}")
                            Text("4.41: ${activeAnalysis.after.joinToString().ifBlank { "sin evento" }}")
                            Text("Hipótesis en pantalla: ${activeAnalysis.visible.joinToString().ifBlank { "ninguna" }}")
                            Text("Las puntuaciones del modelo no son probabilidades calibradas.",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { rawExpanded = !rawExpanded }) {
                                Text(if (rawExpanded) "Mostrar 8 primeras" else "Mostrar todas las categorías")
                            }
                        }
                        items(if (rawExpanded) activeAnalysis.classes else activeAnalysis.classes.take(8),
                            key = { "raw-${it.original}" }) { row ->
                            Text("${row.original} · ${String.format(Locale.ROOT, "%.4f", row.score)}", color = cyan)
                            Text("4.40 · ${row.previous}\n4.41 · ${row.revised}",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    item {
                        Text("Guardamos sólo características acústicas en este teléfono. Hacé el sonido varias veces en condiciones distintas y probalo con una muestra nueva.")
                        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(),
                            label = { Text(if (renaming == null) "Nombre del sonido" else "Editar nombre") }, singleLine = true)
                        val cleanName = name.trim()
                        val editing = renaming
                        if (editing != null) {
                            Button(enabled = cleanName.isNotBlank() && (cleanName == editing || cleanName !in profiles),
                                onClick = {
                                    cancelSampleOf(editing)
                                    val samples = profiles[editing].orEmpty()
                                    saveProfiles(profiles - editing + (cleanName to samples))
                                    renaming = null; name = ""
                                }) { Text("Guardar nombre") }
                            TextButton(onClick = { renaming = null; name = "" }) { Text("Cancelar") }
                        } else {
                            Button(enabled = cleanName.isNotBlank() && (cleanName in profiles || profiles.size < 15),
                                onClick = { requestSample(SampleRequest.Teach(cleanName)) },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text("Tomar una muestra") }
                            TextButton(onClick = { requestSample(SampleRequest.Test) },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text("Probar reconocimiento") }
                        }
                        if (learningFeedback.isNotBlank()) Text(learningFeedback, color = cyan)
                    }
                    items(profiles.entries.toList(), key = { "profile-${it.key}" }) { entry ->
                        Text("${entry.key} · ${entry.value.size} muestras", color = yellow)
                        Row {
                            TextButton(onClick = { renaming = entry.key; name = entry.key }) { Text("Editar") }
                            TextButton(onClick = { name = entry.key; renaming = null }) { Text("Añadir muestras") }
                            TextButton(onClick = { removing = entry.key }) { Text("Eliminar") }
                        }
                    }
                }
            }
            SoundApproximationNotice(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        }
        val target = removing
        if (target != null) AlertDialog(onDismissRequest = { removing = null },
            title = { Text("Eliminar $target") }, text = { Text("Se borrarán las características aprendidas.") },
            confirmButton = { TextButton(onClick = {
                cancelSampleOf(target)
                saveProfiles(profiles - target)
                removing = null
            }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } })
    }

    private fun levelLabel(level: SoundLabLevel) = String.format(Locale.ROOT,
        "RMS %.1f dBFS · pico %.1f dBFS · %d/%d muestras al límite",
        level.rmsDb, level.peakDb, level.clipped, level.samples)

    companion object {
        private val sensitivityNames = listOf("Alta", "Equilibrada", "Precisa")
        private val expectedLabels = listOf(
            "POSIBLE TIMBRE DE PUERTA", "POSIBLES GOLPES EN UNA PUERTA", "POSIBLES GOLPES O IMPACTOS",
            "POSIBLE PORTAZO", "POSIBLE PERRO LADRANDO", "POSIBLE ALARMA O PITIDO",
            "POSIBLE ALARMA DE INCENDIO", "POSIBLE SIRENA", "POSIBLE BOCINA", "POSIBLE LLANTO",
            "POSIBLE TELÉFONO", "POSIBLE ROTURA O IMPACTO", "POSIBLE CONVERSACIÓN",
            "POSIBLE VOZ HUMANA", "POSIBLE AGUA"
        )
    }
}

@Composable
private fun SpectrumHistory(history: List<FloatArray>) {
    if (history.isEmpty()) return
    Canvas(Modifier.fillMaxWidth().height(102.dp).semantics {
        contentDescription = "Espectrograma. Tiempo de izquierda a derecha. Frecuencia en vertical, de 80 Hz a 7,2 kHz."
    }) {
        val width = size.width / 56
        val height = size.height / LiveAudioSpectrum.BANDS
        history.forEachIndexed { column, bands ->
            bands.forEachIndexed { band, level ->
                val tint = if (level < .5f) lerp(Color(0xFF10131B), cyan, level * 2)
                    else lerp(cyan, magenta, (level - .5f) * 2)
                drawRect(tint, Offset(column * width, (LiveAudioSpectrum.BANDS - 1 - band) * height),
                    Size(width, height))
            }
        }
    }
}

package com.despertadorflash

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

class SignTranslatorActivity : ComponentActivity() {
    companion object {
        const val REVIEW_SEND = "com.despertadorflash.REVIEW_SEND"
        const val PICK_ACTION = "com.despertadorflash.PICK_SIGN_ACTION"
        const val PICK_TEXT = "com.despertadorflash.PICK_SIGN_TEXT"
        const val SIGN_TEXT = "com.despertadorflash.SIGN_TEXT"
    }
    private enum class SignMode { RECOGNIZE, TEACH, DICTIONARY }

    private var mode by mutableStateOf(SignMode.RECOGNIZE)
    private var requestedRecording: String? = null
    private var recordingJob: Job? = null
    private var arming by mutableStateOf<String?>(null)
    private var captureReport by mutableStateOf(SignCaptureReport(0, 0))
    private var sampleDiagnostic by mutableStateOf("")
    private var storeDiagnostic by mutableStateOf("")
    private var pendingCounts by mutableStateOf<Map<String, Int>>(emptyMap())
    private var practiceLabel by mutableStateOf<String?>(null)
    private var practiceValue by mutableStateOf("")
    private var alphabetUnavailable by mutableStateOf(false)
    private var hypothesis by mutableStateOf<String?>(null)
    private var confirmedSign by mutableStateOf<String?>(null)
    private var confidence by mutableStateOf<Boolean?>(null)
    private val pickAction get() = intent.getBooleanExtra(PICK_ACTION, false)
    private val pickText get() = intent.getBooleanExtra(PICK_TEXT, false)
    private val aslWide by lazy { AslOpenVocabulary(this) }
    private val asl by lazy { AslSignPackage.load(this) }
    private val alphabet by lazy { AslAlphabet.load(this) }
    private val session by lazy { SignSession(listOfNotNull(asl, alphabet, aslWide.takeIf { it.installed }), PrivateSignDictionary(this)) }
    private var recognitionChoice = SignLanguageId.PERSONAL
    private val formatter = SignDraft()
    private var camera by mutableStateOf<SignCamera?>(null)
    private var frontCamera by mutableStateOf(true)
    private var metrics by mutableStateOf<SignCameraMetrics?>(null)
    private var hands by mutableStateOf<Boolean?>(null)
    private var handCount by mutableIntStateOf(0)
    private var handTracks by mutableStateOf(emptyList<FloatArray>())
    private var matched by mutableStateOf(false)
    private var selectedLanguage by mutableStateOf(SignLanguageId.PERSONAL)
    private var takingSample by mutableStateOf(false)
    private var labels by mutableStateOf<Map<String,Int>>(emptyMap())
    private var favorites by mutableStateOf<List<String>>(emptyList())
    private var libraryBusy by mutableStateOf(false)
    private var alternatives by mutableStateOf<List<String>>(emptyList())
    private var corrections by mutableStateOf<List<String>>(emptyList())
    private var undoAvailable by mutableStateOf(false)
    private var feedback by mutableStateOf("")
    private var cameraError by mutableStateOf("")
    private var draft by mutableStateOf("")
    private var fullText by mutableStateOf(false)
    private var tts: TextToSpeech? = null
    private var voiceReady = false
    private var voicePending: String? = null

    private var importBusy by mutableStateOf(false)
    private val importAsl = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || importBusy) return@registerForActivityResult
        stopCapture()
        importBusy = true
        lifecycleScope.launch {
            val installed = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use(aslWide::install)
                        ?: error("No se pudo abrir el archivo")
                }
            }.isSuccess
            importBusy = false
            toast(if (installed) R.string.sign_asl250_install_ok else R.string.sign_asl250_install_error)
            if (installed) recreate()
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val entry = requestedRecording
        requestedRecording = null
        if (granted) {
            startCapture()
            if (entry != null && mode == SignMode.TEACH) armRecording(entry)
        } else cameraError = getString(R.string.sign_camera_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        refreshLibrary()
        recognitionChoice = when {
            pickAction -> SignLanguageId.PERSONAL
            alphabet != null -> SignLanguageId.ALPHABET_PERSONAL
            pickText && asl != null -> SignLanguageId.COMBINED
            else -> SignLanguageId.PERSONAL
        }
        session.select(recognitionChoice)
        selectedLanguage = recognitionChoice
        if (!session.storageAvailable) feedback = getString(R.string.sign_storage_load_error)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan, secondary = yellow, tertiary = magenta,
                background = androidx.compose.ui.graphics.Color.Black, surface = nearBlack, onPrimary = nearBlack)) {
                Surface(Modifier.fillMaxSize()) { Translator() }
            }
        }
    }

    override fun onPause() {
        stopCapture()
        voicePending = null
        tts?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        stopCapture()
        asl?.close()
        alphabet?.close()
        aslWide.close()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        stopCapture()
        super.onConfigurationChanged(newConfig)
    }

    private fun toggleCapture() {
        if (camera != null) stopCapture()
        else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCapture()
        else permission.launch(Manifest.permission.CAMERA)
    }

    private fun startCapture() {
        if (camera != null || fullText || isFinishing) return
        val generation = session.resetSignal()
        feedback = ""
        cameraError = ""
        hands = null
        handCount = 0
        handTracks = emptyList()
        hypothesis = null
        confirmedSign = null
        matched = false
        metrics = null
        camera = SignCamera(this, session, generation, ::showObservation) {
            if (takingSample) finishRecording()
            stopCapture()
            cameraError = it
        }
    }

    private fun stopCapture() {
        recordingJob?.cancel()
        recordingJob = null
        arming = null
        confidence = null
        val previous = camera
        camera = null
        previous?.close()
        session.resetSignal()
        hands = null
        handCount = 0
        handTracks = emptyList()
        hypothesis = null
        confirmedSign = null
        matched = false
        metrics = null
        takingSample = false
        alternatives = emptyList()
        if (feedback == getString(R.string.sign_preparing_sample) || feedback == getString(R.string.sign_recording_sample)) feedback = ""
    }

    private fun exchangeCamera() {
        val wasActive = camera != null
        stopCapture()
        frontCamera = !frontCamera
        if (wasActive) startCapture()
    }

    private var sampleLabel = ""

    private fun showObservation(observation: SignObservation, currentMetrics: SignCameraMetrics?, tracks: List<FloatArray>) {
        hands = observation.hands
        if (!alphabetUnavailable && alphabet?.failed == true) alphabetUnavailable = true
        handCount = observation.handCount
        handTracks = tracks
        arming?.let { beginRecording(it) }
        if (takingSample) captureReport = session.captureReport()
        if (!observation.hands) {
            hypothesis = null
            confirmedSign = null
            matched = false
            confidence = null
        } else observation.matched?.let {
            hypothesis = observation.hypothesis
            if (confirmedSign != hypothesis) confirmedSign = null
            matched = it
            confidence = it
        }
        if (currentMetrics != null) metrics = currentMetrics
        if (observation.phase == SignSamplePhase.RECORD) feedback = getString(R.string.sign_recording_sample)
        if (!observation.hands) alternatives = emptyList()
        observation.options?.let { alternatives = if (observation.matched == false) it else emptyList() }
        if (mode != SignMode.RECOGNIZE) return
        observation.token?.let { token ->
            confirmedSign = token
            corrections = observation.options.orEmpty().filterNot { it == token }
            val target = practiceLabel
            if (target == null) appendSign(token)
            else {
                practiceValue = token
                feedback = getString(if (token == target) R.string.sign_practice_correct
                    else R.string.sign_practice_other, token)
            }
        }
    }

    private fun appendSign(text: String) {
        val updated = formatter.append(draft, text)
        undoAvailable = updated != draft
        draft = updated
    }

    private fun edited(value: String) {
        draft = value.take(4000)
        formatter.edited()
        corrections = emptyList()
        alternatives = emptyList()
        undoAvailable = false
    }

    private fun refreshLibrary() {
        labels = session.labels()
        favorites = session.favorites()
    }

    private fun writeLibrary(action: () -> Boolean) {
        if (libraryBusy || takingSample) return
        libraryBusy = true
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { action() }
            refreshLibrary()
            feedback = if (saved) "" else getString(R.string.sign_storage_error)
            libraryBusy = false
        }
    }

    private fun updatePending(label: String) {
        val count = session.pendingCount(label)
        pendingCounts = if (count == 0) pendingCounts - label else pendingCounts + (label to count)
    }

    private fun teach(label: String) {
        if (camera == null) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestedRecording = label
                permission.launch(Manifest.permission.CAMERA)
                return
            }
            startCapture()
        }
        armRecording(label)
    }

    private fun armRecording(label: String) {
        if (camera == null) return
        captureReport = SignCaptureReport(0, 0)
        sampleDiagnostic = ""
        if (hands != null) {
            beginRecording(label)
        } else {
            arming = label
            feedback = "Esperando el primer cuadro del detector de manos…"
            recordingJob = lifecycleScope.launch {
                delay(12000)
                stopCapture()
                cameraError = "La cámara y el detector no entregaron ningún cuadro. Volvé a abrir la cámara."
            }
        }
    }

    private fun beginRecording(label: String) {
        arming = null
        recordingJob?.cancel()
        if (!session.teach(label, staged = true, manual = true)) {
            feedback = "No se inició la captura. Revisá el nombre y el estado del diccionario."
            sampleDiagnostic = feedback
            return
        }
        sampleLabel = label
        takingSample = true
        feedback = getString(R.string.sign_recording_sample)
        recordingJob = lifecycleScope.launch {
            delay(15000)
            finishRecording()
        }
    }

    private fun finishRecording() {
        recordingJob?.cancel()
        recordingJob = null
        if (arming != null) {
            arming = null
            feedback = "Captura cancelada mientras se preparaba el detector."
            sampleDiagnostic = feedback
            return
        }
        captureReport = session.captureReport()
        val result = session.finishManualSample()
        takingSample = false
        updatePending(sampleLabel)
        feedback = getString(when (result) {
            SignSampleResult.STAGED, SignSampleResult.SAVED -> R.string.sign_sample_staged
            SignSampleResult.NO_HANDS -> R.string.sign_reject_no_hands
            SignSampleResult.HAND_OUT_OF_FRAME -> R.string.sign_reject_outside
            SignSampleResult.INTERRUPTED_TRACKING -> R.string.sign_reject_interrupted
            SignSampleResult.TOO_BRIEF -> R.string.sign_reject_duration
            SignSampleResult.TOO_FEW_FRAMES -> R.string.sign_reject_frames
            SignSampleResult.VOCABULARY_FULL -> R.string.sign_vocab_limit
            SignSampleResult.STORAGE_FAILURE -> R.string.sign_storage_error
            SignSampleResult.CAMERA_NOT_READY, null -> R.string.sign_reject_camera
        })
        sampleDiagnostic = feedback
    }

    private fun saveTeaching(label: String) {
        if (libraryBusy || takingSample) return
        libraryBusy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { session.saveAndVerify(label) }
            refreshLibrary()
            updatePending(label)
            storeDiagnostic = when (result) {
                SignSaveResult.NO_SAMPLE -> "No hay una muestra lista para guardar."
                SignSaveResult.STORAGE_FAILURE -> "Falló la escritura local. La muestra sigue lista para reintentar."
                SignSaveResult.READBACK_FAILURE -> "Falló la lectura de comprobación. La muestra sigue lista para reintentar."
                SignSaveResult.NEEDS_PRACTICE -> "Guardada y recuperada. La comparación fue ambigua. Tocá PROBAR SEÑA."
                SignSaveResult.VERIFIED -> "Guardada, recuperada y reconocida en la comprobación local. Tocá PROBAR SEÑA para una nueva captura."
            }
            feedback = storeDiagnostic
            libraryBusy = false
        }
    }

    private fun speak(text: String) {
        OpeningAudio.stop()
        if (voiceReady) {
            if (tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aurora-señas") == TextToSpeech.ERROR)
                toast(R.string.sign_local_voice_unavailable)
            return
        }
        voicePending = text
        if (tts != null) {
            toast(R.string.sign_local_voice_loading)
            return
        }
        tts = TextToSpeech(applicationContext) { code ->
            runOnUiThread {
                val engine = tts ?: return@runOnUiThread
                val locale = Locale.getDefault()
                val local = if (code == TextToSpeech.SUCCESS) engine.voices.orEmpty().firstOrNull {
                    it.locale.language == locale.language && !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
                } else null
                voiceReady = local != null && engine.setVoice(local) == TextToSpeech.SUCCESS
                val queued = voicePending
                voicePending = null
                if (voiceReady && queued != null) speak(queued)
                if (!voiceReady) {
                    engine.shutdown()
                    tts = null
                    if (queued != null) toast(R.string.sign_local_voice_unavailable)
                }
            }
        }
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.sign_share))) }
            .onFailure { toast(R.string.sign_share_unavailable) }
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun changeFullText(show: Boolean) {
        stopCapture()
        fullText = show
        requestedOrientation = if (show) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    @Composable
    private fun Translator() {
        if (fullText) {
            BackHandler { changeFullText(false) }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { changeFullText(false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.sign_full_close))
                }
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Text(draft, fontSize = 38.sp, lineHeight = 44.sp, color = yellow, textAlign = TextAlign.Center)
                }
                Warning()
            }
            return
        }
        var advanced by remember { mutableStateOf(false) }
        var languageMenu by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        var guidesOpen by remember { mutableStateOf(false) }
        var vocabularyOpen by remember { mutableStateOf(false) }
        var managing by remember { mutableStateOf<String?>(null) }
        var label by remember { mutableStateOf("") }
        var sharing by remember { mutableStateOf<String?>(null) }
        var diagnostics by remember { mutableStateOf(false) }
        var packageManagerOpen by remember { mutableStateOf(false) }
        if (packageManagerOpen) SignPackagesDialog { packageManagerOpen = false }
        val feed = camera
        val scroll = rememberScrollState()
        val uiScope = rememberCoroutineScope()
        LaunchedEffect(feed, diagnostics) { feed?.diagnostics = diagnostics }
        val trained = labels.count { it.value >= PersonalSignPackage.samplesRequired }
        val entry = label.trim()
        val buffered = pendingCounts[entry] ?: 0
        val attempts = (labels[entry] ?: 0) + buffered
        val teaching = mode == SignMode.TEACH
        fun selectMode(next: SignMode) {
            if (mode == next && practiceLabel == null) return
            stopCapture()
            practiceLabel = null
            practiceValue = ""
            feedback = ""
            if (next != SignMode.DICTIONARY) {
                selectedLanguage = if (next == SignMode.TEACH) SignLanguageId.PERSONAL else recognitionChoice
                session.select(selectedLanguage)
            }
            mode = next
            uiScope.launch { scroll.scrollTo(0) }
        }
        fun practice(text: String) {
            selectMode(SignMode.RECOGNIZE)
            stopCapture()
            session.select(SignLanguageId.PERSONAL)
            selectedLanguage = SignLanguageId.PERSONAL
            practiceValue = ""
            practiceLabel = text
            toggleCapture()
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 13.dp)) {
            NeonHeader(stringResource(R.string.sign_open), ::finish)
            if (!pickAction) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { selectMode(SignMode.RECOGNIZE) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = mode == SignMode.RECOGNIZE }) {
                    Text(stringResource(R.string.sign_recognize_mode), color = cyan)
                }
                TextButton(onClick = { selectMode(SignMode.DICTIONARY) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = mode == SignMode.DICTIONARY }) {
                    Text(stringResource(R.string.sign_dictionary_mode), color = cyan)
                }
            }
            if (teaching) {
                val active = takingSample || arming != null
                val unavailable = when {
                    active -> null
                    libraryBusy -> R.string.sign_record_busy
                    !session.storageAvailable -> R.string.sign_storage_load_error
                    entry.isBlank() -> R.string.sign_record_enter_meaning
                    !session.canTeach(entry) -> R.string.sign_vocab_limit
                    else -> null
                }
                SignAction(if (active) R.string.sign_stop_recording else R.string.sign_record, Color(0xFFFF526B),
                    enabled = unavailable == null, recording = true) {
                    focus.clearFocus()
                    if (active) finishRecording() else teach(entry)
                }
                if (active) Text(feedback.ifBlank { stringResource(R.string.sign_recording_sample) },
                    color = Color(0xFFFF657D), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                unavailable?.let { Text(stringResource(it), color = yellow, style = MaterialTheme.typography.bodySmall) }
            }

            Column(Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sign_beta_label), color = yellow,
                    style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.sign_beta_notice), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp))
                if (mode != SignMode.DICTIONARY) {
                    if (!teaching) SignAction(if (feed == null) R.string.sign_start_recognizing else R.string.sign_stop,
                        cyan, enabled = !takingSample, onClick = ::toggleCapture)
                    if (!teaching && selectedLanguage in setOf(SignLanguageId.ASL_ALPHABET, SignLanguageId.ALPHABET_PERSONAL)) {
                        Text(stringResource(signLanguageLabel(selectedLanguage)), color = cyan,
                            style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (alphabetUnavailable) R.string.sign_alphabet_error else R.string.sign_alphabet_help),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    practiceLabel?.let { target ->
                        Text(stringResource(R.string.sign_practice_target, target), color = cyan)
                        if (practiceValue.isNotBlank()) {
                            Text(stringResource(R.string.sign_practice_recognized, practiceValue), color = yellow,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                    }
                    if (!teaching && !pickAction) SignAction(R.string.sign_teach_mode, Color(0xFFC593FF)) { selectMode(SignMode.TEACH) }
                    if (teaching) {
                        if (feed == null && !takingSample && arming == null) {
                        SignAction(R.string.sign_test_hands, cyan, onClick = ::toggleCapture)
                    }
                    Text(stringResource(R.string.sign_teach_help), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(label, { label = it.take(SignDictionary.maxText) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.sign_teach_meaning)) },
                            textStyle = MaterialTheme.typography.titleLarge, enabled = !takingSample && !libraryBusy, maxLines = 3)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(3) { index ->
                                val ready = attempts > index
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                                    color = if (ready) Color(0xFF174C3B) else Color(0xFF232233)) {
                                    Text(stringResource(if (ready) R.string.sign_indicator_ready else R.string.sign_indicator_pending,
                                        index + 1), modifier = Modifier.padding(8.dp),
                                        color = Color.White, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (buffered > 0) TextButton(onClick = {
                            session.removePending(entry, buffered - 1)
                            updatePending(entry)
                            feedback = getString(R.string.sign_sample_retry)
                        }, enabled = !takingSample && !libraryBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.sign_repeat_latest))
                        }
                        SignAction(R.string.sign_save_dictionary, Color(0xFF53E6A4),
                            enabled = buffered > 0 && arming == null && !takingSample && !libraryBusy) {
                            focus.clearFocus()
                            saveTeaching(entry)
                        }
                        if (entry in labels && buffered == 0 && !takingSample) {
                            SignAction(R.string.sign_try_saved, cyan, enabled = !libraryBusy) { practice(entry) }
                        }
                        if (feedback.isNotBlank() && !takingSample) Text(feedback,
                            color = if (feedback.startsWith("Guardada")) Color(0xFF53E6A4) else yellow,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (!teaching && !pickAction) TextButton(onClick = { advanced = !advanced },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (advanced) R.string.sign_hide_options else R.string.sign_show_options))
                    }
                    if (!teaching && advanced) {
                        Text(stringResource(R.string.sign_lsa_availability), style = MaterialTheme.typography.bodyMedium)
                        if (!teaching && !pickAction) Box {
                            TextButton(onClick = { languageMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.sign_language_option, stringResource(signLanguageLabel(selectedLanguage))))
                            }
                            DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                                session.packages.forEach { pack ->
                                    DropdownMenuItem(text = { Text(stringResource(signLanguageLabel(pack.language))) },
                                        onClick = {
                                            if (selectedLanguage != pack.language) {
                                                stopCapture()
                                                practiceLabel = null
                                                practiceValue = ""
                                                feedback = ""
                                                recognitionChoice = pack.language
                                                session.select(pack.language)
                                                selectedLanguage = pack.language
                                            }
                                            languageMenu = false
                                        })
                                }
                            }
                        }
                        if (!teaching) TextButton(onClick = { stopCapture(); packageManagerOpen = true },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.sign_packages_title))
                        }
                        if (!teaching && !pickText) {
                            Text(stringResource(R.string.sign_asl250_install_help), style = MaterialTheme.typography.bodySmall)
                            if (aslWide.installed) {
                                TextButton(onClick = {
                                    stopCapture()
                                    aslWide.remove()
                                    recreate()
                                }, enabled = !importBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.sign_asl250_remove))
                                }
                            } else TextButton(onClick = {
                                importAsl.launch(arrayOf("application/octet-stream", "*/*"))
                            }, enabled = !importBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.sign_asl250_install))
                            }
                        }
                        val scope = if (selectedLanguage in setOf(SignLanguageId.ASL_ALPHABET, SignLanguageId.ALPHABET_PERSONAL))
                            stringResource(R.string.sign_alphabet_letters)
                        else if (selectedLanguage == SignLanguageId.ASL250)
                            stringResource(R.string.sign_asl250_scope)
                        else if (selectedLanguage == SignLanguageId.COMBINED)
                            stringResource(R.string.sign_combined_scope)
                        else if (selectedLanguage == SignLanguageId.ASL)
                            stringResource(R.string.sign_asl_scope, asl?.vocabulary ?: 0)
                        else stringResource(R.string.sign_no_language)
                        Text(scope, style = MaterialTheme.typography.bodySmall)
                        if (selectedLanguage == SignLanguageId.ASL250) {
                            TextButton(onClick = { stopCapture(); vocabularyOpen = true },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sign_asl250_vocabulary)) }
                        }
                        if (!teaching && selectedLanguage in setOf(SignLanguageId.ASL, SignLanguageId.COMBINED)) {
                            Text(stringResource(R.string.sign_asl_vocabulary, asl?.knownSigns.orEmpty().joinToString(", ")),
                                color = cyan)
                            TextButton(onClick = { guidesOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.sign_visual_guides))
                            }
                        }
                    }

                    val shape = RoundedCornerShape(16.dp)
                    Box(Modifier.fillMaxWidth().height(210.dp).clip(shape).background(nearBlack)
                        .border(1.dp, cyan.copy(alpha = .55f), shape), contentAlignment = Alignment.Center) {
                        if (feed != null) {
                            key(feed) {
                                val view = remember {
                                    PreviewView(this@SignTranslatorActivity).apply {
                                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                        scaleType = PreviewView.ScaleType.FIT_CENTER
                                    }
                                }
                                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                                HandTrackingOverlay(handTracks, Modifier.matchParentSize())
                                LaunchedEffect(feed) { feed.attach(view, frontCamera) }
                            }
                        } else Text(stringResource(R.string.sign_camera_closed), style = MaterialTheme.typography.labelLarge)
                    }
                    TextButton(onClick = ::exchangeCamera, enabled = !takingSample,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (frontCamera) R.string.sign_camera_back else R.string.sign_camera_front))
                    }
                    if (cameraError.isNotBlank()) Text(cameraError, color = yellow)
                    if (feed != null && hands != null) Text(
                        if (handCount == 0) stringResource(R.string.sign_no_hands)
                        else stringResource(R.string.sign_hand_count, handCount),
                        color = if (handCount > 0) cyan else yellow,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (feed != null && !teaching) {
                        val status = if (hands == null) R.string.sign_camera_loading
                            else if (hands == false && selectedLanguage == SignLanguageId.PERSONAL) R.string.sign_reject_outside
                            else if (hands == false) R.string.sign_camera_position
                            else if (confidence == null || (selectedLanguage == SignLanguageId.PERSONAL && trained == 0)) R.string.sign_pose_only
                            else if (matched) R.string.sign_confidence_accepted else R.string.sign_low_confidence
                        Text(stringResource(status), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!teaching) hypothesis?.let { guess ->
                        val confirmed = confirmedSign == guess
                        Text(stringResource(if (confirmed) R.string.sign_confirmed else R.string.sign_hypothesis, guess),
                            color = if (confirmed) cyan else yellow,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
                if (!teaching && feedback.isNotBlank()) Text(feedback, color = yellow,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (trained > 0) Text(stringResource(R.string.sign_assigned, trained), color = cyan)
                if (mode != SignMode.DICTIONARY) {
                    OutlinedTextField(draft, ::edited, Modifier.fillMaxWidth(), readOnly = pickAction,
                        label = { Text(stringResource(R.string.sign_text)) },
                        minLines = 3, maxLines = 6, textStyle = MaterialTheme.typography.headlineSmall)
                    if (pickText) SignAction(if (pickAction) R.string.assistant_use_action else R.string.assistant_use_signs, cyan, enabled = draft.isNotBlank()) {
                        setResult(RESULT_OK, Intent().putExtra(SIGN_TEXT, draft.trim()))
                        finish()
                    }
                    if (pickText && !pickAction) TextButton(enabled = draft.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            setResult(RESULT_OK, Intent().putExtra(SIGN_TEXT, draft.trim()).putExtra(REVIEW_SEND, true))
                            finish()
                        }) { Text(stringResource(R.string.assistant_review_send)) }
                    if (!pickAction && alternatives.isNotEmpty()) Choices(R.string.sign_alternatives, alternatives) {
                        corrections = emptyList()
                        appendSign(it)
                        alternatives = emptyList()
                    }
                    if (!pickAction && corrections.isNotEmpty()) Choices(R.string.sign_corrections, corrections) {
                        draft = formatter.replaceLast(draft, it)
                        corrections = corrections.filterNot { choice -> choice == it }
                    }
                    if (undoAvailable) TextButton(onClick = { edited(formatter.undo(draft)) }) {
                        Text(stringResource(R.string.sign_undo))
                    }
                    if (!pickAction) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        FilledTonalButton(onClick = { speak(draft) }, enabled = draft.isNotBlank()) {
                            NeonSpeakerIcon(cyan, Modifier.size(20.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.sign_speak))
                        }
                        FilledTonalButton(onClick = {
                            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                                ClipData.newPlainText(getString(R.string.sign_text), draft))
                            toast(R.string.sign_copied)
                        }, enabled = draft.isNotBlank()) { Text(stringResource(R.string.sign_copy)) }
                    }
                    if (!pickAction) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        FilledTonalButton(onClick = { sharing = draft }, enabled = draft.isNotBlank()) {
                            Text(stringResource(R.string.sign_share))
                        }
                        FilledTonalButton(onClick = { edited("") }, enabled = draft.isNotEmpty()) {
                            Text(stringResource(R.string.sign_clear))
                        }
                        TextButton(onClick = { edited(draft + " ") }, enabled = draft.isNotBlank() && draft.length < 4000) {
                            Text(stringResource(R.string.sign_space))
                        }
                    }
                    TextButton(onClick = { changeFullText(true) }, enabled = draft.isNotBlank()) {
                        Text(stringResource(R.string.sign_full_text))
                    }
                }
                if (!teaching && !pickAction) SignLibrary(labels, favorites, draft, !libraryBusy && !takingSample,
                    showDictionary = mode == SignMode.DICTIONARY,
                    onTrain = { text ->
                        selectMode(SignMode.TEACH)
                        label = text
                    },
                    onPractice = ::practice,
                    onManage = { managing = it },
                    onRename = { old, new -> writeLibrary { session.rename(old, new) } },
                    onDelete = { text -> writeLibrary { session.delete(text) } },
                    onClear = {
                        stopCapture()
                        writeLibrary { session.clearAll() }
                        pendingCounts = emptyMap()
                    },
                    onAddFavorite = { text -> writeLibrary { session.addFavorite(text) } },
                    onInsertFavorite = { text ->
                        edited((if (draft.isBlank()) "" else draft.trimEnd() + " ") + text)
                    },
                    onRemoveFavorite = { text -> writeLibrary { session.deleteFavorite(text) } })
                TextButton(onClick = { diagnostics = !diagnostics },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("DIAGNÓSTICO DE SEÑAS") }
                if (diagnostics) {
                    Text("Cámara y detector: " + when {
                        cameraError.isNotBlank() -> cameraError
                        feed == null -> "cerrados"
                        hands == null -> "esperando el primer cuadro"
                        else -> "listos · ${if (session.trackingMode() == SignTrackingMode.HANDS) "solo manos" else "modelo general"}"
                    })
                    if (feed != null) Text("Coordenadas: $handCount mano(s) detectada(s) · ${if (hands == true) "válidas" else "sin coordenadas utilizables"}")
                    Text("Grabación: ${captureReport.valid} cuadros válidos de ${captureReport.total}. $sampleDiagnostic")
                    Text("Diccionario: " + storeDiagnostic.ifBlank { if (session.storageAvailable) "disponible" else "falló la lectura inicial" })
                    if (!teaching) Text("Reconocimiento: " + (confirmedSign ?: hypothesis ?: "sin coincidencia"))
                }
                if (diagnostics) metrics?.let {
                    Text(stringResource(R.string.sign_measurements, it.fps, it.latencyMs, it.pssMiB), style = MaterialTheme.typography.bodySmall)
                }
            }
            Warning()
        }
        if (vocabularyOpen) {
            var filter by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { vocabularyOpen = false },
                title = { Text(stringResource(R.string.sign_asl250_vocabulary)) },
                text = {
                    Column {
                        OutlinedTextField(filter, { filter = it.take(80) },
                            label = { Text(stringResource(R.string.sign_asl250_search)) }, singleLine = true)
                        LazyColumn(Modifier.heightIn(max = 280.dp)) {
                            items(aslWide.entries.filter { (original, translated) ->
                                original.contains(filter, ignoreCase = true) || translated.contains(filter, ignoreCase = true)
                            }) { (original, translated) ->
                                Text("$translated · $original", modifier = Modifier.padding(vertical = 8.dp))
                            }
                        }
                    }
                }, confirmButton = {
                    TextButton(onClick = { vocabularyOpen = false }) { Text(stringResource(R.string.assistant_close)) }
                })
        }
        if (guidesOpen) {
            val lessons = listOf(
                R.string.sign_asl_hello to "https://www.lifeprint.com/asl101/pages-signs/h/hello.htm",
                R.string.sign_asl_yes to "https://www.lifeprint.com/asl101/pages-signs/y/yes.htm",
                R.string.sign_asl_no to "https://www.lifeprint.com/asl101/pages-signs/n/no.htm"
            )
            AlertDialog(onDismissRequest = { guidesOpen = false },
                title = { Text(stringResource(R.string.sign_visual_guides)) },
                text = {
                    Column {
                        Text(stringResource(R.string.sign_visual_guides_help))
                        lessons.forEach { (label, url) ->
                            TextButton(onClick = {
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    .onFailure { toast(R.string.sign_visual_guides_unavailable) }
                            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
                        }
                    }
                }, confirmButton = {
                    TextButton(onClick = { guidesOpen = false }) { Text(stringResource(android.R.string.ok)) }
                })
        }
        managing?.let { name ->
            AlertDialog(onDismissRequest = { managing = null },
                title = { Text(stringResource(R.string.sign_manage_samples)) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items((0 until (labels[name] ?: 0)).toList()) { index ->
                            TextButton(onClick = { writeLibrary { session.deleteSample(name, index) } },
                                enabled = !libraryBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.sign_delete_sample, index + 1))
                            }
                        }
                    }
                }, confirmButton = {
                    TextButton(onClick = { managing = null }) { Text(stringResource(android.R.string.ok)) }
                })
        }
        sharing?.let { pending ->
            AlertDialog(onDismissRequest = { sharing = null }, title = { Text(stringResource(R.string.sign_share_title)) },
                text = {
                    Column(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState())) {
                        Text(pending)
                        Text(stringResource(R.string.sign_share_channel), style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { sharing = null; share(pending) }) { Text(stringResource(R.string.sign_share_confirm)) } },
                dismissButton = { TextButton(onClick = { sharing = null }) { Text(stringResource(R.string.sign_cancel)) } })
        }
    }

    @Composable
    private fun SignAction(label: Int, color: Color, enabled: Boolean = true, recording: Boolean = false,
                           onClick: () -> Unit) {
        Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black,
                disabledContainerColor = color.copy(alpha = .28f), disabledContentColor = Color.White)) {
            if (recording) {
                Box(Modifier.size(15.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (enabled) Color.Black else color))
                Spacer(Modifier.width(10.dp))
            }
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        }
    }

    @Composable
    private fun Choices(title: Int, values: List<String>, choose: (String) -> Unit) {
        Text(stringResource(title), style = MaterialTheme.typography.bodySmall)
        values.forEach { value ->
            TextButton(onClick = { choose(value) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(value) }
        }
    }

    @Composable
    private fun Warning() {
        Text(stringResource(R.string.sign_warning), modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
            color = yellow, style = MaterialTheme.typography.labelSmall)
    }
}

private val handConnections = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 4,
    0 to 5, 5 to 6, 6 to 7, 7 to 8,
    5 to 9, 9 to 10, 10 to 11, 11 to 12,
    9 to 13, 13 to 14, 14 to 15, 15 to 16,
    13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20
)

@Composable
internal fun HandTrackingOverlay(tracks: List<FloatArray>, modifier: Modifier) {
    Canvas(modifier) {
        tracks.forEachIndexed { index, points ->
            val tint = if (index == 0) cyan else Color(0xFFFFA5EF)
            fun point(at: Int) = Offset(points[at * 2], points[at * 2 + 1])
            handConnections.forEach { (first, second) ->
                drawLine(Color.Black, point(first), point(second), 4.dp.toPx())
                drawLine(tint, point(first), point(second), 2.dp.toPx())
            }
            for (joint in 0..20) {
                drawCircle(Color.Black, 4.dp.toPx(), point(joint))
                drawCircle(tint, 2.6.dp.toPx(), point(joint))
            }
        }
    }
}

private fun signLanguageLabel(id: SignLanguageId): Int = when (id) {
    SignLanguageId.LSA -> R.string.sign_id_lsa
    SignLanguageId.ASL -> R.string.sign_id_asl
    SignLanguageId.ASL_ALPHABET -> R.string.sign_id_alphabet
    SignLanguageId.ALPHABET_PERSONAL -> R.string.sign_id_alphabet_personal
    SignLanguageId.ASL250 -> R.string.sign_id_asl250
    SignLanguageId.LSE -> R.string.sign_id_lse
    SignLanguageId.BSL -> R.string.sign_id_bsl
    SignLanguageId.LIBRAS -> R.string.sign_id_libras
    SignLanguageId.ISL -> R.string.sign_id_isl
    SignLanguageId.CSL -> R.string.sign_id_csl
    SignLanguageId.PERSONAL -> R.string.sign_personal
    SignLanguageId.COMBINED -> R.string.sign_combined
}

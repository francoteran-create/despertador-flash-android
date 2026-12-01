package com.despertadorflash

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

class SignTranslatorActivity : ComponentActivity() {
    private val asl by lazy { AslSignPackage.load(this) }
    private val session by lazy { SignSession(listOfNotNull(asl), PrivateSignDictionary(this)) }
    private val formatter = SignDraft()
    private var camera by mutableStateOf<SignCamera?>(null)
    private var frontCamera by mutableStateOf(true)
    private var metrics by mutableStateOf<SignCameraMetrics?>(null)
    private var hands by mutableStateOf<Boolean?>(null)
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

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCapture() else cameraError = getString(R.string.sign_camera_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        refreshLibrary()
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
        matched = false
        metrics = null
        camera = SignCamera(this, session, generation, ::showObservation) {
            stopCapture()
            cameraError = getString(R.string.sign_camera_error)
        }
    }

    private fun stopCapture() {
        val previous = camera
        camera = null
        previous?.close()
        session.resetSignal()
        hands = null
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

    private fun showObservation(observation: SignObservation, currentMetrics: SignCameraMetrics?) {
        hands = observation.hands
        if (!observation.hands) matched = false else observation.matched?.let { matched = it }
        if (currentMetrics != null) metrics = currentMetrics
        if (observation.phase == SignSamplePhase.RECORD) feedback = getString(R.string.sign_recording_sample)
        if (observation.sampleResult != null) {
            takingSample = false
            refreshLibrary()
            feedback = when (observation.sampleResult) {
                SignSampleResult.SAVED -> getString(R.string.sign_sample_count, sampleLabel,
                    labels[sampleLabel] ?: 0, PersonalSignPackage.samplesRequired)
                SignSampleResult.INSUFFICIENT -> getString(R.string.sign_sample_failed)
                SignSampleResult.STORAGE_FAILURE -> getString(R.string.sign_storage_error)
            }
        }
        if (!observation.hands) alternatives = emptyList()
        observation.options?.let { alternatives = if (observation.matched == false) it else emptyList() }
        observation.token?.let { token ->
            corrections = observation.options.orEmpty().filterNot { it == token }
            appendSign(token)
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

    private fun teach(label: String) {
        if (session.teach(label)) {
            sampleLabel = label
            takingSample = true
            feedback = getString(R.string.sign_preparing_sample)
        } else if (!session.canTeach(label)) {
            feedback = getString(R.string.sign_vocab_limit)
        }
    }

    private fun speak(text: String) {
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
        var languageMenu by remember { mutableStateOf(false) }
        var teaching by remember { mutableStateOf(false) }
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
        val attempts = labels[label.trim()] ?: 0
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 13.dp)) {
            NeonHeader(stringResource(R.string.sign_open), ::finish)
            Column(Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    TextButton(onClick = { languageMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.sign_language_option, stringResource(signLanguageLabel(selectedLanguage))))
                    }
                    DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                        session.packages.forEach { pack ->
                            DropdownMenuItem(text = { Text(stringResource(signLanguageLabel(pack.language))) },
                                onClick = {
                                    if (selectedLanguage != pack.language) {
                                        stopCapture()
                                        session.select(pack.language)
                                        selectedLanguage = pack.language
                                    }
                                    languageMenu = false
                                })
                        }
                    }
                }
                TextButton(onClick = { stopCapture(); packageManagerOpen = true },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.sign_packages_title))
                }
                val scope = if (selectedLanguage == SignLanguageId.ASL)
                    stringResource(R.string.sign_asl_scope, asl?.vocabulary ?: 0)
                else stringResource(R.string.sign_no_language)
                Text(scope, style = MaterialTheme.typography.bodySmall)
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
                            LaunchedEffect(feed) { feed.attach(view, frontCamera) }
                        }
                    } else Text(stringResource(R.string.sign_camera_closed), style = MaterialTheme.typography.labelLarge)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = ::toggleCapture, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (feed == null) R.string.sign_start else R.string.sign_stop))
                    }
                    TextButton(onClick = ::exchangeCamera, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (frontCamera) R.string.sign_camera_back else R.string.sign_camera_front))
                    }
                }
                if (cameraError.isNotBlank()) Text(cameraError, color = yellow)
                if (feed != null) Text(stringResource(when {
                    hands == null -> R.string.sign_camera_loading
                    hands == false -> R.string.sign_camera_position
                    selectedLanguage == SignLanguageId.PERSONAL && trained == 0 -> R.string.sign_pose_only
                    matched -> R.string.sign_hands_detected
                    else -> R.string.sign_low_confidence
                }), style = MaterialTheme.typography.bodySmall)
                if (selectedLanguage == SignLanguageId.PERSONAL) {
                    TextButton(onClick = { teaching = !teaching }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.sign_teach))
                    }
                }
                if (teaching && selectedLanguage == SignLanguageId.PERSONAL) {
                    Text(stringResource(R.string.sign_teach_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(label, { label = it.take(SignDictionary.maxText) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.sign_teach_label)) }, enabled = !takingSample, maxLines = 3)
                    Button(onClick = { teach(label.trim()) },
                        enabled = feed != null && hands != null && label.isNotBlank() && !takingSample && !libraryBusy,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (takingSample) stringResource(R.string.sign_taking_sample)
                            else if (attempts >= PersonalSignPackage.samplesRequired) stringResource(R.string.sign_new_sample)
                            else stringResource(R.string.sign_take_sample, attempts + 1, PersonalSignPackage.samplesRequired))
                    }
                }
                if (feedback.isNotBlank()) Text(feedback, color = yellow,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (trained > 0) Text(stringResource(R.string.sign_assigned, trained), color = cyan)
                OutlinedTextField(draft, ::edited, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.sign_text)) },
                    minLines = 3, maxLines = 6, textStyle = MaterialTheme.typography.headlineSmall)
                if (alternatives.isNotEmpty()) Choices(R.string.sign_alternatives, alternatives) {
                    corrections = emptyList()
                    appendSign(it)
                    alternatives = emptyList()
                }
                if (corrections.isNotEmpty()) Choices(R.string.sign_corrections, corrections) {
                    draft = formatter.replaceLast(draft, it)
                    corrections = corrections.filterNot { choice -> choice == it }
                }
                if (undoAvailable) TextButton(onClick = { edited(formatter.undo(draft)) }) {
                    Text(stringResource(R.string.sign_undo))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TextButton(onClick = { speak(draft) }, enabled = draft.isNotBlank()) {
                        NeonSpeakerIcon(cyan, Modifier.size(20.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.sign_speak))
                    }
                    TextButton(onClick = {
                        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                            ClipData.newPlainText(getString(R.string.sign_text), draft))
                        toast(R.string.sign_copied)
                    }, enabled = draft.isNotBlank()) { Text(stringResource(R.string.sign_copy)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TextButton(onClick = { sharing = draft }, enabled = draft.isNotBlank()) {
                        Text(stringResource(R.string.sign_share))
                    }
                    TextButton(onClick = { edited("") }, enabled = draft.isNotEmpty()) {
                        Text(stringResource(R.string.sign_clear))
                    }
                    TextButton(onClick = { edited(draft + " ") }, enabled = draft.isNotBlank() && draft.length < 4000) {
                        Text(stringResource(R.string.sign_space))
                    }
                }
                TextButton(onClick = { changeFullText(true) }, enabled = draft.isNotBlank()) {
                    Text(stringResource(R.string.sign_full_text))
                }
                SignLibrary(labels, favorites, draft, !libraryBusy && !takingSample,
                    onTrain = { text ->
                        if (selectedLanguage != SignLanguageId.PERSONAL) {
                            stopCapture()
                            session.select(SignLanguageId.PERSONAL)
                            selectedLanguage = SignLanguageId.PERSONAL
                        }
                        teaching = true
                        label = text
                        if (camera != null && hands != null) teach(text)
                        uiScope.launch { scroll.animateScrollTo(0) }
                    },
                    onRename = { old, new -> writeLibrary { session.rename(old, new) } },
                    onDelete = { text -> writeLibrary { session.delete(text) } },
                    onClear = {
                        stopCapture()
                        writeLibrary { session.clearAll() }
                    },
                    onAddFavorite = { text -> writeLibrary { session.addFavorite(text) } },
                    onInsertFavorite = { text ->
                        edited((if (draft.isBlank()) "" else draft.trimEnd() + " ") + text)
                    },
                    onRemoveFavorite = { text -> writeLibrary { session.deleteFavorite(text) } })
                TextButton(onClick = { diagnostics = !diagnostics }) { Text(stringResource(R.string.sign_metrics)) }
                if (diagnostics) metrics?.let {
                    Text(stringResource(R.string.sign_measurements, it.fps, it.latencyMs, it.pssMiB), style = MaterialTheme.typography.bodySmall)
                }
            }
            Warning()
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

private fun signLanguageLabel(id: SignLanguageId): Int = when (id) {
    SignLanguageId.LSA -> R.string.sign_id_lsa
    SignLanguageId.ASL -> R.string.sign_id_asl
    SignLanguageId.LSE -> R.string.sign_id_lse
    SignLanguageId.BSL -> R.string.sign_id_bsl
    SignLanguageId.LIBRAS -> R.string.sign_id_libras
    SignLanguageId.ISL -> R.string.sign_id_isl
    SignLanguageId.CSL -> R.string.sign_id_csl
    SignLanguageId.PERSONAL -> R.string.sign_personal
}

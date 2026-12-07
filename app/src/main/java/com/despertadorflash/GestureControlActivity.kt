package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GestureControlActivity : ComponentActivity() {
    private val preferences by lazy { GesturePreferences(this) }
    private val actions by lazy { GestureActions(this) }
    private val personalStore by lazy { PersonalGestureProfiles(PrivateSignDictionary(this, "personal_gestures.dat")) }
    private var examples = emptyMap<String, List<List<SignFrame>>>()
    private var storageAvailable by mutableStateOf(true)
    private var camera by mutableStateOf<GestureCamera?>(null)
    private var confirmation = GestureConfirmation(650)
    private var test by mutableStateOf(false)
    private var back by mutableStateOf(false)
    private var sensitivity by mutableIntStateOf(1)
    private var hold by mutableIntStateOf(650)
    private var vibration by mutableStateOf(true)
    private var bindings by mutableStateOf<Map<GestureCommand, GestureBinding>>(emptyMap())
    private var gesture by mutableStateOf<GestureCommand?>(null)
    private var tracks by mutableStateOf(emptyList<FloatArray>())
    private var confidence by mutableIntStateOf(0)
    private var progress by mutableFloatStateOf(0f)
    private var lowerHand by mutableStateOf(false)
    private var latencyMs by mutableLongStateOf(0)
    private var status by mutableStateOf("Cámara apagada")
    private var latestAction by mutableStateOf("")
    private var lastGesture by mutableStateOf("")
    private var teaching by mutableStateOf(false)
    private var teachName by mutableStateOf("")
    private var trainingName by mutableStateOf<String?>(null)
    private var trainingStarted: Long? = null
    private val trainingFrames = ArrayDeque<SignFrame>()
    private var saving by mutableStateOf(false)
    private var deleting by mutableStateOf<PersonalHandCommand?>(null)
    private var closing by mutableStateOf(false)
    private var commandInProgress = false
    private var generation = 0
    private var sessionWatch: Job? = null
    private var lastFrameAt = 0L

    private var editing by mutableStateOf<GestureCommand?>(null)
    private var choosingApp by mutableStateOf(false)
    private var choicesLoading by mutableStateOf(false)
    private var installedApps by mutableStateOf(emptyList<GestureActions.LauncherApp>())
    private var showingFavorites by mutableStateOf(false)
    private var readingFavorites by mutableStateOf(false)
    private var favorites by mutableStateOf<List<GestureActions.Favorite>?>(null)
    private var contactMessage by mutableStateOf("")
    private var canAdjustBrightness by mutableStateOf(false)
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startSession() else {
            trainingName = null
            status = "Autorizá Cámara en Ajustes de Android para iniciar."
        }
    }
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) readFavorites() else contactMessage = "El permiso de contactos quedó desactivado."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val stored = runCatching(personalStore::load)
        examples = stored.getOrDefault(emptyMap())
        storageAvailable = stored.isSuccess
        bindings = (HandCommand.entries + examples.keys.map(::PersonalHandCommand)).associateWith(preferences::binding)
        back = preferences.backCamera
        hold = preferences.holdMs
        sensitivity = preferences.sensitivity
        vibration = preferences.vibration
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan, background = Color.Black, surface = nearBlack)) {
                Surface(Modifier.fillMaxSize()) { ControlScreen() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        canAdjustBrightness = Settings.System.canWrite(this)
    }

    override fun onPause() {
        generation++
        closing = false
        if (camera != null) stopSession()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && camera != null) stopManually()
    }

    private fun stopManually() {
        closing = true
        val run = ++generation
        stopSession {
            if (generation == run) closing = false
        }
    }

    private fun startRequested(testOnly: Boolean = false) {
        test = testOnly
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startSession()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun startSession() {
        if (isFinishing || camera != null || closing || saving) return
        if (AlarmEffectsService.activeId >= 0) {
            trainingName = null
            status = "Esperá a que termine la alarma para usar Control gestual."
            return
        }
        val thresholds = floatArrayOf(.86f, .70f, .62f)
        confirmation = GestureConfirmation(hold.toLong())
        generation++
        commandInProgress = false
        latestAction = ""
        lastGesture = ""
        val capture = trainingName != null
        val allowTorch = !test && !capture && bindings.values.any { it.enabled && it.action.usesTorch }
        val candidates = examples.filterKeys { test || bindings[PersonalHandCommand(it)]?.enabled == true }
        val matcher = if (capture || candidates.isEmpty()) null else PersonalSignPackage().apply { restore(candidates) }
        status = if (back) "Abriendo cámara trasera…" else "Abriendo cámara frontal…"
        camera = GestureCamera(this, back, thresholds[sensitivity], matcher, capture, allowTorch, ::observe) { error ->
            stopSession()
            status = error
        }
        lastFrameAt = SystemClock.elapsedRealtime()
        sessionWatch = lifecycleScope.launch {
            while (camera != null) {
                delay(120)
                if (camera == null) break
                val reason = when {
                    AlarmEffectsService.activeId >= 0 -> "Control gestual detenido para dar prioridad a la alarma."
                    SystemClock.elapsedRealtime() - lastFrameAt > 8000 -> "La cámara no entregó cuadros. Volvé a iniciar para reintentar."
                    else -> null
                }
                if (reason != null) {
                    stopSession()
                    status = reason
                }
            }
        }
    }

    private fun stopSession(afterRelease: ((Boolean) -> Unit)? = null) {
        val prior = camera
        camera = null
        sessionWatch?.cancel()
        sessionWatch = null
        commandInProgress = false
        trainingName = null
        trainingStarted = null
        trainingFrames.clear()
        gesture = null
        tracks = emptyList()
        progress = 0f
        lowerHand = false
        confidence = 0
        latencyMs = 0
        status = "Cámara apagada"
        if (prior != null) prior.close(afterRelease) else afterRelease?.invoke(true)
    }

    private fun switchCamera() {
        if (closing || saving) return
        back = !back
        preferences.backCamera = back
        if (camera == null) return
        closing = true
        val name = trainingName
        val run = ++generation
        stopSession { released ->
            if (generation != run) return@stopSession
            closing = false
            if (released && hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                trainingName = name
                startSession()
            } else status = "Cámara apagada. Volvé a iniciar cuando Android libere la cámara anterior."
        }
    }

    private fun commandName(command: GestureCommand): String = when (command) {
        is HandCommand -> getString(command.title)
        is PersonalHandCommand -> command.name
    }

    private fun observe(frame: GestureFrame) {
        if (camera == null || !hasWindowFocus() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        lastFrameAt = SystemClock.elapsedRealtime()
        tracks = frame.tracks
        latencyMs = frame.inferenceMs
        if (AlarmEffectsService.activeId >= 0) {
            stopSession()
            status = "Control gestual detenido para dar prioridad a la alarma."
            return
        }
        val recent = lastFrameAt - frame.at <= 450L
        if (!recent) return
        val target = trainingName
        if (target != null) {
            observeTraining(frame, target)
            return
        }
        val selected = selectGesture(frame.gesture, frame.personal, bindings, test)
        gesture = selected.command ?: if (selected.ambiguous) null else frame.gesture ?: frame.personal
        confidence = (frame.confidence * 100).toInt().coerceIn(0, 100)
        status = when {
            frame.hands == 0 -> "Mostrá una mano a la cámara"
            frame.hands > 1 -> "Mostrá una sola mano"
            selected.ambiguous -> "Dos gestos coinciden. Desactivá uno para evitar una acción accidental."
            selected.command != null -> "Gesto detectado"
            frame.gesture != null || frame.personal != null -> "Gesto sin acción habilitada"
            else -> "Mano detectada · ajustá el gesto"
        }
        val result = confirmation.update(selected.command, frame.hands, frame.at)
        progress = result.progress
        lowerHand = result.lowerHand
        val command = result.confirmed ?: return
        lastGesture = commandName(command)
        if (test) {
            latestAction = "PRUEBA · gesto confirmado"
            return
        }
        val binding = bindings[command] ?: return
        if (binding.enabled && binding.action != GestureAction.NONE && !commandInProgress) runAction(binding)
    }

    private fun captureTeaching() {
        val name = teachName.trim()
        when {
            !storageAvailable -> status = "No se pudo leer el archivo privado de gestos."
            examples.size >= PersonalGestureProfiles.maxProfiles -> status = "Alcanzaste el máximo de 24 gestos personales."
            name.isEmpty() -> status = "Escribí un nombre para el gesto."
            examples.keys.any { it.equals(name, ignoreCase = true) } -> status = "Ya existe un gesto con ese nombre."
            else -> {
                trainingName = name
                startRequested(testOnly = true)
            }
        }
    }

    private fun observeTraining(frame: GestureFrame, name: String) {
        val started = trainingStarted ?: frame.at.also { trainingStarted = it }
        if (frame.at - started > 6500) {
            stopManually()
            status = "Faltó una muestra estable. Probá con una sola mano y sostené la pose."
            return
        }
        val pose = frame.pose
        if (pose == null) {
            trainingFrames.clear()
            status = "Mostrá una sola mano completa."
            progress = 0f
            return
        }
        if (trainingFrames.lastOrNull()?.let { pose.time - it.time > 380 } == true) trainingFrames.clear()
        trainingFrames.addLast(pose)
        while (pose.time - trainingFrames.first().time > 1050) trainingFrames.removeFirst()
        val elapsed = pose.time - trainingFrames.first().time
        progress = (elapsed / 650f).coerceIn(0f, .99f)
        status = "Sostené la pose para guardarla."
        GesturePose.sample(trainingFrames.toList())?.let { saveTeaching(name, it) }
    }

    private fun saveTeaching(name: String, pose: SignFrame) {
        stopManually()
        saving = true
        status = "Guardando el gesto…"
        val command = PersonalHandCommand(name)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    check(preferences.remove(command))
                    personalStore.add(name, pose)
                }
            }
            saving = false
            val stored = result.getOrNull()
            if (stored == null) {
                status = "No se pudo guardar el gesto. Podés volver a intentarlo."
                return@launch
            }
            examples = stored
            bindings = bindings + (command to GestureBinding())
            latestAction = "Gesto guardado · elegí su acción"
            lastGesture = name
            status = "Cámara apagada"
            teaching = false
            teachName = ""
            if (hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) editing = command
        }
    }

    private fun deleteGesture(command: PersonalHandCommand) {
        deleting = null
        saving = true
        lifecycleScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching { personalStore.delete(command.name).also { preferences.remove(command) } }.getOrNull()
            }
            saving = false
            if (stored == null) {
                latestAction = "No se pudo quitar el gesto."
                return@launch
            }
            examples = stored
            bindings = bindings - command
            latestAction = "Gesto eliminado"
            lastGesture = ""
        }
    }

    private fun runAction(binding: GestureBinding) {
        val action = binding.action
        when {
            action.usesTorch -> {
                commandInProgress = true
                camera?.torch(action) { succeeded, message ->
                    commandInProgress = false
                    showOutcome(GestureActions.Outcome(succeeded, message))
                }
            }
            action in setOf(GestureAction.VOLUME_UP, GestureAction.VOLUME_DOWN, GestureAction.VOLUME_MUTE, GestureAction.VOLUME_UNMUTE) ->
                showOutcome(actions.media(action))
            action == GestureAction.BRIGHT_UP || action == GestureAction.BRIGHT_DOWN ->
                showOutcome(actions.brightness(action == GestureAction.BRIGHT_UP))
            else -> {
                closing = true
                val run = ++generation
                status = "Cerrando cámara…"
                stopSession { released ->
                    if (generation != run || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@stopSession
                    closing = false
                    if (!released) {
                        latestAction = "Android aún estaba cerrando la cámara. Volvé a iniciar el gesto."
                        return@stopSession
                    }
                    if (AlarmEffectsService.activeId >= 0) {
                        latestAction = "Acción detenida para dar prioridad a la alarma."
                        return@stopSession
                    }
                    if (action == GestureAction.CONTACTS) {
                        favorites = null
                        contactMessage = ""
                        showingFavorites = true
                        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) readFavorites()
                        showOutcome(GestureActions.Outcome(true, "Contactos favoritos"))
                    } else {
                        showOutcome(actions.launch(actions.route(binding), binding.appLabel ?: getString(action.title)))
                    }
                }
            }
        }
    }

    private fun showOutcome(outcome: GestureActions.Outcome) {
        latestAction = outcome.message
        if (!outcome.succeeded || !vibration || AlarmEffectsService.activeId >= 0) return
        runCatching {
            val motor = getSystemService(Vibrator::class.java)
            if (motor?.hasVibrator() == true) {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    motor.vibrate(VibrationEffect.createOneShot(42, VibrationEffect.DEFAULT_AMPLITUDE), attributes)
                }
                else {
                    @Suppress("DEPRECATION")
                    motor.vibrate(42)
                }
            }
        }
    }

    private fun readFavorites() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return
        readingFavorites = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(actions::favorites) }
            favorites = result.getOrNull()
            contactMessage = if (result.isFailure) "Android no pudo leer los favoritos." else ""
            readingFavorites = false
        }
    }

    private fun editBinding(command: GestureCommand, binding: GestureBinding) {
        preferences.save(command, binding)
        bindings = bindings + (command to binding)
    }

    private fun chooseApp() {
        choosingApp = true
        choicesLoading = true
        lifecycleScope.launch {
            installedApps = withContext(Dispatchers.IO) { runCatching(actions::apps).getOrDefault(emptyList()) }
            choicesLoading = false
        }
    }

    private fun manageBrightness() {
        val result = actions.launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")), "")
        if (!result.succeeded) latestAction = result.message
    }

    @Composable private fun ControlScreen() {
        val feed = camera
        val locked = feed != null || closing || saving
        val viewContext = LocalContext.current
        val scroll = rememberScrollState()
        LaunchedEffect(teaching, feed) { if (teaching || feed != null) scroll.scrollTo(0) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp)) {
            NeonHeader(stringResource(R.string.gesture_control), ::finish)
            Button(onClick = { startRequested() }, enabled = !locked && !teaching,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("ACTIVAR CONTROL GESTUAL") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = ::switchCamera, enabled = !closing && !saving,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if (back) "CÁMARA TRASERA" else "CÁMARA FRONTAL")
                }
                OutlinedButton(onClick = ::stopManually, enabled = !closing && feed != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("DETENER") }
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!teaching) Text(stringResource(if (test && feed != null) R.string.gesture_test_hint else R.string.gesture_live_hint))
                if (teaching && !locked) {
                    OutlinedTextField(teachName, { teachName = it.take(PersonalGestureProfiles.maxName) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Nombre del gesto") })
                    Text("Mostrá una mano y sostené una pose breve. Después elegí qué acción querés ejecutar.")
                    Button(onClick = ::captureTeaching, enabled = teachName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("CAPTURAR Y GUARDAR") }
                    TextButton(onClick = { teaching = false; teachName = ""; status = "Cámara apagada" },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("CANCELAR") }
                }
                if (feed != null) {
                    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                        .background(Color(0xFF101422)), contentAlignment = Alignment.Center) {
                        val view = remember(feed) {
                            PreviewView(viewContext).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                            }
                        }
                        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                        HandTrackingOverlay(tracks, Modifier.matchParentSize())
                        LaunchedEffect(feed) { feed.attach(view) }
                    }
                }
                Text(if (closing) "Cerrando cámara…" else status, color = cyan)
                gesture?.let { current ->
                    Text(commandName(current), style = MaterialTheme.typography.headlineLarge, color = cyan,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    val timing = "Análisis ${latencyMs} ms"
                    Text(if (current is HandCommand) "Puntuación $confidence% · $timing" else timing,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (feed != null && (progress > 0f || lowerHand)) {
                    if (lowerHand) Text("Retirá la mano para habilitar otro comando.", color = yellow)
                    else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                if (latestAction.isNotEmpty()) Text(
                    if (lastGesture.isEmpty()) latestAction else "$lastGesture · $latestAction", color = yellow,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (!locked && !teaching) SettingsPanel()
            }
        }
        editing?.let { command ->
            if (choosingApp) AppsDialog(command) else BindingDialog(command)
        }
        if (showingFavorites) ContactsDialog()
        deleting?.let { command ->
            AlertDialog(onDismissRequest = { deleting = null }, title = { Text("¿Eliminar «${command.name}»?") },
                confirmButton = { TextButton(onClick = { deleteGesture(command) }) { Text("ELIMINAR") } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("CANCELAR") } })
        }
    }

    @Composable private fun SettingsPanel() {
        HorizontalDivider()
        Text("Configuración de gestos", style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = { teaching = true }, enabled = storageAvailable,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("ENSEÑAR GESTO") }
        TextButton(onClick = { startRequested(testOnly = true) },
            modifier = Modifier.heightIn(min = 48.dp)) { Text("MODO PRUEBA") }
        if (!storageAvailable) Text("No se pudo leer el archivo privado de gestos personales.", color = yellow)
        if (bindings.values.any { it.enabled && it.action.usesTorch }) {
            Text("La linterna con cámara frontal depende del teléfono. Podés elegir la cámara trasera si Android la bloquea.")
        }
        Text("Confirmación · $hold ms")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(350, 650, 900, 1200).forEach { value ->
                FilterChip(selected = hold == value, onClick = { hold = value; preferences.holdMs = value },
                    label = { Text(value.toString()) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            }
        }
        Text("Sensibilidad")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("Baja", "Media", "Alta").forEachIndexed { index, label ->
                FilterChip(selected = sensitivity == index, onClick = { sensitivity = index; preferences.sensitivity = index },
                    label = { Text(label) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Vibración de confirmación")
            Switch(checked = vibration, onCheckedChange = { vibration = it; preferences.vibration = it },
                modifier = Modifier.semantics { contentDescription = "Vibración de confirmación" })
        }
        bindings.forEach { (command, binding) ->
            OutlinedButton(onClick = { editing = command },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                val detail = if (binding.enabled) binding.appLabel ?: stringResource(binding.action.title) else "Desactivado"
                Text("${commandName(command)} · $detail")
            }
        }
        if (!canAdjustBrightness && bindings.values.any { it.action == GestureAction.BRIGHT_UP || it.action == GestureAction.BRIGHT_DOWN }) {
            OutlinedButton(onClick = ::manageBrightness, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("AUTORIZAR BRILLO DEL SISTEMA")
            }
        }
    }

    @Composable private fun BindingDialog(command: GestureCommand) {
        val binding = bindings[command] ?: GestureBinding()
        AlertDialog(onDismissRequest = { editing = null },
            title = { Text(commandName(command)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 370.dp)) {
                    item {
                        if (binding.action != GestureAction.NONE) {
                            TextButton(onClick = { editBinding(command, binding.copy(enabled = !binding.enabled)); editing = null },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(if (binding.enabled) "DESACTIVAR ESTE GESTO" else "ACTIVAR ESTE GESTO")
                            }
                        }
                    }
                    if (command is PersonalHandCommand) item {
                        TextButton(onClick = { editing = null; deleting = command },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("ELIMINAR GESTO") }
                    }
                    items(GestureAction.entries) { action ->
                        TextButton(onClick = {
                            if (action == GestureAction.APP) chooseApp()
                            else {
                                editBinding(command, GestureBinding(action, action != GestureAction.NONE))
                                editing = null
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(action.title)) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { editing = null }) { Text("CERRAR") } })
    }

    @Composable private fun AppsDialog(command: GestureCommand) {
        var filter by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { choosingApp = false }, title = { Text("Aplicaciones instaladas") },
            text = {
                Column {
                    OutlinedTextField(filter, { filter = it.take(80) }, singleLine = true,
                        label = { Text("Buscar") }, modifier = Modifier.fillMaxWidth())
                    if (choicesLoading) Text("Buscando aplicaciones…")
                    val found = installedApps.filter { it.label.contains(filter, ignoreCase = true) }
                    if (!choicesLoading && found.isEmpty()) Text("No hay aplicaciones visibles con ese nombre.")
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(found, key = { it.packageName }) { app ->
                            TextButton(onClick = {
                                editBinding(command, GestureBinding(GestureAction.APP, true, app.packageName, app.label))
                                choosingApp = false
                                editing = null
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(app.label) }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { choosingApp = false }) { Text("VOLVER") } })
    }

    @Composable private fun ContactsDialog() {
        AlertDialog(onDismissRequest = { showingFavorites = false }, title = { Text("Contactos favoritos") },
            text = {
                val entries = favorites
                Column {
                    if (contactMessage.isNotBlank()) Text(contactMessage)
                    if (readingFavorites) Text("Leyendo contactos favoritos…")
                    else if (entries == null && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                        Text("Se necesita permiso para mostrar los contactos marcados con estrella.")
                        OutlinedButton(onClick = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) },
                            modifier = Modifier.heightIn(min = 48.dp)) { Text("AUTORIZAR CONTACTOS") }
                    } else if (entries?.isEmpty() == true) Text("Marcá contactos con estrella en la aplicación Contactos de Android.")
                    LazyColumn(Modifier.heightIn(max = 290.dp)) {
                        items(entries.orEmpty(), key = { it.lookupUri.toString() }) { favorite ->
                            TextButton(onClick = {
                                val result = actions.launch(Intent(Intent.ACTION_VIEW, favorite.lookupUri), favorite.name)
                                if (result.succeeded) showingFavorites = false else contactMessage = result.message
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(favorite.name, textAlign = TextAlign.Start)
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { showingFavorites = false }) { Text("CERRAR") } })
    }
}

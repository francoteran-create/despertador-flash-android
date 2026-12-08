package com.despertadorflash

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal enum class ArcadePage { COVER, BLOCKS, TATETI, SNAKE }

internal class NeonGameModel : ViewModel() {
    val game = NeonBlocks()
    var screen by mutableStateOf(ArcadePage.COVER)
    var paused by mutableStateOf(true)
        private set
    var blockHaptics by mutableStateOf(false)
    var foreground by mutableStateOf(false)
    var arcadeSettingsLoaded = false
    var tateti by mutableStateOf(TatetiBoard())
    var tatetiLevel by mutableStateOf(TatetiLevel.MEDIUM)
        private set
    var tatetiLocal by mutableStateOf(false)
        private set
    var snake by mutableStateOf(SnakeGame())
        private set
    var snakePaused by mutableStateOf(true)
    var snakeStarted by mutableStateOf(false)
    var snakeRevision by mutableIntStateOf(0)
    var snakeSpeed by mutableStateOf(SnakeSpeed.STANDARD)
    var snakeRetro by mutableStateOf(true)
    var snakeHaptics by mutableStateOf(false)
    var snakeRecord by mutableIntStateOf(0)

    fun loadArcadeSettings(tatetiPrefs: SharedPreferences, snakePrefs: SharedPreferences) {
        if (arcadeSettingsLoaded) return
        arcadeSettingsLoaded = true
        tatetiLocal = tatetiPrefs.getBoolean("local", false)
        tatetiLevel = TatetiLevel.entries.getOrElse(tatetiPrefs.getInt("level", 1)) { TatetiLevel.MEDIUM }
        snakeSpeed = SnakeSpeed.entries.getOrElse(snakePrefs.getInt("speed", 1)) { SnakeSpeed.STANDARD }
        snakeRetro = snakePrefs.getBoolean("retro", true)
        snakeHaptics = snakePrefs.getBoolean("haptics", false)
        snakeRecord = snakePrefs.getInt("record", 0)
    }

    fun setTatetiLocal(value: Boolean, prefs: SharedPreferences) {
        if (tatetiLocal == value) return
        tatetiLocal = value
        tateti = TatetiBoard()
        prefs.edit().putBoolean("local", value).apply()
    }

    fun setTatetiLevel(level: TatetiLevel, prefs: SharedPreferences) {
        if (tatetiLevel == level) return
        tatetiLevel = level
        tateti = TatetiBoard()
        prefs.edit().putInt("level", level.ordinal).apply()
    }

    fun playTateti(index: Int, prefs: SharedPreferences) {
        val played = tateti.play(index) ?: return
        if (played.finished) {
            val key = (if (tatetiLocal) "local_" else "solo_") + when (played.winner) {
                TatetiMark.X -> "x"
                TatetiMark.O -> "o"
                null -> "draw"
            }
            prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
        }
        tateti = played
    }

    fun resetSnake() {
        snake = SnakeGame()
        snakePaused = true
        snakeStarted = false
    }
    private var elapsed = 0L
    private var runningSince = SystemClock.elapsedRealtime()

    fun clock() = elapsed + if (paused) 0L else SystemClock.elapsedRealtime() - runningSince

    fun pause(value: Boolean) {
        if (value == paused) return
        elapsed = clock()
        runningSince = SystemClock.elapsedRealtime()
        paused = value
    }
    var revision by mutableIntStateOf(0)
    var record by mutableIntStateOf(0)
    var session by mutableIntStateOf(0)

    fun update(move: NeonBlocks.() -> Unit) {
        game.move()
        revision++
    }
}

class NeonGamesActivity : ComponentActivity() {
    private val model by viewModels<NeonGameModel>()
    private val settings by lazy { getSharedPreferences("aurora", MODE_PRIVATE) }
    private val scores by lazy { getSharedPreferences("aurora_neon_blocks", MODE_PRIVATE) }
    private val tatetiPrefs by lazy { getSharedPreferences("aurora_tateti", MODE_PRIVATE) }
    private val snakePrefs by lazy { getSharedPreferences("aurora_snake", MODE_PRIVATE) }
    private var attached by mutableStateOf(false)
    private var requestedAt = 0L
    private var listening by mutableStateOf(false)
    private var microphone by mutableStateOf("")
    private var detected by mutableStateOf("")
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } && model.screen != ArcadePage.COVER) {
            startGameListening()
        } else microphone = getString(R.string.games_microphone_permissions)
    }
    private val events = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AuroraSoundMonitorService.KEY_GAME_ACTIVE, AuroraSoundMonitorService.KEY_ACTIVE,
            AuroraSoundMonitorService.KEY_ERROR, AuroraSoundMonitorService.KEY_GAME_LAST,
            AuroraSoundMonitorService.KEY_GAME_TEXT -> updateMicrophone()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        microphone = getString(R.string.games_microphone_off)
        model.loadArcadeSettings(tatetiPrefs, snakePrefs)
        model.record = maxOf(model.record, scores.getInt("record", 0))
        model.blockHaptics = scores.getBoolean("haptics", false)
        setContent {
            val playerName = remember { NeonIdentity.displayName(this@NeonGamesActivity) }
            MaterialTheme(colorScheme = darkColorScheme(primary = yellow, secondary = cyan, tertiary = magenta,
                onPrimary = Color.Black, background = Color.Black, surface = nearBlack,
                onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) {
                    when (model.screen) {
                        ArcadePage.BLOCKS -> BlockScreen(model, playerName, microphone, detected, listening || attached, ::toggleListening, ::openSector,
                            onHaptics = { model.blockHaptics = it; scores.edit().putBoolean("haptics", it).apply() },
                            achieved = {
                                if (it > model.record) {
                                    model.record = it
                                    scores.edit().putInt("record", it).apply()
                                }
                            })
                        ArcadePage.TATETI -> TatetiScreen(model, tatetiPrefs, microphone, detected,
                            listening || attached, ::toggleListening, ::openSector)
                        ArcadePage.SNAKE -> SnakeScreen(model, snakePrefs, microphone, detected,
                            listening || attached, ::toggleListening, ::openSector)
                        ArcadePage.COVER -> GamesCover(model.record, playerName, ::finish, onBlocks = {
                            model.update { reset(model.clock()) }
                            model.pause(false)
                            model.session++
                            model.screen = ArcadePage.BLOCKS
                        }, onTateti = {
                            model.tateti = TatetiBoard()
                            model.screen = ArcadePage.TATETI
                        }, onSnake = {
                            model.resetSnake()
                            model.screen = ArcadePage.SNAKE
                        })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        settings.registerOnSharedPreferenceChangeListener(events)
    }

    override fun onResume() {
        super.onResume()
        model.foreground = true
    }

    override fun onPause() {
        model.foreground = false
        model.snakePaused = true
        stopGameListening()
        super.onPause()
    }

    override fun onStop() {
        model.pause(true)
        settings.unregisterOnSharedPreferenceChangeListener(events)
        super.onStop()
    }

    private fun openSector() {
        stopGameListening()
        model.pause(true)
        model.snakePaused = true
        model.screen = ArcadePage.COVER
    }

    private fun requiredPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun toggleListening() {
        if (attached) {
            stopGameListening()
            return
        }
        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startGameListening() else permissions.launch(missing.toTypedArray())
    }

    private fun startGameListening() {
        if (AlarmEffectsService.activeId >= 0) {
            microphone = getString(R.string.games_microphone_alarm)
            return
        }
        microphone = getString(R.string.games_microphone_starting)
        detected = ""
        requestedAt = SystemClock.elapsedRealtime()
        try {
            ContextCompat.startForegroundService(this,
                Intent(this, AuroraSoundMonitorService::class.java).setAction(AuroraSoundMonitorService.START_GAME))
            attached = true
        } catch (_: IllegalStateException) {
            microphone = getString(R.string.games_microphone_unavailable)
        } catch (_: SecurityException) {
            microphone = getString(R.string.games_microphone_permission)
        }
    }

    private fun updateMicrophone() {
        if (!attached) return
        listening = settings.getBoolean(AuroraSoundMonitorService.KEY_GAME_ACTIVE, false)
        val error = settings.getString(AuroraSoundMonitorService.KEY_ERROR, "").orEmpty()
        microphone = if (listening) getString(R.string.games_microphone_on) else error.ifBlank { getString(R.string.games_microphone_off) }
        if (!listening && !settings.getBoolean(AuroraSoundMonitorService.KEY_ACTIVE, false)) {
            attached = false
            detected = ""
        } else if (settings.getLong(AuroraSoundMonitorService.KEY_GAME_LAST, 0L) >= requestedAt) {
            detected = settings.getString(AuroraSoundMonitorService.KEY_GAME_TEXT, "").orEmpty()
        }
    }

    private fun stopGameListening() {
        if (attached) {
            attached = false
            runCatching { startService(Intent(this, AuroraSoundMonitorService::class.java).setAction(AuroraSoundMonitorService.STOP_GAME)) }
        }
        listening = false
        detected = ""
        microphone = getString(R.string.games_microphone_off)
    }
}

internal val blockColors = listOf(Color.Black, cyan, yellow, magenta, Color(0xFF76E7FF),
    Color(0xFFB6FB69), Color(0xFFFF8BD9), Color(0xFF9895FF))

@Composable
private fun BlockScreen(
    model: NeonGameModel, playerName: String, microphone: String, detected: String, listening: Boolean,
    toggleMic: () -> Unit, finish: () -> Unit, onHaptics: (Boolean) -> Unit, achieved: (Int) -> Unit
) {
    val game = model.game
    @Suppress("UNUSED_VARIABLE") val updates = model.revision
    val rows = game.pending
    val effect = remember { Animatable(1f) }
    var confirmRestart by remember { mutableStateOf(false) }
    BackHandler(onBack = finish)
    val view = LocalView.current
    LaunchedEffect(model.session, model.paused, updates) {
        if (!model.paused && !game.ended && rows.isEmpty()) {
            delay((game.nextEvent() - model.clock()).coerceAtLeast(1))
            val prior = game.board
            model.update { tick(model.clock()) }
            if (prior !== game.board && model.blockHaptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    LaunchedEffect(rows, model.paused, model.session) {
        if (rows.isNotEmpty() && !model.paused) {
            effect.snapTo(0f)
            val animation = launch { effect.animateTo(1f, tween(NeonBlocks.CLEAR_MS.toInt(), easing = LinearEasing)) }
            delay(NeonBlocks.CLEAR_MS)
            animation.cancel()
            model.update { removeLines(model.clock()) }
            if (model.blockHaptics) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            achieved(game.score)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
        NeonHeader("Bloques de neón", finish) {
            NeonOverflow("Opciones de la partida",
                linkedMapOf("pause" to if (model.paused) "Continuar" else "Pausar", "reset" to "Reiniciar", "haptics" to if (model.blockHaptics) "Desactivar vibración del juego" else "Activar vibración del juego",
                    "exit" to "Salir")) { route ->
                when (route) {
                    "pause" -> model.pause(!model.paused)
                    "reset" -> { confirmRestart = true; model.pause(true) }
                    "haptics" -> onHaptics(!model.blockHaptics)
                    "exit" -> finish()
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val landscape = maxWidth > maxHeight * 1.4f && maxWidth >= 560.dp
            if (landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BlockPlayfield(model, updates, effect, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(.9f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        GameDetails(game.score, game.next, model.record, playerName, microphone, detected, listening, toggleMic)
                        BlockResume(model)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    GameDetails(game.score, game.next, model.record, playerName, microphone, detected, listening, toggleMic)
                    BlockPlayfield(model, updates, effect, Modifier.weight(1f).fillMaxWidth())
                    BlockResume(model)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    if (confirmRestart) {
        AlertDialog(onDismissRequest = { confirmRestart = false }, title = { Text("¿Reiniciar partida?") },
            text = { Text("El récord personal se conserva.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestart = false
                    model.update { reset(model.clock()) }
                    model.session++
                    model.pause(false)
                }) { Text("Reiniciar") }
            },
            dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Cancelar") } })
    }
}

@Composable
private fun GameDetails(score: Int, next: BlockShape, record: Int, playerName: String, microphone: String, detected: String, listening: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            if (playerName.isNotBlank()) Text(playerName, color = cyan, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            Text("Puntos  $score", color = yellow, fontFamily = graffiti, fontSize = 20.sp)
            Text("Récord  $record", color = cyan, style = MaterialTheme.typography.labelMedium)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Próxima", style = MaterialTheme.typography.labelMedium)
            Canvas(Modifier.size(width = 64.dp, height = 38.dp).semantics { contentDescription = "Forma de la próxima pieza" }) {
                val step = min(size.width / 5, size.height / 3)
                next.cells.forEach { cell ->
                    neonCell(size.width / 2 + (cell.x - .5f) * step,
                        size.height / 2 + (cell.y - .6f) * step, step, blockColors[next.ink])
                }
            }
        }
        TextButton(onClick = toggle, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (listening) R.string.games_stop_listening else R.string.games_listen), color = cyan)
        }
    }
    Text(detected.ifBlank { microphone }, color = if (detected.isEmpty()) Color(0xFFC6CBD2) else yellow,
        style = MaterialTheme.typography.labelMedium, maxLines = 2,
        modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp).semantics { liveRegion = LiveRegionMode.Polite })
    if (listening) SoundApproximationNotice(inGame = true)
}

@Composable
private fun BlockResume(model: NeonGameModel) {
    if (model.paused || model.game.ended) {
        OutlinedButton(onClick = {
            if (model.game.ended) { model.update { reset(model.clock()) }; model.session++ }
            model.pause(false)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (model.game.ended) "Jugar otra vez" else "Continuar partida")
        }
    }
}

@Composable
private fun BlockPlayfield(model: NeonGameModel, revision: Int, effect: Animatable<Float, *>, modifier: Modifier) {
    val view = LocalView.current
    val enabled = model.foreground && !model.paused && !model.game.ended && model.game.pending.isEmpty()
    fun press(feedback: Int, action: NeonBlocks.() -> Unit) {
        if (!model.foreground || model.paused || model.game.ended || model.game.pending.isNotEmpty()) return
        val before = model.game.active
        val board = model.game.board
        model.update(action)
        if (model.blockHaptics && (before != model.game.active || board !== model.game.board)) {
            view.performHapticFeedback(feedback)
        }
    }
    Box(modifier) {
        GameBoard(model.game, revision, effect, Modifier.matchParentSize())
        Column(Modifier.matchParentSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                BlockSide("←", stringResource(R.string.blocks_left), enabled, Modifier.weight(1f).fillMaxHeight()) {
                    press(HapticFeedbackConstants.CLOCK_TICK) { shift(-1, model.clock()) }
                }
                BlockTap("↻", stringResource(R.string.blocks_rotate), enabled, Modifier.weight(1f).fillMaxHeight()) {
                    press(HapticFeedbackConstants.KEYBOARD_TAP) { turn(model.clock()) }
                }
                BlockSide("→", stringResource(R.string.blocks_right), enabled, Modifier.weight(1f).fillMaxHeight()) {
                    press(HapticFeedbackConstants.CLOCK_TICK) { shift(1, model.clock()) }
                }
            }
            BlockTap("↓", stringResource(R.string.blocks_drop), enabled, Modifier.fillMaxWidth().height(52.dp)) {
                press(HapticFeedbackConstants.LONG_PRESS) { hardDrop(model.clock()) }
            }
        }
    }
}

@Composable
private fun BlockTap(symbol: String, label: String, enabled: Boolean, modifier: Modifier, action: () -> Unit) {
    Box(modifier.clickable(enabled = enabled, role = Role.Button, onClick = action)
        .semantics { contentDescription = label }, contentAlignment = Alignment.BottomCenter) {
        Text(symbol, color = if (enabled) cyan else Color.Gray, fontSize = 25.sp,
            modifier = Modifier.background(Color.Black.copy(alpha = .78f), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp))
    }
}

@Composable
private fun BlockSide(symbol: String, label: String, enabled: Boolean, modifier: Modifier, action: () -> Unit) {
    val invoke by rememberUpdatedState(action)
    var pressed by remember { mutableStateOf(false) }
    Box(modifier.background(if (pressed) cyan.copy(alpha = .12f) else Color.Transparent)
        .semantics {
            contentDescription = label
            role = Role.Button
            if (!enabled) disabled()
            onClick { if (enabled) invoke(); enabled }
        }.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(onPress = {
                pressed = true
                invoke()
                kotlinx.coroutines.coroutineScope {
                    val repeat = launch {
                        delay(220)
                        while (true) { invoke(); delay(82) }
                    }
                    try { tryAwaitRelease() } finally { repeat.cancel(); pressed = false }
                }
            })
        }, contentAlignment = Alignment.BottomCenter) {
        Text(symbol, color = if (enabled) cyan else Color.Gray, fontSize = 25.sp,
            modifier = Modifier.background(Color.Black.copy(alpha = .78f), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp))
    }
}

@Composable
private fun GameBoard(game: NeonBlocks, revision: Int, effect: Animatable<Float, *>, modifier: Modifier) {
    val pieces = remember(revision) { game.active?.positions().orEmpty() }
    val rows = game.pending
    val shadow = remember(revision) { game.landing()?.positions().orEmpty() }
    Canvas(modifier.padding(vertical = 4.dp).semantics { contentDescription = "Tablero de bloques" }) {
        val step = min(size.width / NeonBlocks.WIDTH, size.height / NeonBlocks.HEIGHT)
        val left = (size.width - step * NeonBlocks.WIDTH) / 2
        val top = (size.height - step * NeonBlocks.HEIGHT) / 2
        val field = Size(step * NeonBlocks.WIDTH, step * NeonBlocks.HEIGHT)
        drawRect(Color(0xFF090B11), Offset(left, top), field)
        for (row in 0 until NeonBlocks.HEIGHT) {
            for (col in 0 until NeonBlocks.WIDTH) {
                val x = left + col * step
                val y = top + row * step
                drawRect(Color(0xFF171D26), Offset(x, y), Size(step, step), style = Stroke(1f))
                val value = game.board[row][col]
                if (value != 0) neonCell(x, y, step, blockColors[value])
            }
        }
        shadow.forEach { cell ->
            drawRoundRect(cyan.copy(alpha = .38f), Offset(left + cell.x * step + 2f, top + cell.y * step + 2f),
                Size((step - 4f).coerceAtLeast(0f), (step - 4f).coerceAtLeast(0f)), CornerRadius(step * .12f), style = Stroke(1.3f))
        }
        pieces.forEach { cell -> neonCell(left + cell.x * step, top + cell.y * step, step, blockColors[game.active?.shape?.ink ?: 0]) }
        drawRect(Brush.linearGradient(listOf(cyan, magenta, yellow)), Offset(left, top), field, style = Stroke(1.5f))
        val progress = effect.value
        rows.forEach { row ->
            val y = top + row * step
            drawRect(Brush.horizontalGradient(listOf(cyan, yellow, magenta)), Offset(left, y),
                Size(field.width, step), alpha = .62f + .32f * (1f - progress))
            if (progress < 1f) {
                repeat(18) { particle ->
                    val phase = particle * 2.19f
                    val x = left + (particle + .5f) * field.width / 18
                    drawCircle(blockColors[1 + particle % 3].copy(alpha = 1f - progress),
                        radius = step * .095f, center = Offset(x + cos(phase) * step * .7f * progress,
                            y + step / 2 + sin(phase) * step * 1.2f * progress))
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.neonCell(x: Float, y: Float, step: Float, ink: Color) {
    if (step <= 0f) return
    val edge = step * .10f
    val corner = CornerRadius(step * .16f)
    val cell = Size(step - edge * 2, step - edge * 2)
    val start = Offset(x + edge, y + edge)
    drawRoundRect(ink.copy(alpha = .15f), Offset(x, y), Size(step, step), corner)
    drawRoundRect(Brush.linearGradient(listOf(ink, ink.copy(alpha = .33f)), start, Offset(x + step, y + step)), start, cell, corner)
    drawRoundRect(ink.copy(alpha = .8f), start, cell, corner, style = Stroke(step * .055f))
    drawLine(Color.White.copy(alpha = .64f), Offset(x + step * .28f, y + step * .24f),
        Offset(x + step * .72f, y + step * .24f), step * .055f)
}

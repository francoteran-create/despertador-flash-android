package com.despertadorflash

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.sin

internal data class SoundStageReading(val label: String, val score: Int, val accepted: Boolean) {
    val higherConfidence get() = accepted
    val title get() = label.removePrefix("POSIBLE ").ifBlank { "Sonido sin identificar" }
    val qualifier get() = if (higherConfidence) "Detección confirmada · IA $score/100" else "Detección probable · IA $score/100"
}

internal class SoundStage(activity: SenseActivity) {
    private var running by mutableStateOf(false)
    private var status by mutableStateOf("Micrófono apagado")
    private var detail by mutableStateOf("")
    private var readings by mutableStateOf(emptyList<SoundStageReading>())
    private val spectrum = mutableStateOf<MusicSpectrum.Result?>(null)
    private var signalPresent by mutableStateOf(false)
    private var speakerMode by mutableStateOf(false)
    private var onPainted: Runnable? = null
    val view = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { SoundStageScreen(running, status, detail, readings, spectrum, signalPresent, speakerMode, { onPainted.also { onPainted = null } }, activity::performSoundAction) }
    }

    fun status(active: Boolean, info: String, extra: String) {
        running = active
        status = info
        detail = extra
        if (!active) clearSignal()
    }

    fun route(speaker: Boolean) { speakerMode = speaker }

    fun clearSignal() {
        if (readings.isNotEmpty()) readings = emptyList()
        clearSpectrum()
    }

    fun clearSpectrum() {
        spectrum.value = null
        onPainted = null
        signalPresent = false
    }

    fun showSpectrum(reading: MusicSpectrum.Result, painted: Runnable) {
        onPainted = painted
        spectrum.value = reading
        signalPresent = reading.spectrum.any { it > 0f }
    }

    fun detections(items: List<SoundLiveWindow.Item>, confirmed: Map<String, Long>, now: Long) {
        readings = items.map { item ->
            val acceptedAt = confirmed[item.label]
            SoundStageReading(item.label, item.score, acceptedAt != null && now - acceptedAt in 0..SoundLiveWindow.LIVE_MS)
        }
    }
}

internal val graffiti = FontFamily(Font(R.font.permanent_marker))
private val stageColors = darkColorScheme(
    primary = yellow, onPrimary = Color.Black, secondary = cyan, tertiary = magenta,
    background = Color.Black, surface = nearBlack, onSurface = Color.White
)
private val secondaries = linkedMapOf(
    "history" to "Historial de sonidos", "sensitivity" to "Sensibilidad",
    "alerts" to "Configuración de alertas", "vibration" to "Vibración", "flash" to "Flash",
    "input" to "Fuente del micrófono", "diagnostic" to "Diagnóstico", "lab" to "Laboratorio y enseñar un sonido", "records" to "Registros guardados", "preferences" to "Preferencias",
    "assist" to "Asistente de fotos y sonidos", "voice" to "Transcripción y traducción",
    "spectrum" to "Espectro e intensidad", "rotate" to "Cambiar orientación"
)

@Composable
internal fun SoundStageScreen(
    active: Boolean, status: String, detail: String, readings: List<SoundStageReading>,
    spectrum: State<MusicSpectrum.Result?>, signalPresent: Boolean, speakerMode: Boolean = false,
    painted: () -> Runnable? = { null }, action: (String) -> Unit
) {
    val backDescription = stringResource(R.string.brand_back, stringResource(R.string.brand_name))
    MaterialTheme(colorScheme = stageColors) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                val compact = maxHeight < 510.dp
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(50.dp), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { action("back") },
                            modifier = Modifier.align(Alignment.CenterStart).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = backDescription }) {
                            Text("‹", color = cyan, fontSize = 27.sp)
                        }
                        NeonLogo(stringResource(R.string.brand_logo_asset), Modifier.width(44.dp))
                        ExperimentalSpeakerControl(speakerMode, Modifier.align(Alignment.CenterEnd)) { action("speaker") }
                    }
                    if (speakerMode) Text(stringResource(R.string.capture_route_hint), color = yellow,
                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 4.dp))
                    if (compact) {
                        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SoundScene(active, status, detail, readings, spectrum, signalPresent, painted, Modifier.weight(1f).fillMaxHeight(), true)
                            Column(Modifier.widthIn(max = 280.dp).fillMaxWidth(.39f).padding(start = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                StageControl(true, !active) { action("start") }
                                StageControl(false, active) { action("stop") }
                            }
                        }
                    } else {
                        SoundScene(active, status, detail, readings, spectrum, signalPresent, painted, Modifier.weight(1f).fillMaxWidth(), false)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                            Box(Modifier.weight(1f)) { StageControl(true, !active) { action("start") } }
                            Box(Modifier.weight(1f)) { StageControl(false, active) { action("stop") } }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SoundApproximationNotice(Modifier.weight(1f).padding(end = 8.dp))
                        TextButton(onClick = { action("personal") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Mis sonidos", color = cyan) }
                        NeonOverflow("Opciones de sonidos", secondaries, action)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentalSpeakerControl(active: Boolean, modifier: Modifier = Modifier, change: () -> Unit) {
    val label = stringResource(R.string.capture_speaker_toggle)
    val state = stringResource(if (active) R.string.capture_route_on else R.string.capture_route_off)
    val shape = RoundedCornerShape(15.dp)
    val tint = if (active) yellow else Color(0xFFADC0CC)
    Box(modifier.size(48.dp)
        .background(if (active) yellow.copy(alpha = .15f) else Color.Transparent, shape)
        .border(1.dp, tint.copy(alpha = if (active) 1f else .35f), shape)
        .toggleable(value = active, role = Role.Switch, onValueChange = { change() })
        .semantics { contentDescription = label; stateDescription = state },
        contentAlignment = Alignment.Center) {
        NeonSpeakerIcon(tint, Modifier.size(24.dp))
    }
}

@Composable
internal fun NeonSpeakerIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.width / 24
        val cone = Path().apply {
            moveTo(2 * unit, 9 * unit); lineTo(7 * unit, 9 * unit); lineTo(13 * unit, 4 * unit)
            lineTo(13 * unit, 20 * unit); lineTo(7 * unit, 15 * unit); lineTo(2 * unit, 15 * unit); close()
        }
        drawPath(cone, tint)
        drawArc(tint, -55f, 110f, false, Offset(10 * unit, 6 * unit),
            androidx.compose.ui.geometry.Size(11 * unit, 12 * unit), style = Stroke(1.7f * unit))
        drawArc(tint, -46f, 92f, false, Offset(10 * unit, 2 * unit),
            androidx.compose.ui.geometry.Size(15 * unit, 20 * unit), style = Stroke(1.7f * unit))
    }
}

internal const val SOUND_APPROXIMATION_WARNING =
    "El reconocimiento de sonidos es aproximado y puede cometer errores. No confíes exclusivamente en la app para tu seguridad o situaciones de emergencia."

@Composable
internal fun SoundApproximationNotice(modifier: Modifier = Modifier, inGame: Boolean = false) {
    Text(
        if (inGame) stringResource(R.string.games_approximation_notice)
        else SOUND_APPROXIMATION_WARNING,
        modifier = modifier,
        color = Color(0xFFD0CDCF),
        style = MaterialTheme.typography.labelSmall
    )
}

@Composable
private fun SoundScene(
    active: Boolean, status: String, detail: String, readings: List<SoundStageReading>,
    spectrum: State<MusicSpectrum.Result?>, signalPresent: Boolean, painted: () -> Runnable?, modifier: Modifier, compact: Boolean
) {
    val event = readings.firstOrNull()
    val waveformVisible = active && signalPresent
    val phase = neonPhase(active && (event != null || waveformVisible))
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(status, color = if (active) cyan else Color(0xFFD0CDCF), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        AndroidView(factory = ::MusicSpectrumView,
            modifier = Modifier.fillMaxWidth().height(if (compact) 100.dp else 160.dp),
            update = { view ->
                val reading = spectrum.value
                if (reading == null) view.reset() else if (reading !== view.tag) view.show(reading, painted())
                view.tag = reading
            })
        SoundArtwork(event?.let { soundArt(it.label) } ?: if (waveformVisible) SoundArt.UNKNOWN else SoundArt.IDLE, phase,
            Modifier.size(if (compact) 76.dp else 152.dp))
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(event?.title ?: when {
                waveformVisible -> "Sonido sin identificar"
                active -> "Escuchando…"
                else -> "Escuchar sonidos"
            }, fontFamily = graffiti, fontSize = if (compact) 23.sp else 34.sp,
                lineHeight = if (compact) 27.sp else 38.sp, color = Color.White,
                textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            if (event != null) {
                Text(event.qualifier, color = if (event.higherConfidence) cyan else yellow, textAlign = TextAlign.Center)
                if (readings.size > 1) {
                    Text(readings.drop(1).joinToString(" · ") { "${it.label} ${it.score}/100" },
                        color = Color(0xFFD0CDCF), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                }
            } else if (!active && detail.isNotBlank()) {
                Text(detail, color = Color(0xFFD0CDCF), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun StageControl(
    start: Boolean, enabled: Boolean, startLabel: String = "Escuchar", stopLabel: String = "Detener",
    activate: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) .96f else 1f, label = "Control de escucha")
    val tint = if (start) cyan else magenta
    val shape = RoundedCornerShape(21.dp)
    val title = if (start) startLabel else stopLabel
    Button(
        onClick = activate, enabled = enabled, interactionSource = interactions, shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = tint.copy(alpha = .13f), contentColor = tint,
            disabledContainerColor = Color(0xFF121416), disabledContentColor = Color(0xFF92999E)
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .border(if (focused) 3.dp else 1.5.dp,
                Brush.linearGradient(if (enabled) listOf(tint, yellow) else listOf(Color(0xFF50565A), Color(0xFF353A3D))), shape)
            .semantics { contentDescription = if (start) "Iniciar escucha" else "Detener escucha" }
            .testTag(if (start) "soundStart" else "soundStop"),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val iconTint = LocalContentColor.current
            Canvas(Modifier.size(28.dp)) { speakerIcon(iconTint, !start) }
            Text(title, fontFamily = graffiti, fontSize = 17.sp)
        }
    }
}

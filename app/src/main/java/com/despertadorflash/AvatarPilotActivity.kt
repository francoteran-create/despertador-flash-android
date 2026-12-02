package com.despertadorflash

import android.animation.ValueAnimator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class PilotEye(val x: Float, val y: Float, val width: Float)
private data class PilotPortrait(val id: String, val skin: Color, val eyes: List<PilotEye>)

class AvatarPilotActivity : ComponentActivity() {
    private var active by mutableStateOf(false)
    private var motion by mutableStateOf(false)
    private var paused by mutableStateOf(false)
    private var frames = 0
    private var aboveBudget = 0
    private var measuredFrames by mutableIntStateOf(0)
    private var slowFrames by mutableIntStateOf(0)
    private var frameListener: Window.OnFrameMetricsAvailableListener? = null
    private val portraits = listOf(
        PilotPortrait("mujeres_mujer_negra_afro", Color(0xffab653b),
            listOf(PilotEye(374f, 88f, 22f), PilotEye(416f, 85f, 14f))),
        PilotPortrait("hombres_hombre_gordito", Color(0xffe99a60),
            listOf(PilotEye(320f, 92f, 22f), PilotEye(355f, 83f, 16f)))
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = cyan, surface = nearBlack)) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp)) {
                    NeonHeader(stringResource(R.string.avatar_pilot_title), ::finish)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.avatar_pilot_help))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { paused = !paused; resetMeasurements() },
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(if (paused) R.string.avatar_pilot_resume else R.string.avatar_pilot_pause))
                            }
                            TextButton(onClick = ::resetMeasurements, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.avatar_pilot_reset))
                            }
                        }
                        if (measuredFrames > 0) Text(stringResource(R.string.avatar_pilot_measurements, measuredFrames, slowFrames))
                        portraits.forEach { pilot ->
                            NeonIdentity.catalog(this@AvatarPilotActivity)?.portraits?.firstOrNull { it.id == pilot.id }?.let {
                                Portrait(it, pilot)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        active = true
        motion = if (android.os.Build.VERSION.SDK_INT >= 26) ValueAnimator.areAnimatorsEnabled()
        else android.provider.Settings.Global.getFloat(contentResolver, "animator_duration_scale", 1f) != 0f
        frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (duration > 0) {
                frames++
                if (duration > 16_666_667L) aboveBudget++
                if (frames % 30 == 0) {
                    measuredFrames = frames
                    slowFrames = aboveBudget
                }
            }
        }.let { listener ->
            runCatching {
                window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
                listener
            }.getOrNull()
        }
    }

    override fun onPause() {
        active = false
        frameListener?.let(window::removeOnFrameMetricsAvailableListener)
        frameListener = null
        super.onPause()
    }

    private fun resetMeasurements() {
        frames = 0
        aboveBudget = 0
        measuredFrames = 0
        slowFrames = 0
    }

    @Composable
    private fun Portrait(portrait: NeonPortrait, pilot: PilotPortrait) {
        val bitmap = remember(portrait.asset) { NeonIdentity.bitmap(this, portrait.asset, 450)?.asImageBitmap() } ?: return
        val response = remember { Animatable(0f) }
        val breath = remember { Animatable(0f) }
        val blink = remember { Animatable(0f) }
        var taps by remember { mutableIntStateOf(0) }
        var playedTap by remember { mutableIntStateOf(0) }
        val animate = motion && !paused
        LaunchedEffect(active, animate, taps) {
            if (!active || !animate) {
                playedTap = taps
                response.snapTo(0f)
            } else if (taps != playedTap) {
                playedTap = taps
                response.snapTo(1f)
                response.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            }
        }
        LaunchedEffect(active, animate) {
            if (!active || !animate) breath.snapTo(0f)
            else while (isActive) {
                breath.animateTo(1f, tween(1600))
                breath.animateTo(0f, tween(1600))
            }
        }
        LaunchedEffect(active, animate) {
            blink.snapTo(0f)
            if (active && animate) while (isActive) {
                delay(4100L)
                blink.animateTo(1f, tween(75))
                blink.animateTo(0f, tween(105))
            }
        }
        val action = stringResource(R.string.avatar_pilot_react, portrait.label)
        Column(Modifier.fillMaxWidth()) {
            Text(portrait.label, style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().aspectRatio(.8f)
                .clickable(onClickLabel = action, role = Role.Button) { taps++ }
                .graphicsLayer {
                    val scale = 1f - breath.value * .008f - response.value * .018f
                    scaleX = scale
                    scaleY = scale
                    translationY = -3.dp.toPx() * breath.value
                }) {
                Image(bitmap, contentDescription = portrait.label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Canvas(Modifier.fillMaxSize()) {
                    if (blink.value > .05f) pilot.eyes.forEach { eye ->
                        val center = Offset(size.width * eye.x / 720f, size.height * eye.y / 900f)
                        val width = size.width * eye.width / 720f
                        val height = size.height * 10f / 900f * blink.value
                        drawOval(pilot.skin, topLeft = center - Offset(width / 2, height / 2), size = Size(width, height))
                        drawLine(Color(0xff352029), center - Offset(width / 2, 0f),
                            center + Offset(width / 2, 0f), strokeWidth = 1.dp.toPx(), alpha = blink.value)
                    }
                    if (response.value > 0f) drawCircle(cyan.copy(alpha = response.value * .25f),
                        radius = size.minDimension * (.25f + .25f * (1 - response.value)))
                }
            }
        }
    }
}

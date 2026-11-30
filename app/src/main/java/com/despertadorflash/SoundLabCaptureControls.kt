package com.despertadorflash

import android.content.Context
import android.media.AudioDeviceInfo
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

internal data class LabCapturePlan(
    val source: SoundRecordingRoute.Source = SoundRecordingRoute.Source.VOICE_RECOGNITION,
    val speaker: Boolean = false,
    val deviceId: Int? = null,
    val gain: SoundRecordingRoute.Effect = SoundRecordingRoute.Effect.DEFAULT,
    val noise: SoundRecordingRoute.Effect = SoundRecordingRoute.Effect.DEFAULT,
    val far: Boolean = false,
    val centimeters: String = "",
    val expected: String = "POSIBLE TIMBRE DE PUERTA"
)

internal class LabCaptureMetrics(val plan: LabCapturePlan) {
    private var samples = 0L
    private var energy = 0.0
    private var clipped = 0L
    private var peak = 0.0
    private var confirmed = 0
    private var route = ""

    @Synchronized fun add(level: SoundLabLevel, route: String) {
        samples += level.samples
        energy += level.rms * level.rms * level.samples
        clipped += level.clipped
        peak = maxOf(peak, level.peak)
        this.route = route
    }

    @Synchronized fun heard(labels: List<String>) {
        if (plan.expected in labels) confirmed++
    }

    @Synchronized fun summary(context: Context): String? {
        if (samples == 0L) return null
        val distance = context.getString(if (plan.far) R.string.capture_distance_far else R.string.capture_distance_near)
        val distanceLabel = if (plan.centimeters.isBlank()) distance else context.getString(R.string.capture_distance_value, distance, plan.centimeters)
        val rms = kotlin.math.sqrt(energy / samples)
        val level = SoundLabLevel(rms, peak, 0, 1)
        return context.getString(R.string.capture_comparison_report, plan.source.name, distanceLabel, plan.expected,
            level.rmsDb, level.peakDb, clipped, samples, confirmed) + "\n" + route
    }
}

@Composable
internal fun LabCaptureControls(
    context: Context,
    plan: LabCapturePlan,
    editable: Boolean,
    devices: List<AudioDeviceInfo>,
    labels: List<String>,
    update: (LabCapturePlan) -> Unit
) {
    Text(stringResource(R.string.capture_lab_title), color = yellow, style = MaterialTheme.typography.titleMedium)
    LabChoice(stringResource(R.string.capture_source_setting, plan.source.name), editable,
        SoundRecordingRoute.Source.entries, { it.name }) {
        update(plan.copy(source = it, speaker = it == SoundRecordingRoute.Source.VOICE_COMMUNICATION && plan.speaker))
    }
    if (plan.source == SoundRecordingRoute.Source.VOICE_COMMUNICATION) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(checked = plan.speaker, enabled = editable, onCheckedChange = { update(plan.copy(speaker = it)) })
            Text(stringResource(R.string.capture_speaker_toggle), modifier = Modifier.weight(1f))
        }
    }
    val default = stringResource(R.string.capture_default_setting)
    val deviceNames = devices.associate { it.id to SoundRecordingRoute.deviceName(context, it) }
    LabChoice(stringResource(R.string.capture_microphone_setting, deviceNames[plan.deviceId] ?: default), editable,
        listOf<Int?>(null) + deviceNames.keys, { deviceNames[it] ?: default }) {
        update(plan.copy(deviceId = it))
    }
    val effectNames = mapOf(
        SoundRecordingRoute.Effect.DEFAULT to default,
        SoundRecordingRoute.Effect.ENABLED to stringResource(R.string.capture_effect_enabled),
        SoundRecordingRoute.Effect.DISABLED to stringResource(R.string.capture_effect_disabled)
    )
    LabChoice(stringResource(R.string.capture_gain_setting, effectNames.getValue(plan.gain)), editable,
        SoundRecordingRoute.Effect.entries, effectNames::getValue) { update(plan.copy(gain = it)) }
    LabChoice(stringResource(R.string.capture_noise_setting, effectNames.getValue(plan.noise)), editable,
        SoundRecordingRoute.Effect.entries, effectNames::getValue) { update(plan.copy(noise = it)) }
    val near = stringResource(R.string.capture_distance_near)
    val far = stringResource(R.string.capture_distance_far)
    LabChoice(stringResource(R.string.capture_distance_setting, if (plan.far) far else near), editable,
        listOf(false, true), { if (it) far else near }) { update(plan.copy(far = it)) }
    OutlinedTextField(plan.centimeters, { update(plan.copy(centimeters = it.filter { char -> char in '0'..'9' }.take(5))) },
        enabled = editable, modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(R.string.capture_distance_cm)) })
    LabChoice(stringResource(R.string.capture_expected_setting, plan.expected), editable, labels, { it }) {
        update(plan.copy(expected = it))
    }
    Text(stringResource(R.string.capture_distance_help), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun <T> LabChoice(title: String, enabled: Boolean, choices: List<T>, label: (T) -> String, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(title) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { value ->
                DropdownMenuItem(text = { Text(label(value)) }, onClick = { select(value); open = false })
            }
        }
    }
}

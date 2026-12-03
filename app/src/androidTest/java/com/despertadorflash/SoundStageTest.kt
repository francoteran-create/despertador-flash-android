package com.despertadorflash

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SoundStageTest {
    @get:Rule val compose = createComposeRule()

    @Test fun controlsAreAccessibleAndStartAndStopOneSession() {
        val listening = mutableStateOf(false)
        val actions = mutableListOf<String>()
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent {
            SoundStageScreen(listening.value, "", "", emptyList(), wave, false) {
                actions += it
                listening.value = it == "start"
            }
        }
        compose.onNodeWithContentDescription("Iniciar escucha").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Iniciar escucha").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Detener escucha").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Detener escucha").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("start", "stop"), actions) }
    }

    @Test fun personalSoundsCanBeOpenedWithoutOverflow() {
        val actions = mutableListOf<String>()
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent { SoundStageScreen(false, "", "", emptyList(), wave, false) { actions += it } }
        compose.onNodeWithText("Mis sonidos").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("personal"), actions) }
    }

    @Test fun secondaryMenuRoutesHistorySensitivityAndPreferences() {
        val actions = mutableListOf<String>()
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent { SoundStageScreen(false, "", "", emptyList(), wave, false) { actions += it } }
        listOf("Historial de sonidos", "Sensibilidad", "Preferencias", "Laboratorio y enseñar un sonido").forEach { title ->
            compose.onNodeWithContentDescription("Opciones de sonidos").performClick()
            compose.onNodeWithText(title).performScrollTo().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("history", "sensitivity", "preferences", "lab"), actions) }
    }

    @Test fun possibleHypothesesDoNotDisplayAsHigherConfidence() {
        val reading = mutableStateOf(SoundStageReading("POSIBLE TIMBRE DE PUERTA", 90, false))
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent { SoundStageScreen(true, "Escuchando", "", listOf(reading.value), wave, false) {} }
        compose.onNodeWithText("Detección probable · IA 90/100").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { reading.value = reading.value.copy(accepted = true) }
        compose.onNodeWithText("Detección confirmada · IA 90/100").assertIsDisplayed()
    }

    @Test fun theApproximationWarningRemainsVisibleWithTheMicrophoneOff() {
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent { SoundStageScreen(false, "", "", emptyList(), wave, false) {} }
        compose.onNodeWithText("El reconocimiento de sonidos es aproximado y puede cometer errores.",
            substring = true).assertIsDisplayed()
    }

    @Test fun theSpeakerControlTogglesDuringListeningWithoutTurningOffTheStage() {
        val speaker = mutableStateOf(false)
        val wave = mutableStateOf<MusicSpectrum.Result?>(null)
        compose.setContent {
            SoundStageScreen(true, "Escuchando", "", emptyList(), wave, false, speaker.value) {
                if (it == "speaker") speaker.value = !speaker.value
            }
        }
        val toggle = compose.onNodeWithContentDescription("Modo experimental con altavoz")
        toggle.assertIsOff().performClick().assertIsOn()
        compose.onNodeWithContentDescription("Detener escucha").assertIsEnabled()
        toggle.performClick().assertIsOff()
    }
}

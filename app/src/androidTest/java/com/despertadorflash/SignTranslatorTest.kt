package com.despertadorflash

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class SignTranslatorTest {
    @get:Rule val compose = createAndroidComposeRule<SignTranslatorActivity>()

    @Test fun opensWithCameraOffAndListsInstalledPackages() {
        compose.onNodeWithText("BETA").assertIsDisplayed()
        compose.onNodeWithText("Esta función se encuentra en desarrollo.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cámara apagada").performScrollTo().assertExists()
        compose.onNodeWithText("RECONOCER", substring = false).assertHasClickAction()
        compose.onNodeWithText("Alfabeto ASL · Estados Unidos + mis señas").performScrollTo().assertExists()
        compose.onNodeWithText("Usar cámara trasera").performScrollTo().performClick()
        compose.onNodeWithText("Cámara apagada").performScrollTo().assertExists()
        compose.onNodeWithText("Usar cámara frontal").performScrollTo().assertHasClickAction()
        compose.onNodeWithText("Opciones de reconocimiento").performScrollTo().performClick()
        compose.onNodeWithText("Lengua de señas · Alfabeto ASL · Estados Unidos + mis señas").performScrollTo().performClick()
        compose.onNodeWithText("Modo personal").assertExists()
        compose.onNodeWithText("ASL · Estados Unidos").assertExists()
        compose.onNodeWithText("LSA · Argentina").assertDoesNotExist()
        compose.onNodeWithText("Modo personal").performClick()
        compose.onNodeWithText("Traducción experimental. Puede cometer errores de interpretación.").assertIsDisplayed()
    }

    @Test fun teachingKeepsRecordingVisibleAndRequiresMeaningBeforeOpeningCamera() {
        compose.onNodeWithText("ENSEÑAR UNA SEÑA").performScrollTo().performClick()
        compose.onNodeWithText("GRABAR SEÑA").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Escribí qué significa la seña para habilitar la grabación.").assertIsDisplayed()
        compose.onNodeWithText("¿Qué significa esta seña?").performScrollTo().performTextInput("Hola")
        compose.onNodeWithText("GRABAR SEÑA").assertIsEnabled()
        compose.onNodeWithText("Muestra 1 · pendiente").performScrollTo().assertExists()
        compose.onNodeWithText("Muestra 2 · pendiente").assertExists()
        compose.onNodeWithText("Muestra 3 · pendiente").assertExists()
        compose.onNodeWithText("GUARDAR EN MI DICCIONARIO").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("GRABAR SEÑA").assertIsDisplayed()
        compose.onNodeWithText("MI DICCIONARIO").performClick()
        compose.onNodeWithText("GRABAR SEÑA").assertDoesNotExist()
    }

    @Test fun teachingCanCheckTheHandDetectorWithoutEnteringAMeaning() {
        compose.onNodeWithText("ENSEÑAR UNA SEÑA").performScrollTo().performClick()
        compose.onNodeWithText("GRABAR SEÑA").assertIsNotEnabled()
        compose.onNodeWithText("PROBAR CÁMARA Y MANOS").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("DIAGNÓSTICO DE SEÑAS").performScrollTo().performClick()
        compose.onNodeWithText("Cámara y detector: cerrados").performScrollTo().assertExists()
        compose.onNodeWithText("Grabación: 0 cuadros válidos de 0.", substring = true).performScrollTo().assertExists()
    }

    @Test fun sharingAsksForConfirmationAndFullTextKeepsTheWarning() {
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Hola")
        compose.onNodeWithText("Compartir").performScrollTo().performClick()
        compose.onNodeWithText("Confirmar texto para compartir").assertIsDisplayed()
        compose.onNodeWithText("Elegir aplicación").assertHasClickAction()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onNodeWithText("Mostrar en horizontal").performScrollTo().performClick()
        compose.onNodeWithText("Hola").assertIsDisplayed()
        compose.onNodeWithText("Traducción experimental. Puede cometer errores de interpretación.").assertIsDisplayed()
    }

    @Test fun frequentlyUsedMessagesPersistAndStillRequireConfirmationToShare() {
        compose.onNodeWithText("Mensajes frecuentes").performScrollTo().performClick()
        compose.onNodeWithText("Nuevo mensaje frecuente").performScrollTo()
            .performTextInput("Por favor, escribí tu respuesta.")
        compose.onNodeWithText("Guardar", substring = false).performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Insertar").fetchSemanticsNodes().isNotEmpty() }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Mensajes frecuentes").performScrollTo().performClick()
        compose.onAllNodesWithText("Insertar").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Compartir").performScrollTo().performClick()
        compose.onNodeWithText("Confirmar texto para compartir").assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onAllNodesWithText("Eliminar").onFirst().performScrollTo().performClick()
    }
}

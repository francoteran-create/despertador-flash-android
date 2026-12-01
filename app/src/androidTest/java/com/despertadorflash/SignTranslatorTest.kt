package com.despertadorflash

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class SignTranslatorTest {
    @get:Rule val compose = createAndroidComposeRule<SignTranslatorActivity>()

    @Test fun opensWithCameraOffAndListsInstalledPackages() {
        compose.onNodeWithText("Cámara apagada").assertExists()
        compose.onNodeWithText("Iniciar").assertHasClickAction()
        compose.onNodeWithText("Usar cámara trasera").performClick()
        compose.onNodeWithText("Cámara apagada").assertExists()
        compose.onNodeWithText("Usar cámara frontal").assertHasClickAction()
        compose.onNodeWithText("Lengua de señas · Modo personal").performClick()
        compose.onNodeWithText("Modo personal").assertExists()
        compose.onNodeWithText("ASL · Estados Unidos").assertExists()
        compose.onNodeWithText("LSA · Argentina").assertDoesNotExist()
        compose.onNodeWithText("Modo personal").performClick()
        compose.onNodeWithText("Traducción experimental. Puede cometer errores de interpretación.").assertIsDisplayed()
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

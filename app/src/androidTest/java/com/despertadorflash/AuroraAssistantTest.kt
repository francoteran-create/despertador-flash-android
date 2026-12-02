package com.despertadorflash

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class AuroraAssistantTest {
    @get:Rule val compose = createAndroidComposeRule<AuroraAssistantActivity>()

    @Test fun externalChatRequiresConfirmationAndVoiceStartsDisabled() {
        compose.onNodeWithText("HACER SEÑAS").assertIsDisplayed()
        compose.onNode(isToggleable()).performScrollTo().assertIsOff()
        compose.onNodeWithText("ENVIAR").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Hola")
        compose.onNodeWithText("ENVIAR").performScrollTo().performClick()
        compose.onNodeWithText("Enviar con ChatGPT externo").assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onNodeWithText("Hola").assertExists()
        compose.onNodeWithText("Respuesta pendiente de importar.").assertDoesNotExist()
    }
}

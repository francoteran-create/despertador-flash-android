package com.despertadorflash

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class NeonGamesTest {
    @get:Rule val compose = createAndroidComposeRule<NeonGamesActivity>()

    @Test fun sectorOffersTatetiAndSnakeWithOptionalListening() {
        compose.onNodeWithText("Truco argentino").assertDoesNotExist()
        compose.onNodeWithText("Tatetí").performClick()
        compose.onNodeWithText("Dos jugadores").performClick()
        compose.onNodeWithText("Micrófono apagado").assertIsDisplayed()
        compose.onNodeWithText("ESCUCHAR").assertHasClickAction()
        listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 1 to 3).forEach { (row, column) ->
            compose.onNodeWithContentDescription("Fila $row, columna $column, vacía").performClick()
        }
        compose.onNodeWithText("¡Ganó X!").assertExists()
        compose.onNodeWithText("Reiniciar").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Fila 1, columna 1, vacía").assertExists()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Viborita").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Tablero de Viborita", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Micrófono apagado").assertIsDisplayed()
        compose.onNodeWithText("ESCUCHAR").assertHasClickAction()
        compose.onNodeWithText("Jugar").performScrollTo().performClick()
        compose.onNodeWithText("Nivel 1").assertIsDisplayed()
        val joystick = compose.onNodeWithContentDescription("Joystick de Viborita")
        joystick.performScrollTo().assertIsDisplayed()
        joystick.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        joystick.performTouchInput {
            down(center)
            moveTo(center - Offset(0f, height * .37f))
            up()
        }
        compose.onNodeWithText("Pausar").performScrollTo().performClick()
        joystick.assertIsNotEnabled()
    }

    @Test fun sectorOpensBoardAndExitsWithoutStartingTheMicrophone() {
        compose.onNodeWithText("Bloques de neón").performClick()
        compose.onNodeWithContentDescription("Tablero de bloques").assertIsDisplayed()
        compose.onNodeWithText("Micrófono apagado").assertIsDisplayed()
        listOf("←", "→", "↻", "↓").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithContentDescription("Mover a la izquierda").performTouchInput { click() }
        compose.onNodeWithContentDescription("Mover a la derecha").performTouchInput { click() }
        compose.onNodeWithContentDescription("Girar pieza").performTouchInput { click() }
        compose.onNodeWithContentDescription("Caída definitiva").performTouchInput { click() }
        compose.onNodeWithContentDescription("Opciones de la partida").performClick()
        compose.onNodeWithText("Pausar").performClick()
        compose.onNodeWithContentDescription("Caída definitiva").assertIsNotEnabled()
        compose.onNodeWithText("Continuar partida").performClick()
        compose.onNodeWithContentDescription("Opciones de la partida").performClick()
        compose.onNodeWithText("Salir").performClick()
        compose.onNodeWithText("Bloques de neón").assertIsDisplayed()
    }
}

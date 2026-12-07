package com.despertadorflash

import android.content.Intent
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GestureControlTest {
    @get:Rule val compose = createAndroidComposeRule<GestureControlActivity>()

    @Test fun opensWithCameraOffAndPracticeOnAndAllowsConfiguringSevenGestures() {
        compose.onNodeWithText("CONTROL GESTUAL").assertIsDisplayed()
        compose.onNodeWithText("INICIAR").assertIsEnabled()
        compose.onNodeWithText("DETENER").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Modo PRUEBA").assertIsOn()
        compose.onNodeWithText("Cámara apagada").assertIsDisplayed()
        listOf("Puño cerrado", "Mano abierta", "Índice arriba", "Pulgar abajo", "Pulgar arriba", "Victoria", "Te quiero")
            .forEach { expected -> compose.onNodeWithText(expected, substring = true).performScrollTo().assertExists() }
        compose.onNodeWithText("Puño cerrado", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Subir volumen multimedia").performScrollTo().performClick()
        compose.onNodeWithText("Puño cerrado · Subir volumen multimedia").performScrollTo().performClick()
        compose.onNodeWithText("DESACTIVAR ESTE GESTO").performScrollTo().performClick()
        compose.onNodeWithText("Puño cerrado · Desactivado").performScrollTo().assertExists()
    }

    @Test fun delegatesUseTheExistingDestinationsAndPlatformIntents() {
        compose.activityRule.scenario.onActivity { activity ->
            val actions = GestureActions(activity)
            fun route(action: GestureAction) = checkNotNull(actions.route(GestureBinding(action, true)))
            assertEquals(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, route(GestureAction.CAMERA).action)
            assertEquals(Intent.ACTION_PICK, route(GestureAction.GALLERY).action)
            assertEquals(AuroraCounterActivity::class.java.name, route(GestureAction.COUNTER).component?.className)
            assertEquals(AuroraAssistantActivity::class.java.name, route(GestureAction.ASSISTANT).component?.className)
            val sound = route(GestureAction.SOUND)
            assertEquals(SenseActivity.MODE_SOUND, sound.getIntExtra(SenseActivity.EXTRA_MODE, -1))
            assertTrue(sound.getBooleanExtra(SenseActivity.EXTRA_START_FROM_GESTURE, false))
            assertEquals(SenseActivity.MODE_SPEECH, route(GestureAction.SPEECH).getIntExtra(SenseActivity.EXTRA_MODE, -1))
        }
    }
}

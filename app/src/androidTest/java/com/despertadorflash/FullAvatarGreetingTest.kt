package com.despertadorflash

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FullAvatarGreetingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun greetingKeepsPortraitCenteredAndDoesNotCoverIt() {
        compose.setContent {
            val bitmap = remember { Bitmap.createBitmap(72, 90, Bitmap.Config.ARGB_8888) }
            Box(Modifier.size(360.dp, 620.dp)) { FullAvatarGreeting(bitmap, "Luz", NeonGender.WOMAN, false) }
        }
        val image = compose.onNodeWithTag("fullWelcomeAvatar").getUnclippedBoundsInRoot()
        val caption = compose.onNodeWithTag("welcomeCaption").getUnclippedBoundsInRoot()
        assertTrue(image.right - image.left >= 305.dp)
        assertTrue(image.bottom <= caption.top)
        compose.onNodeWithText("BIENVENIDA").assertExists()
        compose.onNodeWithText("Luz").assertExists()
    }
}

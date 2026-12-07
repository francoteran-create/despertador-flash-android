package com.despertadorflash

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class SlimMotorTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun recoveredTaskOpensInMediaPipe() {
        val model = SharedHandModel.load(target)
        assertTrue(model.isDirect)
        val digest = MessageDigest.getInstance("SHA-256").apply { update(model.duplicate()) }.digest()
            .joinToString("") { "%02x".format(it) }
        assertEquals("fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1", digest)
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model).build()).build()
        HandLandmarker.createFromOptions(target, options).close()
    }

    @Test fun installedAvatarKeepsTheSameArtAndMigratesItsId() {
        val name = "slim_avatar_migration_test"
        val isolated = object : ContextWrapper(target) {
            override fun getSharedPreferences(nameOfFile: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val prefs = NeonIdentity.preferences(isolated)
        try {
            prefs.edit().clear().putString("neon_avatar", "mujeres_mujer_original").putString("name", "Luz").commit()
            assertNotNull(NeonIdentity.menuPortrait(isolated, 52))
            assertEquals("avatar_prisma", prefs.getString("neon_avatar", null))
            assertEquals(NeonDraft(NeonGender.PRIVATE, "Luz", "avatar_prisma"), NeonIdentity.savedDraft(isolated))
            prefs.edit().putString("neon_avatar", "unknown").commit()
            assertNull(NeonIdentity.menuPortrait(isolated, 52))
            assertEquals("unknown", prefs.getString("neon_avatar", null))
        } finally {
            target.deleteSharedPreferences(name)
        }
    }
}

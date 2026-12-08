package com.despertadorflash

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.view.View
import android.widget.Switch
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assume.assumeTrue

class OpeningAudioTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun packagedTrackIsSeekableAndRetainsItsDuration() {
        assumeTrue(OpeningAudio.isAvailable(target))
        target.assets.openFd("private/opening.mp3").use { audio ->
            assertEquals(2_897_128L, audio.length)
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(audio.fileDescriptor, audio.startOffset, audio.length)
                val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt()
                assertTrue(duration != null && duration in 241_000..242_000)
            } finally {
                metadata.release()
            }
        }
    }

    @Test fun disablingFromSettingsSurvivesActivityRecreation() {
        assumeTrue(OpeningAudio.isAvailable(target))
        val onboarding = target.getSharedPreferences(MainActivity.PREF, 0)
        val profile = NeonIdentity.preferences(target)
        val oldSetup = onboarding.all["permissions_setup_429"] as? Boolean
        val oldWelcome = profile.all["neon_welcome_complete"] as? Boolean
        val oldAudio = OpeningAudio.isEnabled(target)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        onboarding.edit().putBoolean("permissions_setup_429", true).commit()
        profile.edit().putBoolean("neon_welcome_complete", true).commit()
        instrumentation.runOnMainSync { OpeningAudio.setEnabled(target, true) }
        try {
            val settings = Intent(target, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SETTINGS_SECTION, "")
            ActivityScenario.launch<MainActivity>(settings).use { scenario ->
                scenario.onActivity { activity ->
                    val toggle = findSwitch(activity)
                    assertTrue(toggle.isChecked)
                    toggle.performClick()
                    assertFalse(OpeningAudio.isEnabled(activity))
                }
                scenario.recreate()
                scenario.onActivity { activity -> assertFalse(findSwitch(activity).isChecked) }
            }
        } finally {
            instrumentation.runOnMainSync { OpeningAudio.setEnabled(target, oldAudio) }
            onboarding.edit().apply {
                if (oldSetup == null) remove("permissions_setup_429") else putBoolean("permissions_setup_429", oldSetup)
            }.commit()
            profile.edit().apply {
                if (oldWelcome == null) remove("neon_welcome_complete") else putBoolean("neon_welcome_complete", oldWelcome)
            }.commit()
        }
    }

    private fun findSwitch(activity: MainActivity): Switch {
        val matches = arrayListOf<View>()
        activity.window.decorView.findViewsWithText(matches, activity.getString(R.string.opening_audio_setting),
            View.FIND_VIEWS_WITH_TEXT)
        return matches.filterIsInstance<Switch>().single()
    }
}

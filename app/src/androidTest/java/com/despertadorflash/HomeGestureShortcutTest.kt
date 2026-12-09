package com.despertadorflash

import android.content.Context
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class HomeGestureShortcutTest {
    @Test fun iconIsAccessibleNextToSettingsBeforeOpeningTheCamera() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val profile = NeonIdentity.preferences(context)
        val setup = context.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        val hadWelcome = profile.getBoolean("neon_welcome_complete", false)
        val hadSetup = setup.getBoolean("permissions_setup_429", false)
        val welcomeExisted = profile.contains("neon_welcome_complete")
        val setupExisted = setup.contains("permissions_setup_429")
        profile.edit().putBoolean("neon_welcome_complete", true).commit()
        setup.edit().putBoolean("permissions_setup_429", true).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val root = activity.window.decorView
                    val hand = control(root, "Control gestual continuo")
                    val settings = control(root, "AJUSTES")
                    assertSame(hand.parent, settings.parent)
                    assertTrue(hand.isClickable)
                    assertTrue(hand.isFocusable)
                    val widthDp = hand.layoutParams.width / activity.resources.displayMetrics.density
                    assertTrue(widthDp >= 48)
                    assertFalse(hand.isSelected)
                    assertTrue(hand.createAccessibilityNodeInfo().isCheckable)
                    assertFalse(hand.createAccessibilityNodeInfo().isChecked)
                    control(root, "Abrir mi perfil")
                    val formerLogo = activity.getString(R.string.brand_accessibility_description,
                        activity.getString(R.string.brand_name))
                    val descriptions = arrayListOf<View>()
                    root.findViewsWithText(descriptions, formerLogo, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                    assertTrue(descriptions.none { it.contentDescription == formerLogo })
                }
            }
        } finally {
            val profileEdit = profile.edit()
            if (welcomeExisted) profileEdit.putBoolean("neon_welcome_complete", hadWelcome)
            else profileEdit.remove("neon_welcome_complete")
            profileEdit.commit()
            val setupEdit = setup.edit()
            if (setupExisted) setupEdit.putBoolean("permissions_setup_429", hadSetup)
            else setupEdit.remove("permissions_setup_429")
            setupEdit.commit()
        }
    }

    private fun control(root: View, description: String): View {
        val matches = arrayListOf<View>()
        root.findViewsWithText(matches, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return matches.first { it.contentDescription == description }
    }
}

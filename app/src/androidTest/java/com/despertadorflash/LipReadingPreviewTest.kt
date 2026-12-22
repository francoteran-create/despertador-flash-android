package com.despertadorflash

import android.Manifest
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class LipReadingPreviewTest {
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
        }
    }

    @Test fun previewIsReadableAndReturnsWithoutNewPermissions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun permissions() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .map { context.checkSelfPermission(it) }
        val before = permissions()
        ActivityScenario.launch(LipReadingPreviewActivity::class.java).use { scenario ->
            scenario.recreate()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val views = descendants(activity.findViewById<View>(android.R.id.content)).toList()
                assertTrue(views.any { it is ScrollView })
                val labels = views.filterIsInstance<TextView>()
                for (id in listOf(R.string.lips_title, R.string.lips_soon, R.string.lips_captions,
                    R.string.lips_noise, R.string.lips_silent, R.string.lips_privacy)) {
                    val label = labels.single { it.text.toString() == activity.getString(id) }
                    assertTrue(label.isShown)
                    val layout = requireNotNull(label.layout)
                    for (line in 0 until layout.lineCount) assertEquals(0, layout.getEllipsisCount(line))
                }
                val back = views.filterIsInstance<Button>().single()
                assertEquals("Volver", back.contentDescription.toString())
                val minimum = AuroraDesign.dp(activity, 48f)
                assertTrue(back.width >= minimum && back.height >= minimum)
                assertTrue(back.performClick())
                assertTrue(activity.isFinishing)
            }
        }
        assertEquals(before, permissions())
    }
}

package com.fskeyboard.ime.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Pictures only. Never merged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipShotTest {
    private fun shoot(name: String, qualifiers: String = "", scale: Float = 1f, pick: Int = -1) {
        setUpQuietWorkManager(RuntimeEnvironment.getApplication())
        RuntimeEnvironment.setQualifiers("zh-rTW-w360dp-h780dp-xhdpi")
        if (qualifiers.isNotEmpty()) RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(scale)
        val control = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup()
        val activity = control.get()
        fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        settle()
        activity.findViewById<View>(R.id.menu_input).performClick()
        settle()
        if (pick >= 0) activity.findViewById<ViewGroup>(R.id.clip_show_choice).getChildAt(pick).performClick()
        activity.findViewById<View>(R.id.clip_show_choice).let { it.requestRectangleOnScreen(android.graphics.Rect(0, 0, it.width, it.height + 40), true) }
        settle()
        val v = activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
        control.pause().stop().destroy()
    }

    @Test fun day() = shoot("day")
    @Test fun night() = shoot("night", "+night", pick = 0)
    @Test fun big() = shoot("big", scale = 1.5f, pick = 3)
    @Test fun small() = shoot("small", "w320dp-h568dp", pick = 2)
    @Test fun land() = shoot("land", "w780dp-h360dp-land", pick = 3)
}

package com.fskeyboard.ime.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotTest {
    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val small = Bitmap.createScaledBitmap(b, b.width * 3 / 5, b.height * 3 / 5, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))

    private fun walk(name: String, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        setUpQuietWorkManager(RuntimeEnvironment.getApplication())
        val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        settle()
        val root = a.window.decorView
        save(root, "$name-menu")
        val row = a.findViewById<SettingsLink>(R.id.menu_system)
        row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height * 2), true)
        settle()
        save(root, "$name-menu-row")
        row.summary = SettingsSummaries(a, KeyboardPreferences(a)).system(lexiconMissing = true)
        settle()
        save(root, "$name-menu-missing")
        row.performClick()
        settle()
        save(root, "$name-page")
    }

    @Test
    @Config(qualifiers = "zh-rTW-w411dp-h891dp-port-xhdpi")
    fun portrait() = walk("port", 1f)

    @Test
    @Config(qualifiers = "zh-rTW-w411dp-h891dp-port-night-xhdpi")
    fun portraitLarge() = walk("port-big-night", 1.5f)

    @Test
    @Config(qualifiers = "zh-rTW-w891dp-h411dp-land-xhdpi")
    fun landscape() = walk("land", 1f)

    @Test
    @Config(qualifiers = "zh-rTW-w891dp-h411dp-land-xhdpi")
    fun landscapeLarge() = walk("land-big", 1.5f)
}

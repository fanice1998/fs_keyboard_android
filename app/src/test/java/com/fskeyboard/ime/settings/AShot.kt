package com.fskeyboard.ime.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.fskeyboard.ime.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AShot {
    private fun idle() { for (i in 0..5) { Thread.sleep(60); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    private fun shot(tag: String) {
        val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
        a.findViewById<View>(R.id.menu_about).performClick()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1640, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 768, 1640)
        idle(); v.draw(Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))); Thread.sleep(1500); idle()
        val b = Bitmap.createBitmap(768, 820, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 88, out)
        java.util.Base64.getEncoder().encodeToString(out.toByteArray()).chunked(4000).forEachIndexed { i, s -> println("SHOT $tag ${1000 + i} $s") }
    }
    @Test fun day() = shot("day")
    @Test @Config(sdk = [34], qualifiers = "en-w384dp-h820dp-xhdpi") fun english() = shot("en")
}

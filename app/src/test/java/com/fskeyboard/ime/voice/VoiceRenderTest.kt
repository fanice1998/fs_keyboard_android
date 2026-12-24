package com.fskeyboard.ime.voice

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.fskeyboard.ime.ui.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h824dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceRenderTest {
    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun draw(a: Activity, name: String, w: Int, h: Int, night: Boolean, set: VoiceInputView.() -> Unit) {
        val v = VoiceInputView(a)
        v.colors = BuiltinTheme.PAPER.spec().panelColors(night)
        v.set()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        save(v, name)
    }

    @Test
    fun screens() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val off = VoicePlan(null, true)
        val on = VoicePlan(null, false)
        val g = VoicePlan("com.google.android.googlequicksearchbox/x", false)
        val short = VoiceFailure(listOf(off to 9, on to 9))
        val long = VoiceFailure(listOf(off to 13, on to 8, on to 8, g to 5, g to 5, on to 8))
        for ((size, wh) in listOf("p" to (768 to 456), "low" to (768 to 360), "land" to (1664 to 340))) for (n in listOf(false, true)) {
            val s = "$size-${if (n) "n" else "d"}"
            draw(a, "$s-prep", wh.first, wh.second, n) { listening = true; message = "準備中…" }
            draw(a, "$s-short", wh.first, wh.second, n) { message = voiceFailureText(a, short); detail = short.detail() }
            draw(a, "$s-long", wh.first, wh.second, n) { message = voiceFailureText(a, long); detail = long.detail() }
        }
        for (r in listOf(1, 3, 8, 4, 13, 5)) println("TEXT|" + voiceFailureText(a, VoiceFailure(listOf(on to r))))
    }
}

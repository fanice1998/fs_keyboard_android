package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.*
import com.fskeyboard.ime.ui.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotTest {
    private fun put(b: Bitmap, name: String) {
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int, h: Int = 0) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), if (h == 0) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, v.measuredHeight)
    }
    private fun pass(ms: Long) = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
    private fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } }.orEmpty())
    private fun page(name: String) {
        for (kind in listOf(KeyAnimation.NONE, KeyAnimation.PETAL)) {
            val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).create().get()
            KeyboardPreferences(a).run { setThemeSpec(ThemeEdits.animation(themeSpec(), kind), true) }
            val b = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
            b.findViewById<View>(R.id.menu_feel).performClick()
            val v = b.findViewById<View>(R.id.page_appearance)
            val root = v.rootView; lay(root, 720, 1560)
            for (sv in all(v).filterIsInstance<ScrollView>()) sv.scrollTo(0, 620)
            for (i in 0..3) pass(400)
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(-1); root.draw(c); put(bmp, "$name-$kind")
        }
    }
    @Test fun chinese() = page("zh")
    @Test @Config(sdk = [34], qualifiers = "en-w360dp-h780dp-xhdpi") fun english() = page("en")
    @Test fun moving() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        println("ANIMATORS ${android.animation.ValueAnimator.areAnimatorsEnabled()}")
        for (kind in listOf(KeyAnimation.SNOW) + KeyAnimation.values().filter { ParticleMotion.count(it) > 0 }) {
            val sheet = Bitmap.createBitmap(1440, 440, Bitmap.Config.ARGB_8888); val c = Canvas(sheet)
            for (night in listOf(false, true)) {
                val spec = ThemeEdits.animation(ThemeSpec.of(KeyboardTheme.paper()), kind)
                val k = KeyboardView(a); k.rowHeightDp = 43; k.setMode(KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN, home = KeyboardMode.ZHUYIN)
                k.applyAppearance(spec.resolved(night, null), night); a.setContentView(k); pass(50); lay(k, 720)
                val step = kind.durationMs * 28L / 100
                for (x in listOf(0.2f, 0.5f, 0.8f)) { k.playAnimationAt(720 * x, k.height * 0.5f); pass(step) }
                c.save(); if (night) c.translate(720f, 0f); c.clipRect(0, 0, 720, 440); k.draw(c); c.restore()
            }
            put(sheet, "move-$kind")
        }
    }
}

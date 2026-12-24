package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.fskeyboard.ime.handwriting.HandwritingView
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardSwitch
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.switching.KeyboardListMenu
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
class HandRenderTest {
    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val small = Bitmap.createScaledBitmap(b, b.width * 3 / 5, b.height * 3 / 5, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 74, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun shot(a: Activity, spec: ThemeSpec, night: Boolean, name: String, panel: PreviewPanel, land: Boolean = false) {
        val p = ThemePreview(a)
        p.setActive(false)
        p.backdrop.loadsItself = false
        val w = if (land) 1664 else 768
        p.virtualWidthPx = w
        p.bind(spec, night, land, panel, false, a.filesDir)
        p.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        p.layout(0, 0, w, p.measuredHeight)
        val params = p.backdrop.current
        val src = params?.source
        if (params != null && src != null) p.backdrop.showStill(ThemeBackdropDrawable.render(a, params, src, p.virtualWidth(), p.virtualHeight()))
        save(p, name)
    }

    private fun finger(t: Long, action: Int, x: Float, y: Float) = MotionEvent.obtain(
        t, t, action, 1,
        arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }),
        arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.5f; size = 1f }),
        0, 0, 1f, 1f, 0, 0, 0, 0,
    )

    /** The real key view and writing area, with ink, on any page. */
    private fun board(a: Activity, spec: ThemeSpec, night: Boolean, name: String, mode: KeyboardMode, home: KeyboardMode, land: Boolean, ink: Boolean = false) {
        val keys = KeyboardView(a).apply {
            applyAppearance(spec.resolved(night, a.filesDir), night)
            split = land
            setMode(mode, KeyboardMode.ZHUYIN, home = home)
        }
        val stage = FrameLayout(a)
        stage.addView(keys, FrameLayout.LayoutParams(-1, -2))
        val pad = HandwritingView(a, keys)
        pad.colors = spec.panelColors(night)
        if (mode == KeyboardMode.HANDWRITING) stage.addView(pad, FrameLayout.LayoutParams(-1, -1))
        val w = if (land) 1664 else 768
        if (name.contains("notice")) pad.showNotice("手寫模型下載失敗，請檢查網路。", canRetry = true)
        stage.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        stage.layout(0, 0, w, stage.measuredHeight)
        if (ink) for (s in listOf(listOf(180f to 60f, 260f to 90f), listOf(120f to 130f, 330f to 125f), listOf(220f to 90f, 225f to 280f, 190f to 260f), listOf(330f to 150f, 240f to 210f, 360f to 280f))) {
            val t = SystemClock.uptimeMillis()
            s.forEachIndexed { i, (x, y) -> stage.dispatchTouchEvent(finger(t, if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, x, y)) }
            stage.dispatchTouchEvent(finger(t, MotionEvent.ACTION_UP, s.last().first, s.last().second))
        }
        save(stage, name)
    }

    @Test
    @Config(qualifiers = "zh-rTW-w384dp-h824dp-xhdpi")
    fun portrait() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val paper = BuiltinTheme.PAPER.spec()
        for (n in listOf(false, true)) {
            val s = if (n) "n" else "d"
            for (b in BuiltinTheme.values()) shot(a, b.spec(), n, "p-${b.id}-$s", PreviewPanel.HANDWRITING)
            shot(a, paper, n, "p-zhuyin-$s", PreviewPanel.ZHUYIN)
            board(a, paper, n, "p-ink-$s", KeyboardMode.HANDWRITING, KeyboardMode.HANDWRITING, false, ink = true)
            board(a, paper, n, "p-sym-$s", KeyboardMode.SYMBOLS, KeyboardMode.ZHUYIN, false)
            board(a, paper, n, "p-symhand-$s", KeyboardMode.SYMBOLS, KeyboardMode.HANDWRITING, false)
            val img = paper.copy(shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE), lightImage = ThemeImage.preset("snow"), darkImage = ThemeImage.preset("snow"))
            shot(a, img, n, "p-img-$s", PreviewPanel.HANDWRITING)
        }
        board(a, paper, false, "p-notice", KeyboardMode.HANDWRITING, KeyboardMode.HANDWRITING, false)
        for (k in KeyLayout.values()) shot(a, paper.copy(shape = paper.shape.copy(keyLayout = k, keyCornerDp = 24, keyBorderStyle = KeyBorderStyle.FULL)), false, "p-lay-$k", PreviewPanel.HANDWRITING)
        shot(a, paper.copy(shape = paper.shape.copy(labelFont = LabelFont.KAI, sidePaddingDp = 20)), false, "p-kai", PreviewPanel.HANDWRITING)
        menu(a, false)
    }

    private fun menu(a: Activity, land: Boolean) {
        for (n in listOf(false, true)) for (t in listOf(BuiltinTheme.PAPER, BuiltinTheme.WORKBOOK)) {
            val host = FrameLayout(a).apply { setBackgroundColor(if (n) Color.DKGRAY else Color.LTGRAY); setPadding(20, 20, 20, 20) }
            host.addView(KeyboardListMenu().content(host, KeyboardSwitch.list(true), KeyboardMode.HANDWRITING, land, t.spec().candidateChrome(n), {}, {}), FrameLayout.LayoutParams(-2, -2))
            host.measure(0, 0)
            host.layout(0, 0, host.measuredWidth, host.measuredHeight)
            save(host, "${if (land) "l" else "p"}-menu-${t.id}-${if (n) "n" else "d"}")
        }
    }

    @Test
    @Config(qualifiers = "zh-rTW-w832dp-h384dp-land-xhdpi")
    fun landscape() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val paper = BuiltinTheme.PAPER.spec()
        for (n in listOf(false, true)) {
            val s = if (n) "n" else "d"
            shot(a, paper, n, "l-hand-$s", PreviewPanel.HANDWRITING, land = true)
            shot(a, paper, n, "l-zhuyin-$s", PreviewPanel.ZHUYIN, land = true)
            board(a, paper, n, "l-sym-$s", KeyboardMode.SYMBOLS, KeyboardMode.ZHUYIN, true)
            board(a, paper, n, "l-ink-$s", KeyboardMode.HANDWRITING, KeyboardMode.HANDWRITING, true, ink = true)
        }
        shot(a, BuiltinTheme.THICK_CAP.spec(), false, "l-cap", PreviewPanel.HANDWRITING, land = true)
        shot(a, BuiltinTheme.WORKBOOK.spec(), true, "l-workbook", PreviewPanel.HANDWRITING, land = true)
        menu(a, true)
    }
}

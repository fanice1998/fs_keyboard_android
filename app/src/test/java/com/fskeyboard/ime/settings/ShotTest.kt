package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.fskeyboard.ime.candidate.*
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
    private fun save(v: View, name: String, bg: Int? = null) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); if (bg != null) c.drawColor(bg)
        v.draw(c)
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
    }
    private fun shot(a: Activity, spec: ThemeSpec, night: Boolean, panel: PreviewPanel, name: String, land: Boolean = false) {
        val p = ThemePreview(a); p.setActive(false); p.backdrop.loadsItself = false
        val w = if (land) 1560 else 720
        p.virtualWidthPx = w
        p.bind(spec, night, land, panel, panel == PreviewPanel.CANDIDATES, a.filesDir)
        lay(p, w)
        save(p, name)
    }
    @Test
    fun shots() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val paper = BuiltinTheme.PAPER.spec()
        fun pink(s: ThemeSide, n: Boolean) = s.copy(background = if (n) 0xFF2B1630.toInt() else 0xFFFFD9E8.toInt(), key = if (n) 0xFF4A2850.toInt() else 0xFFFFF6FA.toInt(), keyAction = if (n) 0xFF6B3A74.toInt() else 0xFFFFB3D1.toInt(), label = if (n) 0xFFFFE3F1.toInt() else 0xFF7A1040.toInt(), keyBorder = 0xFFD6336C.toInt(), enterKey = 0xFFD6336C.toInt(), enterLabel = -1, spaceKey = if (n) 0xFF5C3D8F.toInt() else 0xFFE2D4FF.toInt(), accent = 0xFFD6336C.toInt())
        val strong = paper.copy(light = pink(paper.light, false), dark = pink(paper.dark, true), shape = paper.shape.copy(keyBorderStyle = KeyBorderStyle.FULL, keyBorderDp = 2f, keyCornerDp = 14, enterOwn = true, spaceOwn = true, sidePaddingDp = 10, idleTools = IdleTool.values().toList().take(6)))
        val tools = paper.copy(shape = paper.shape.copy(idleTools = IdleTool.values().toList().take(6)))
        fun panel(act: Activity, spec: ThemeSpec, night: Boolean, name: String, used: List<String>, w: Int, tab: Int = -1) {
            val v = com.fskeyboard.ime.emoji.EmojiKeyboardView(act); v.visibility = View.GONE; v.setHistory(used)
            v.applyLook(spec.panelLook(night, spec.resolved(night, null))); v.visibility = View.VISIBLE
            val bar = CandidateBarView(act); bar.render(CandidateUiState(), spec.candidateChrome(night), idle = spec.shape.idleTools, mic = true)
            val col = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL; addView(bar); addView(v) }
            lay(col, w)
            if (tab >= 0) { fun find(x: View): View? = if (x.contentDescription == com.fskeyboard.ime.emoji.EmojiCatalog.load(act)[tab].label) x else (x as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
                find(v)!!.performClick(); lay(col, w) }
            save(col, name, spec.side(night).background)
        }
        val used = com.fskeyboard.ime.emoji.EmojiCatalog.load(a).flatMap { it.items.take(5) }
        for (n in listOf(false, true)) { panel(a, tools, n, "panel-stock-$n", used, 720); panel(a, strong, n, "panel-strong-$n", used, 720, 0) }
        panel(a, paper, false, "panel-empty", emptyList(), 720)
        panel(a, paper, false, "panel-flags", used, 720, 9)
        for (p in listOf(PreviewPanel.ZHUYIN, PreviewPanel.EMOJI)) shot(a, strong, false, p, "same-$p")
        val icons = Bitmap.createBitmap(KeyIcon.values().size * 70, 90, Bitmap.Config.ARGB_8888)
        val c = Canvas(icons); c.drawColor(-1)
        KeyIcon.values().forEachIndexed { i, icon -> KeyIcons.draw(c, icon, android.graphics.RectF(i * 70f, 10f, i * 70f + 70, 80f), 0xFF202020.toInt(), android.graphics.Paint(1), scale = 0.8f) }
        val iv = object : View(a) { override fun onDraw(canvas: Canvas) = canvas.drawBitmap(icons, 0f, 0f, null) }
        iv.layout(0, 0, icons.width, 90); save(iv, "icons")
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rTW-w780dp-h360dp-land-xhdpi")
    fun land() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val v = com.fskeyboard.ime.emoji.EmojiKeyboardView(a); v.visibility = View.GONE; v.setHistory(emptyList()); v.visibility = View.VISIBLE
        lay(v, 1560); save(v, "panel-land")
    }
}

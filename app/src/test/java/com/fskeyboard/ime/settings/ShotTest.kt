package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.candidate.*
import com.fskeyboard.ime.keyboard.*
import com.fskeyboard.ime.switching.KeyboardListMenu
import com.fskeyboard.ime.ui.*
import com.fskeyboard.ime.voice.VoiceInputView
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
    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val small = Bitmap.createScaledBitmap(b, b.width * 3 / 5, b.height * 3 / 5, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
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
        val params = p.backdrop.current; val src = params?.source
        if (params != null && src != null) p.backdrop.showStill(ThemeBackdropDrawable.render(a, params, src, p.virtualWidth(), p.virtualHeight()))
        save(p, name)
    }
    @Test
    fun shots() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val paper = BuiltinTheme.PAPER.spec()
        fun pink(s: ThemeSide, n: Boolean) = s.copy(background = if (n) 0xFF2B1630.toInt() else 0xFFFFD9E8.toInt(), key = if (n) 0xFF4A2850.toInt() else 0xFFFFF6FA.toInt(), keyAction = if (n) 0xFF6B3A74.toInt() else 0xFFFFB3D1.toInt(), label = if (n) 0xFFFFE3F1.toInt() else 0xFF7A1040.toInt(), keyBorder = 0xFFD6336C.toInt(), enterKey = 0xFFD6336C.toInt(), enterLabel = -1, spaceKey = if (n) 0xFF5C3D8F.toInt() else 0xFFE2D4FF.toInt(), accent = 0xFFD6336C.toInt(), bubbleFill = 0xFFD6336C.toInt(), bubbleText = -1)
        val strong = paper.copy(light = pink(paper.light, false), dark = pink(paper.dark, true), shape = paper.shape.copy(keyBorderStyle = KeyBorderStyle.FULL, keyBorderDp = 2f, keyCornerDp = 14, cornerKind = CornerKind.LEAF, keyShadowPercent = 60, labelFont = LabelFont.KAI, labelWeight = 700, labelSp = 24, enterOwn = true, spaceOwn = true, toneOwn = true, bubbleOwn = true, sidePaddingDp = 10, pattern = BackgroundPattern.SNOW, patternPercent = 60, patternSizeDp = 28))
        val cap = strong.copy(shape = strong.shape.copy(keyLayout = KeyLayout.CAP, cornerKind = CornerKind.ROUND, keyGlossPercent = 40, labelFont = LabelFont.ROUND))
        for (p in PreviewPanel.values()) {
            for (n in listOf(false, true)) shot(a, strong, n, p, "strong-$p-${if (n) "n" else "d"}")
            shot(a, cap, false, p, "cap-$p")
            shot(a, strong, false, p, "land-$p", land = true)
            shot(a, paper, false, p, "stock-$p-d")
            shot(a, paper, true, p, "stock-$p-n")
        }
        for (l in listOf(KeyLayout.GRID, KeyLayout.BARE, KeyLayout.JOINED)) for (p in listOf(PreviewPanel.EMOJI, PreviewPanel.VOICE, PreviewPanel.HANDWRITING)) shot(a, strong.copy(shape = strong.shape.copy(keyLayout = l)), false, p, "$l-$p")
        shot(a, strong.copy(shape = strong.shape.copy(keyBorderStyle = KeyBorderStyle.BOTTOM, cornerKind = CornerKind.CUT)), false, PreviewPanel.HANDWRITING, "bottom-HANDWRITING")
        shot(a, strong.copy(shape = strong.shape.copy(keyBorderStyle = KeyBorderStyle.BOTTOM, cornerKind = CornerKind.CUT)), false, PreviewPanel.VOICE, "bottom-VOICE")
        for (s in listOf("strong" to strong, "stock" to paper)) {
            val resolved = s.second.resolved(false, a.filesDir)
            val v = VoiceInputView(a); v.applyLook(s.second.panelLook(false, resolved)); v.listening = true; v.message = "準備中"
            v.setBackgroundColor(resolved.palette.background)
            v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(432, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 720, 432)
            save(v, "voice-prep-${s.first}")
            v.ready = true; v.partial = "今天晚上"
            v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(432, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 720, 432)
            save(v, "voice-listen-${s.first}")
            val c = CenterCandidateView(a); c.applyLook(s.second.panelLook(false, resolved))
            c.setBackgroundColor(resolved.palette.background)
            c.render(CandidateUiState(candidates = listOf("晚上", "萬象", "完").mapIndexed { i, t -> Candidate(t, engineIndex = i) }), "ㄨㄢㄕㄤ", "", s.second.candidateChrome(false))
            c.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)); c.layout(0, 0, 400, 300)
            save(c, "center-${s.first}")
            for (land in listOf(false, true)) {
                val chrome = s.second.copy(shape = s.second.shape.copy(candidateThroughPercent = if (s.first == "strong") 60 else 0, candidateCornerDp = if (s.first == "strong") 16 else 8)).candidateChrome(false)
                val list = KeyboardListMenu().content(View(a), listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN, KeyboardMode.HANDWRITING), KeyboardMode.LATIN, land, chrome, {}, {})
                list.measure(0, 0); list.layout(0, 0, list.measuredWidth, list.measuredHeight)
                save(list, "list-${s.first}-$land")
            }
        }
    }
}

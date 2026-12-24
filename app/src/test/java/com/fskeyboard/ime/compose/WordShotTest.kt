package com.fskeyboard.ime.compose

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.candidate.CenterCandidateView
import com.fskeyboard.ime.candidate.CompositionPreviewPopup
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.settings.PreviewPanel
import com.fskeyboard.ime.settings.ThemePreview
import com.fskeyboard.ime.ui.BuiltinTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures only. Never merged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WordShotTest {
    private class Host(val created: List<String>) : ZhuyinHost {
        var last = EngineSnapshot()
        override fun mode() = KeyboardMode.ZHUYIN
        override fun commit(text: String) = Unit
        override fun apply(snapshot: EngineSnapshot) { last = snapshot }
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String) = created.map { Candidate(text = it, reading = reading) }
        override fun refreshIdleSuggestions() = Unit
    }

    private fun emit(name: String, b: Bitmap) {
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun lay(v: View, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), if (h > 0) View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY) else View.MeasureSpec.makeMeasureSpec(0, 0))
        v.layout(0, 0, w, v.measuredHeight)
    }

    private fun shoot(name: String, night: Boolean, created: List<String> = emptyList(), next: List<String> = listOf("選字", "候選")) {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val spec = (if (night) BuiltinTheme.MATCHA else BuiltinTheme.PAPER).spec()
        val chrome = spec.candidateChrome(night)
        val decoder = ScriptedDecoder {
            when (it) {
                "ㄜㄨㄞ" -> listOf("額外", "我外")
                "ㄜ" -> listOf("額", "鵝")
                else -> emptyList()
            }
        }
        val host = Host(created)
        val session = ZhuyinCompositionSession({ next }, host, ZhuyinSelection(decoder), decoder)
        for (glyph in "ㄜㄨㄞ") session.onKey(KeyAction.Bopomofo(glyph.toString(), ' '))
        val state = CandidateUiState(host.last.candidates, openSyllables = session.openSyllables)
        println("ROW|$name|" + state.candidates.map { it.text })
        val sheet = Bitmap.createBitmap(1100, 620, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(if (night) 0xFF101010.toInt() else 0xFFDDDDDD.toInt()) }
        fun put(v: View, x: Float, y: Float) { canvas.save(); canvas.translate(x, y); v.draw(canvas); canvas.restore() }
        val bar = CandidateBarView(a)
        bar.render(state, chrome, composing = true, readingText = session.previewReading)
        lay(bar, 1100, 96)
        put(bar, 0f, 70f)
        // The bubble's window needs a real token, so its own view is drawn at the size the popup would give it.
        val popup = CompositionPreviewPopup(bar).apply { colors = spec.panelColors(night) }
        val field = CompositionPreviewPopup::class.java.getDeclaredField("bubble").apply { isAccessible = true }
        val bubble = field.get(popup) as View
        fun set(n: String, v: Any) = bubble.javaClass.methods.first { it.name == "set$n" }.apply { isAccessible = true }.invoke(bubble, v)
        set("Label", session.previewReading); set("TextSizePx", 32f); set("PadX", 20f); set("CornerPx", 16f)
        lay(bubble, 40 + 32 * session.previewReading.length, 54)
        put(bubble, 16f, 14f)
        val center = CenterCandidateView(a).apply { colorsOf(this, spec, night) }
        center.render(state, session.previewReading, chrome)
        lay(center, 420, 400)
        put(center, 20f, 190f)
        emit(name, sheet)
    }

    private fun colorsOf(v: CenterCandidateView, spec: com.fskeyboard.ime.ui.ThemeSpec, night: Boolean) {
        v.setBackgroundColor(spec.panelColors(night).background)
    }

    @Test fun day() = shoot("day", false)
    @Test fun night() = shoot("night", true)
    @Test fun created() = shoot("created", true, created = listOf("惡歪"))

    @Test fun preview() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        for (panel in listOf(PreviewPanel.ZHUYIN, PreviewPanel.CANDIDATES)) {
            val p = ThemePreview(a)
            p.setActive(false)
            p.virtualWidthPx = 720
            p.bind(BuiltinTheme.MATCHA.spec(), true, false, panel, panel == PreviewPanel.CANDIDATES, a.filesDir, false)
            lay(p, 720, 0)
            val b = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
            p.draw(Canvas(b))
            emit("preview-$panel", b)
        }
    }
}

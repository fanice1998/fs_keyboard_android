package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.candidate.*
import com.fskeyboard.ime.decoder.*
import com.fskeyboard.ime.keyboard.*
import com.fskeyboard.ime.ui.*
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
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
    private class Field {
        val text = StringBuilder(); var caret = 0; var span: IntRange? = null
        fun put(v: String): Int { val s = span?.first ?: caret; text.replace(s, span?.let { it.last + 1 } ?: caret, v); caret = s + v.length; return s }
        val connection = Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, m, a ->
            when (m.name) {
                "setComposingText" -> { val v = a[0].toString(); val s = put(v); span = if (v.isEmpty()) null else s until s + v.length; true }
                "commitText" -> { put(a[0].toString()); span = null; true }
                "finishComposingText" -> { span = null; true }
                "setSelection" -> { caret = a[0] as Int; true }
                "getTextBeforeCursor" -> text.substring(0, caret).takeLast(a[0] as Int)
                "getTextAfterCursor" -> text.substring(caret).take(a[0] as Int)
                "getExtractedText" -> ExtractedText().also { it.text = text.toString(); it.selectionStart = caret; it.selectionEnd = caret }
                "getSelectedText", "getHandler" -> null
                "hashCode" -> 1; "equals" -> false; "toString" -> "f"; "getCursorCapsMode" -> 0
                else -> true
            }
        } as InputConnection
    }
    private fun save(b: Bitmap, name: String) {
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int, h: Int = 0) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, if (h == 0) View.MeasureSpec.UNSPECIFIED else View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, v.measuredHeight)
    }
    private fun decoder(): FeixueDecoder {
        val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile!! else it }
        val editor = LinkedBlockingQueue<Runnable>()
        val d = FeixueDecoder()
        DecoderLoader(DecoderFolder(root.resolve("data/feixue"), root.resolve("app/src/main/assets/word-rules")), { editor += it }, { e -> editor += Runnable { throw e } }).load(d)
        repeat(3) { requireNotNull(editor.poll(60, TimeUnit.SECONDS)).run() }
        return d
    }
    private fun frame(a: Activity, f: Field, s: ImeUiState, spec: ThemeSpec, night: Boolean, name: String) {
        val p = ThemePreview(a); p.setActive(false); p.backdrop.loadsItself = false; p.virtualWidthPx = 720
        p.bind(spec, night, false, PreviewPanel.ZHUYIN, false, a.filesDir)
        val bar = ThemePreview::class.java.getDeclaredField("bar").apply { isAccessible = true }.get(p) as CandidateBarView
        bar.render(s.candidates, spec.candidateChrome(night), place = spec.shape.readingPlace, readingText = s.preview, composing = true, caret = s.previewCaret)
        lay(p, 720)
        val top = 230
        val b = Bitmap.createBitmap(720, top + p.height, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawColor(if (night) 0xFF121212.toInt() else -1)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = if (night) -1 else 0xFF202020.toInt() }
        c.drawText(f.text.toString(), 30f, 90f, ink)
        f.span?.let { c.drawRect(30f + ink.measureText(f.text.substring(0, it.first)), 102f, 30f + ink.measureText(f.text.substring(0, it.last + 1)), 105f, ink) }
        val x = 30f + ink.measureText(f.text.substring(0, f.caret)); c.drawRect(x - 2, 50f, x + 2, 108f, Paint().apply { color = 0xFF1A73E8.toInt() })
        c.save(); c.translate(0f, top.toFloat()); p.draw(c); c.restore()
        if (spec.shape.readingPlace == ReadingPlace.BUBBLE && s.preview.isNotEmpty()) {
            val pop = CompositionPreviewPopup(View(a)); pop.colors = spec.panelLook(night, spec.resolved(night, null)).colors
            val v = CompositionPreviewPopup::class.java.getDeclaredField("bubble").apply { isAccessible = true }.get(pop) as View
            fun set(n: String, x: Any?) { v.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(v, x) }
            set("label", s.preview); set("textSizePx", 32f); set("padX", 20f); set("cornerPx", 16f); set("caret", s.previewCaret)
            val m = android.text.TextPaint(1).apply { textSize = 32f }
            val w = minOf((m.measureText(s.preview) + 40).toInt(), 720 - 32); val h = (m.descent() - m.ascent()).toInt() + 16
            v.layout(0, 0, w, h); c.save(); c.translate(16f, (top - h).toFloat()); v.draw(c); c.restore()
        }
        save(b, name)
    }

    @Test
    fun shots() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val d = decoder()
        val paper = BuiltinTheme.PAPER.spec()
        fun run(name: String, typed: String, back: Int, edit: List<KeyAction>, spec: ThemeSpec = paper, night: Boolean = false, before: String = "") {
            val f = Field(); f.text.append(before); f.caret = before.length
            var s = ImeUiState()
            val c = CandidateController(context = a, connection = { f.connection }, editorInfo = { EditorInfo().apply { inputType = 1 } }, onUi = { s = it }, post = { it.run() }, decoder = d, glideWidth = { it.length.toFloat() })
            fun log(step: String) = println("ROW|$name|$step|${f.text.substring(0, f.caret)}^${f.text.substring(f.caret)}|${s.preview}|${s.previewCaret}|${s.candidates.candidates.take(5).joinToString(" ") { it.text }}")
            typed.forEach { c.onKey(KeyAction.Bopomofo(it.toString(), ' ')) }
            log("typed"); frame(a, f, s, spec, night, "$name-1")
            c.beginCursor(); c.moveCursor(-back.toFloat(), 0f); c.endCursor()
            log("moved"); frame(a, f, s, spec, night, "$name-2")
            edit.forEachIndexed { i, k -> c.onKey(k); log("edit$i"); if (i == edit.lastIndex) frame(a, f, s, spec, night, "$name-3") }
            c.onKey(KeyAction.Enter); log("enter")
        }
        fun k(g: Char) = KeyAction.Bopomofo(g.toString(), ' ')
        val x = KeyAction.Backspace
        run("miss", "ㄐㄧㄣㄊㄧㄢㄊㄢㄑㄧㄏㄣㄏㄠ", 7, listOf(k('ㄧ')))
        run("wrong", "ㄨㄛㄇㄣㄇㄧㄥㄊㄧㄢㄍㄧㄢ", 2, listOf(x, k('ㄐ')))
        run("word", "ㄨㄛㄒㄧㄤㄇㄞㄕㄨㄍㄟㄋㄧ", 4, listOf(x, x, k('ㄏ'), k('ㄨ'), k('ㄚ')), before = "明天")
        run("front", "ㄊㄚㄗㄞㄍㄨㄥㄩㄢㄉㄥㄋㄧ", 13, listOf(x, x, k('ㄨ'), k('ㄛ')))
        run("tone", "ㄇㄞˇㄕㄨㄍㄟㄋㄧ", 6, listOf(x, k('ˋ')))
        val barSpec = paper.copy(shape = paper.shape.copy(readingPlace = ReadingPlace.BAR))
        run("bar", "ㄐㄧㄣㄊㄧㄢㄊㄢㄑㄧㄏㄣㄏㄠ", 7, listOf(k('ㄧ')), barSpec)
        run("night", "ㄐㄧㄣㄊㄧㄢㄊㄢㄑㄧㄏㄣㄏㄠ", 7, listOf(k('ㄧ')), night = true)
        run("long", "ㄐㄧㄣㄊㄧㄢㄊㄢㄑㄧㄏㄣㄏㄠㄨㄛㄇㄣㄧㄑㄧㄑㄩㄍㄨㄥㄩㄢㄙㄢㄅㄨ", 26, listOf(k('ㄧ')))
        val center = CenterCandidateView(a)
        center.applyLook(paper.panelLook(false, paper.resolved(false, null)))
        center.render(CandidateUiState(listOf(Candidate("金天談起很好"))), "ㄐㄧㄣㄊㄧㄢㄊㄧㄢㄑㄧㄏㄣㄏㄠ", paper.candidateChrome(false), caret = 8)
        lay(center, 380, 240)
        save(Bitmap.createBitmap(380, 240, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); c.drawColor(0xFFDDDDDD.toInt()); center.draw(c) }, "center")
        d.close()
    }
}

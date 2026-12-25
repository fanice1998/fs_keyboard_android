package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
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
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlideShotTest {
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
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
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

    private inner class Scene(val a: Activity, d: FeixueDecoder, val spec: ThemeSpec, val night: Boolean, val panel: PreviewPanel) {
        val field = Field(); var state = ImeUiState()
        val preview = ThemePreview(a).apply { setActive(false); backdrop.loadsItself = false; virtualWidthPx = 720; bind(spec, night, false, panel, false, a.filesDir) }
        fun <T> part(name: String): T { @Suppress("UNCHECKED_CAST") return ThemePreview::class.java.getDeclaredField(name).apply { isAccessible = true }.get(preview) as T }
        val keys: KeyboardView = part("keyboard")
        val controller = CandidateController(context = a, connection = { field.connection }, editorInfo = { EditorInfo().apply { inputType = 1 } }, onUi = { state = it }, post = { it.run() }, decoder = d, glideRunner = { it.run() }, glideWidth = { it.length.toFloat() })
        var at = 0f to 0f
        init {
            render()
            if (panel != PreviewPanel.ZHUYIN) controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
            keys.glideAllowed = { controller.canGlideType(true, true) }
            keys.onGlide = { s, e -> controller.onGlide(s, e) }
            keys.onGlideDropped = { controller.onGlideDropped() }
            keys.onKey = { controller.onKey(it) }
            keys.keyPreviewEnabled = false
        }
        fun render() {
            part<CandidateBarView>("bar").render(state.candidates, spec.candidateChrome(night), place = spec.shape.readingPlace, readingText = state.preview, composing = true)
            lay(preview, 720)
        }
        val spots: Map<Char, Pair<Float, Float>> by lazy {
            val unit = KeyboardView::class.java.getDeclaredField("glideUnit").apply { isAccessible = true }.getFloat(keys)
            @Suppress("UNCHECKED_CAST") val m = KeyboardView::class.java.getDeclaredField("glideKeys").apply { isAccessible = true }.get(keys) as Map<Char, com.fskeyboard.ime.glide.Spot>
            m.mapValues { it.value.x * unit to it.value.y * unit } + ('_' to (keys.width * 0.52f to keys.height * 0.92f))
        }
        fun touch(action: Int) { val now = SystemClock.uptimeMillis(); MotionEvent.obtain(now, now, action, at.first, at.second, 0).also { keys.onTouchEvent(it) }.recycle() }
        fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        /** space = rest */
        fun draw(way: String, lift: Boolean = true) {
            var first = true
            for (c in way) {
                if (c == ' ') { pass(220); continue }
                val to = spots.getValue(c)
                if (first) { at = to; touch(MotionEvent.ACTION_DOWN); first = false; continue }
                val from = at
                for (step in 1..14) { pass(8); val t = step / 14f; val o = kotlin.math.sin(Math.PI * t).toFloat() * 0.05f; at = from.first + (to.first - from.first) * t - (to.second - from.second) * o to from.second + (to.second - from.second) * t + (to.first - from.first) * o; touch(MotionEvent.ACTION_MOVE) }
            }
            if (lift) { touch(MotionEvent.ACTION_UP); pass(400) }
        }
        fun shot(name: String) {
            render()
            println("ROW|$name|${field.text.substring(0, field.caret)}^${field.text.substring(field.caret)}|${state.preview}|${state.candidates.candidates.take(6).joinToString(" ") { it.text }}")
            val top = 130; val b = Bitmap.createBitmap(720, top + preview.height, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(if (night) 0xFF121212.toInt() else -1)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = if (night) -1 else 0xFF202020.toInt() }
            c.drawText(field.text.toString(), 30f, 80f, ink); field.span?.let { c.drawRect(30f + ink.measureText(field.text.substring(0, it.first)), 92f, 30f + ink.measureText(field.text.substring(0, it.last + 1)), 95f, ink) }
            c.translate(0f, top.toFloat()); preview.draw(c); save(b, name)
        }
    }

    @Test
    fun shots() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get(); val d = decoder(); val paper = BuiltinTheme.PAPER.spec()
        Scene(a, d, paper, false, PreviewPanel.ZHUYIN).run {
            draw("ㄐㄧㄣㄊㄧㄢ ㄨㄢㄕㄤ", lift = false); shot("zh-1-moving"); touch(MotionEvent.ACTION_UP); pass(400); shot("zh-2-lifted")
            controller.onKey(KeyAction.Bopomofo("ㄔ", ' ')); draw("ㄕㄣ ㄇㄜ"); shot("zh-3-more"); controller.onKey(KeyAction.Backspace); shot("zh-4-delete")
            controller.onKey(KeyAction.Enter); shot("zh-5-enter")
        }
        Scene(a, d, paper, true, PreviewPanel.ZHUYIN).run { draw("ㄨㄛㄇㄣ ㄇㄧㄥㄊㄧㄢ ㄗㄠㄕㄤ ㄎㄞㄏㄨㄟ", lift = false); shot("zh-night") }
        val latin = PreviewPanel.entries.first { it != PreviewPanel.ZHUYIN && it.name.let { n -> "LATIN" in n || "ENGLISH" in n || "EN" == n } }
        Scene(a, d, paper, false, latin).run { draw("se_you_at", lift = false); shot("en-1-moving"); touch(MotionEvent.ACTION_UP); pass(400); shot("en-2-lifted") }
    }

    @Test
    fun settings() {
        for ((tag, q) in listOf("zh" to "zh-rTW-w360dp-h780dp-xhdpi", "en" to "en-rUS-w360dp-h780dp-xhdpi")) {
            org.robolectric.RuntimeEnvironment.setQualifiers(q)
            val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
            val s = QuickScreen(a, KeyboardPreferences(a), {}, {})
            val v = s.view as View
            v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3200, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 720, 3200)
            val b = Bitmap.createBitmap(720, 3200, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFFDDE5EC.toInt()); v.draw(c); save(Bitmap.createScaledBitmap(b, 480, 2133, true), "settings-$tag")
        }
    }
}

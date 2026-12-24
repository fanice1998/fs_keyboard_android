package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.fskeyboard.ime.ui.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeRenderTest {
    private val out = File("/tmp/shots").apply { mkdirs() }

    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val small = Bitmap.createScaledBitmap(b, b.width * 3 / 5, b.height * 3 / 5, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 72, it) }.toByteArray()
        val text = java.util.Base64.getEncoder().encodeToString(bytes)
        text.chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun shot(a: Activity, spec: ThemeSpec, night: Boolean, name: String, panel: PreviewPanel = PreviewPanel.ZHUYIN, idle: Boolean = false, land: Boolean = false) {
        val p = ThemePreview(a)
        p.setActive(false)
        p.backdrop.loadsItself = false
        val w = if (land) 1560 else 720
        fun lay() {
            p.virtualWidthPx = w
            p.bind(spec, night, land, panel, panel == PreviewPanel.CANDIDATES, a.filesDir, idle)
            p.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            p.layout(0, 0, w, p.measuredHeight)
        }
        lay()
        val params = p.backdrop.current
        val src = params?.source
        if (params != null && src != null) {
            p.backdrop.showStill(ThemeBackdropDrawable.render(a, params, src, p.virtualWidth(), p.virtualHeight()))
        }
        save(p, name)
    }

    @Test
    fun themes() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        for (b in BuiltinTheme.values()) for (n in listOf(false, true)) shot(a, b.spec(), n, "builtin-${b.id}-${if (n) "n" else "d"}")
        val paper = BuiltinTheme.PAPER.spec()
        fun v(change: (ThemeShape) -> ThemeShape) = paper.copy(shape = change(paper.shape))
        for (k in KeyLayout.values()) for (c in CornerKind.values()) shot(a, v { it.copy(keyLayout = k, cornerKind = c, keyCornerDp = 12, keyBorderStyle = KeyBorderStyle.FULL, keyBorderDp = 1f) }, false, "key-$k-$c")
        for (f in LabelFont.values()) shot(a, v { it.copy(labelFont = f, labelWeight = 700, cornerHint = CornerHint.QWERTY, spaceText = "飛雪") }, false, "font-$f")
        for (al in LabelAlign.values()) shot(a, v { it.copy(labelAlign = al, labelSp = 26, toneSp = 30, iconDp = 30, cornerHint = CornerHint.QWERTY, labelBacking = LabelBacking.OUTLINE) }, true, "align-$al")
        for (s in CandidateStyle.values()) shot(a, v { it.copy(candidateStyle = s, candidateFirstBig = true, readingPlace = ReadingPlace.BAR, candidateSp = 20) }, false, "cand-$s")
        shot(a, v { it.copy(idleTools = IdleTool.values().take(6)) }, false, "tools", idle = true)
        shot(a, v { it.copy(idleTools = IdleTool.values().toList().takeLast(6)) }, true, "tools2", idle = true)
        for (pt in BackgroundPattern.values()) shot(a, v { it.copy(pattern = pt, patternPercent = 60, patternSizeDp = 24) }, false, "pattern-$pt")
        shot(a, v { it.copy(sidePaddingDp = 20, bottomPaddingDp = 30, pattern = BackgroundPattern.SNOW, keyLayout = KeyLayout.CAP) }, false, "spacing")
        for (g in GradientAngle.values()) shot(a, BuiltinTheme.TEXT_ONLY.spec().let { it.copy(shape = it.shape.copy(gradientAngle = g)) }, false, "grad-$g")
        shot(a, BuiltinTheme.MATCHA.spec(), false, "matcha-land", land = true)
        shot(a, BuiltinTheme.THICK_CAP.spec(), true, "cap-land", land = true)
        shot(a, BuiltinTheme.WORKBOOK.spec(), false, "workbook-en", PreviewPanel.ENGLISH)
        shot(a, BuiltinTheme.WORKBOOK.spec(), false, "workbook-cand", PreviewPanel.CANDIDATES)
        shot(a, BuiltinTheme.MATCHA.spec(), true, "matcha-emoji", PreviewPanel.EMOJI)
        shot(a, BuiltinTheme.MATCHA.spec(), true, "matcha-hand", PreviewPanel.HANDWRITING)
        val r = kotlin.random.Random(7)
        for (i in 0 until 8) shot(a, ThemeGenerator.random(paper, r), i % 2 == 1, "random-$i")
        val img = paper.copy(shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE, keyLayout = KeyLayout.BARE, pattern = BackgroundPattern.SNOW), lightImage = ThemeImage.preset("snow"), darkImage = ThemeImage.preset("snow"))
        shot(a, img, false, "img-d"); shot(a, img, true, "img-n")
        for (id in PRESET_IMAGE_IDS) for (n in listOf(false, true)) {
            val s = paper.copy(shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE), lightImage = ThemeImage.preset(id), darkImage = ThemeImage.preset(id))
            shot(a, s, n, "img-$id-$n")
        }
        val thumbs = ThemeThumbnails(a)
        var thumb: Bitmap? = null
        thumbs.request(paper.copy(shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE), lightImage = ThemeImage.preset("coast")), false, a.filesDir) { thumb = it }
        for (i in 0 until 50) { if (thumb != null) break; Thread.sleep(100); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        val iv = android.widget.ImageView(a).apply { setImageBitmap(thumb); layout(0, 0, thumb!!.width, thumb!!.height) }
        save(iv, "thumb-coast")
        for (k in listOf(KeyAnimation.SNOW, KeyAnimation.GLOW)) for (n in listOf(false, true)) {
            val s = v { it.copy(animation = k) }
            val p = ThemePreview(a); p.setActive(false); p.virtualWidthPx = 720
            p.bind(s, n, false, PreviewPanel.ZHUYIN, false, a.filesDir)
            p.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            p.layout(0, 0, 720, p.measuredHeight)
            a.setContentView(p)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            p.playAnimationSample()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 180)
            save(p, "fx-$k-$n")
        }
    }

    private fun texts(v: View, all: MutableList<TextView> = ArrayList()): List<TextView> {
        if (v is TextView && v.isClickable) all += v
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), all)
        return all
    }

    @Test
    fun editor() {
        val control = Robolectric.buildActivity(Activity::class.java)
        control.get().setTheme(com.fskeyboard.ime.R.style.Theme_FsKeyboard)
        val a = control.setup().get()
        val host = FrameLayout(a)
        a.setContentView(host)
        val undo = View(a)
        val page = ThemeEditorPage(a, KeyboardPreferences(a), host, undo, 1)
        page.onShown()
        fun lay() {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            host.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, 720, 1500)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
        }
        val failed = ArrayList<String>()
        fun tap(label: String): Boolean {
            val t = texts(host).firstOrNull { it.text.toString() == label } ?: return false
            try {
                t.performClick(); lay()
            } catch (e: Throwable) {
                println("CRASH|$label|$e|" + e.stackTrace.take(6).joinToString(" < ")); failed += label
            }
            return true
        }
        lay()
        var n = 0
        val tabs = listOf("主題", "背景", "按鍵", "文字", "候選列", "手感")
        println("clickable: " + texts(host).map { it.text })
        for (t in tabs) {
            if (!tap(t)) { println("NO TAB $t"); continue }
            val sections = texts(host).map { it.text.toString() }
            println("tab $t -> $sections")
            save(host, "ed-${n++}-$t")
        }
        // Tap every control once on every tab; nothing may crash.
        for (t in tabs) {
            tap(t)
            val labels = texts(host).map { it.text.toString() }.distinct()
            for (l in labels) {
                if (l in tabs || l.contains("照片") || l.contains("相簿")) continue
                tap(l)
            }
            save(host, "ed-after-$t")
            for (i in 0 until 60) undo.performClick()
            lay()
        }
        page.onHidden(); page.release()
        org.junit.Assert.assertTrue("crashed: $failed", failed.isEmpty())
    }
}

package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.R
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
@Config(sdk = [34], qualifiers = "en-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotTest {
    private fun save(v: View, name: String, bg: Int? = null) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); if (bg != null) c.drawColor(bg)
        v.draw(c)
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int, h: Int = 0) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), if (h == 0) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, v.measuredHeight)
    }
    private fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } }.orEmpty())
    private fun tall(a: Activity, page: View, name: String) {
        val root = page.rootView
        lay(root, 720, 1560)
        val scroll = all(page).filterIsInstance<ScrollView>().filter { it.isShown }.maxByOrNull { it.getChildAt(0)?.height ?: 0 }
        val extra = scroll?.let { (it.getChildAt(0).height - it.height).coerceAtLeast(0) } ?: 0
        if (extra > 0) lay(root, 720, 1560 + extra)
        for (i in 0..3) org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        save(root, name, 0xFFFFFFFF.toInt())
    }
    private fun settings(prefix: String) {
        for ((row, page) in listOf(R.id.menu_keyboard to R.id.page_keyboard, R.id.menu_input to R.id.page_input, R.id.menu_pen to R.id.page_pen, R.id.menu_language to R.id.page_language, R.id.menu_system to R.id.page_system, R.id.menu_log to R.id.page_log, R.id.menu_feel to R.id.page_appearance, R.id.menu_appearance to R.id.page_appearance)) {
            val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
            if (row == R.id.menu_keyboard) tall(a, a.findViewById(R.id.settings_menu), "$prefix-menu")
            a.findViewById<View>(row).performClick()
            val v = a.findViewById<View>(page)
            tall(a, v, prefix + "-" + a.resources.getResourceEntryName(row))
            for ((l, p) in listOf(R.id.computer_keys_row to R.id.page_directions, R.id.handwriting_gestures_row to R.id.page_gestures, R.id.privacy_row to R.id.page_privacy, R.id.licences_row to R.id.page_licences)) v.findViewById<View>(l)?.let { it.performClick(); tall(a, a.findViewById(p), prefix + "-" + a.resources.getResourceEntryName(p)) }
            if (row == R.id.menu_appearance) for (t in listOf(R.string.theme_tab_background, R.string.theme_tab_keys, R.string.theme_tab_text, R.string.theme_tab_candidates, R.string.theme_section_shelf, R.string.theme_section_quick, R.string.theme_section_share)) {
                val word = a.getString(t)
                val hit = all(v).filterIsInstance<TextView>().firstOrNull { it.isShown && it.text.toString().lines()[0] == word } ?: run { println("NOTAB $word"); null } ?: continue
                var c: View? = hit; while (c != null && !c.isClickable) c = c.parent as? View
                c?.performClick(); tall(a, v, prefix + "-look-" + a.resources.getResourceEntryName(t))
                if (a.resources.getResourceEntryName(t).startsWith("theme_section") || true) a.onBackPressed()
                if (a.findViewById<View>(R.id.settings_menu).visibility == View.VISIBLE) a.findViewById<View>(row).performClick()
            }
        }
    }
    @Test fun english() = settings("en")
    @Test @Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi") fun chinese() = settings("zh")
    @Test @Config(sdk = [34], qualifiers = "en-w780dp-h360dp-land-xhdpi") fun land() {
        val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
        a.findViewById<View>(R.id.menu_language).performClick()
        val root = a.findViewById<View>(R.id.settings_root).rootView; lay(root, 1560, 720); for (i in 0..3) org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)); save(root, "en-land-language", -1)
    }
    @Test fun dialog() {
        val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
        ClearMemory.ask(a)
        val v = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        lay(v, 660); save(v, "en-clear", -1)
    }
    @Test fun keyboards() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val spec = BuiltinTheme.PAPER.spec()
        for (p in PreviewPanel.values()) {
            val v = ThemePreview(a); v.setActive(false); v.backdrop.loadsItself = false; v.virtualWidthPx = 720
            v.bind(spec, false, false, p, p == PreviewPanel.CANDIDATES, a.filesDir); lay(v, 720); save(v, "key-$p")
        }
        val k = KeyboardView(a); k.rowHeightDp = 52; k.theme = KeyboardTheme.paper()
        for ((m, h) in listOf(KeyboardMode.SYMBOLS to KeyboardMode.HANDWRITING)) { k.setMode(m, KeyboardMode.ZHUYIN, home = h); lay(k, 720); save(k, "key-back") }
    }
}

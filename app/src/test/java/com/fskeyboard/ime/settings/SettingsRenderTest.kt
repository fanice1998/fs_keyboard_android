package com.fskeyboard.ime.settings

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ThemeImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** Temporary: draws every settings page into the log. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsRenderTest {
    private fun save(v: View, name: String, share: Float = 0.6f) {
        if (v.width <= 0 || v.height <= 0) {
            println("EMPTY|$name")
            return
        }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(v.context.getColor(R.color.settings_page))
        v.draw(c)
        val small = Bitmap.createScaledBitmap(b, (b.width * share).toInt(), (b.height * share).toInt(), true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun idle(ms: Long = 60) = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun name(v: View): String {
        val id = if (v.id != View.NO_ID) runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() else null
        return "${v.javaClass.simpleName}:${id ?: (v as? TextView)?.text ?: v.contentDescription}"
    }

    private fun audit(where: String, v: View, density: Float) {
        if (v.visibility != View.VISIBLE) return
        if (v.isClickable && v.isEnabled && v.width > 0) {
            val w = v.width / density
            val h = v.height / density
            if (w < 47.5f || h < 47.5f) println("SMALL|$where|${name(v)}|${w.toInt()}x${h.toInt()}")
        }
        if (v is TextView && v.layout != null && v.width > 0) {
            val room = v.height - v.compoundPaddingTop - v.compoundPaddingBottom
            val lines = v.layout.lineCount
            var cut = v.layout.height > room + 2
            for (i in 0 until lines) {
                if (v.layout.getEllipsisCount(i) > 0) cut = true
                if (v.layout.getLineWidth(i) > v.width - v.compoundPaddingLeft - v.compoundPaddingRight + 2) cut = true
            }
            if (cut) println("CUT|$where|${name(v)}|${v.text.toString().take(20)}|room $room layout ${v.layout.height}")
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) audit(where, v.getChildAt(i), density)
    }

    private fun clickables(v: View, into: MutableList<View> = ArrayList()): List<View> {
        if (v.visibility != View.VISIBLE) return into
        if (v.isClickable) into += v
        if (v is ViewGroup) for (i in 0 until v.childCount) clickables(v.getChildAt(i), into)
        return into
    }

    private fun bitmapOf(v: ThemePreview): Any? =
        v.backdrop.javaClass.getDeclaredField("bitmap").apply { isAccessible = true }.get(v.backdrop)

    private fun walk(tag: String, qualifiers: String, font: Float, wide: Boolean) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        setUpQuietWorkManager(RuntimeEnvironment.getApplication())
        val spec = BuiltinTheme.PAPER.spec()
        KeyboardPreferences(RuntimeEnvironment.getApplication()).setThemeSpec(
            spec.copy(
                shape = spec.shape.copy(backgroundKind = BackgroundKind.IMAGE),
                lightImage = ThemeImage.preset("coast"),
                darkImage = ThemeImage.preset("coast"),
            ),
            true,
        )
        com.fskeyboard.ime.keyboard.SelectionLog.FILE_NAME.let { java.io.File(RuntimeEnvironment.getApplication().filesDir, it).writeText("x\n".repeat(2680)) }
        val control = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup()
        val activity = control.get()
        val density = activity.resources.displayMetrics.density
        idle()
        val decor = activity.window.decorView
        val menu = activity.findViewById<SettingsPageView>(R.id.settings_menu)
        save(decor, "$tag-root")
        save(menu.list, "$tag-root-all", 0.45f)
        audit("$tag-root", decor, density)
        fun page(id: Int, label: String) {
            idle(400)
            val view = activity.findViewById<SettingsPageView>(id)
            save(decor, "$tag-$label-top")
            save(view.list, "$tag-$label-all", 0.45f)
            audit("$tag-$label", view, density)
            println("HEIGHT|$tag-$label|${view.list.height}|${view.scroll.height}")
        }
        fun back(id: Int) {
            activity.findViewById<View>(id).findViewById<View>(R.id.page_back).performClick()
            idle(400)
        }
        menu.findViewById<View>(R.id.menu_keyboard).performClick()
        activity.findViewById<View>(R.id.latin_computer_keys_switch).performClick()
        activity.findViewById<View>(R.id.computer_keys_row).performClick()
        page(R.id.page_directions, "directions")
        back(R.id.page_directions)
        back(R.id.page_keyboard)
        menu.findViewById<View>(R.id.menu_pen).performClick()
        activity.findViewById<View>(R.id.handwriting_gestures_row).performClick()
        page(R.id.page_gestures, "gestures")
        back(R.id.page_gestures)
        back(R.id.page_pen)
        menu.findViewById<View>(R.id.menu_appearance).performClick()
        idle(400)
        val host = activity.findViewById<FrameLayout>(R.id.theme_editor_host)
        fun press(label: String): Boolean {
            val found = clickables(host).firstOrNull { (it as? TextView)?.text?.toString() == label } ?: return false
            found.performClick()
            idle(300)
            return true
        }
        fun inside(view: View): android.widget.ScrollView? {
            if (view is android.widget.ScrollView) return view
            if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) inside(view.getChildAt(i))?.let { return it }
            return null
        }
        fun shot(label: String) {
            // A phone draws every frame. The picture is asked for once the first drawing has given its size.
            decor.draw(Canvas(Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)))
            idle(50)
            var waited = 0
            fun picture(v: View): Boolean = (v is ThemePreview && v.isShown && v.backdrop.current?.source != null && bitmapOf(v) == null) ||
                (v is ViewGroup && (0 until v.childCount).any { picture(v.getChildAt(it)) })
            while (waited < 8000 && picture(host)) {
                Thread.sleep(200)
                idle(50)
                waited += 200
            }
            println("WAITED|$tag-$label|$waited")
            save(decor, "$tag-$label", 0.5f)
            val all = inside(host)?.getChildAt(0)
            if (all != null && all.height > (all.parent as View).height + 40) save(all, "$tag-$label-all", 0.42f)
            audit("$tag-$label", decor, density)
        }
        fun home() = activity.findViewById<View>(R.id.page_appearance).findViewById<View>(R.id.page_back).performClick().also { idle(400) }
        shot("home")
        for ((id, names) in listOf(
            R.id.theme_open_background to listOf(R.string.theme_section_pattern, R.string.theme_section_frame, R.string.theme_section_spacing),
            R.id.theme_open_keys to listOf(R.string.theme_section_key_depth, R.string.theme_section_key_colors, R.string.theme_section_key_border),
            R.id.theme_open_text to listOf(R.string.theme_section_size, R.string.theme_section_zones, R.string.theme_section_hints),
            R.id.theme_open_candidates to listOf(R.string.theme_section_cand_colors, R.string.theme_section_cand_reading, R.string.theme_section_cand_tools),
            R.id.theme_open_shelf to emptyList(),
            R.id.theme_open_quick to emptyList(),
            R.id.theme_open_share to emptyList(),
        )) {
            activity.findViewById<View>(id).performClick()
            idle(400)
            val label = activity.resources.getResourceEntryName(id).removePrefix("theme_open_")
            shot(label)
            names.forEachIndexed { n, name ->
                if (!press(activity.getString(name))) println("NOTAB|$tag|${activity.getString(name)}")
                if (tag != "night") shot("$label$n")
            }
            home()
        }
        activity.findViewById<View>(R.id.theme_open_background).performClick()
        idle(400)
        press(activity.getString(R.string.theme_section_image))
        if (press(activity.getString(R.string.theme_adjust_position))) {
            shot("position")
            press(activity.getString(R.string.theme_position_done))
        } else {
            println("NOTAB|$tag|position")
        }
        home()
        activity.findViewById<View>(R.id.theme_open_keys).performClick()
        idle(400)
        press(activity.getString(R.string.theme_section_key_colors))
        val color = clickables(host).firstOrNull { it.contentDescription?.contains("#") == true }
        if (color != null) {
            color.performClick()
            idle(300)
            val dialog: Dialog? = ShadowDialog.getLatestDialog()
            val view = dialog?.window?.decorView
            if (view != null) {
                save(view, "$tag-color")
                audit("$tag-color", view, density)
                dialog.dismiss()
            }
        }
        home()
        home()
        menu.findViewById<View>(R.id.menu_feel).performClick()
        idle(400)
        shot("feel")
        val r = Rect()
        host.getGlobalVisibleRect(r)
        println("HOST|$tag|$r|decor ${decor.width}x${decor.height}")
        control.pause().stop().destroy()
    }

    @Test(timeout = 240_000)
    fun portrait() = walk("port", "zh-rTW-w384dp-h780dp-port-notnight-xhdpi", 1f, false)

    @Test(timeout = 240_000)
    fun night() = walk("night", "zh-rTW-w384dp-h780dp-port-night-xhdpi", 1f, false)

    @Test(timeout = 240_000)
    fun landscape() = walk("land", "zh-rTW-w780dp-h360dp-land-notnight-xhdpi", 1f, true)

    @Test(timeout = 240_000)
    fun largeText() = walk("large", "zh-rTW-w384dp-h780dp-port-notnight-xhdpi", 1.5f, false)
}

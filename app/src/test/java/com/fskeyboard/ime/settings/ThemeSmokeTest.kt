package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundPattern
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.CornerKind
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.LabelAlign
import com.fskeyboard.ime.ui.LabelFont
import com.fskeyboard.ime.ui.PRESET_IMAGE_IDS
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.ui.ThemeBackdropDrawable
import com.fskeyboard.ime.ui.ThemeImage
import com.fskeyboard.ime.ui.ThemeShape
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * Draws real themes with the real views, and presses every button of the editor. The rules have
 * their own tests. This one is for what only shows when it is drawn, like a picture that never came.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSmokeTest {
    private val paper = BuiltinTheme.PAPER.spec()

    private fun shaped(change: (ThemeShape) -> ThemeShape): ThemeSpec = paper.copy(shape = change(paper.shape))

    private fun draw(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private fun picture(activity: Activity, spec: ThemeSpec, night: Boolean, panel: PreviewPanel = PreviewPanel.ZHUYIN, landscape: Boolean = false): Bitmap {
        val preview = ThemePreview(activity)
        preview.setActive(false)
        preview.backdrop.loadsItself = false
        val width = if (landscape) 1560 else 720
        preview.virtualWidthPx = width
        preview.bind(spec, night, landscape, panel, panel == PreviewPanel.CANDIDATES, activity.filesDir)
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        preview.layout(0, 0, width, preview.measuredHeight)
        val params = preview.backdrop.current
        val source = params?.source
        if (params != null && source != null) {
            val made = ThemeBackdropDrawable.render(activity, params, source, preview.virtualWidth(), preview.virtualHeight())
            assertNotNull("no picture from $source", made)
            preview.backdrop.showStill(made)
        }
        return draw(preview)
    }

    private fun image(id: String): ThemeSpec = paper.copy(
        shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE),
        lightImage = ThemeImage.preset(id),
        darkImage = ThemeImage.preset(id),
    )

    @Test
    fun everyLookDraws() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val plain = picture(activity, paper, false)
        for (theme in BuiltinTheme.values()) for (night in listOf(false, true)) {
            for (panel in PreviewPanel.values()) picture(activity, theme.spec(), night, panel)
            picture(activity, theme.spec(), night, landscape = true)
        }
        for (layout in KeyLayout.values()) for (corner in CornerKind.values()) {
            picture(activity, shaped { it.copy(keyLayout = layout, cornerKind = corner, keyBorderStyle = KeyBorderStyle.FULL) }, false)
        }
        for (font in LabelFont.values()) for (align in LabelAlign.values()) {
            picture(activity, shaped { it.copy(labelFont = font, labelAlign = align, cornerHint = CornerHint.QWERTY) }, true)
        }
        for (style in CandidateStyle.values()) {
            picture(activity, shaped { it.copy(candidateStyle = style, readingPlace = ReadingPlace.BAR, idleTools = IdleTool.values().toList()) }, false)
        }
        for (pattern in BackgroundPattern.values()) {
            val made = picture(activity, shaped { it.copy(pattern = pattern) }, false)
            assertTrue("$pattern", (pattern == BackgroundPattern.NONE) == made.sameAs(plain))
        }
    }

    @Test
    fun everyBundledPictureShows() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        for (night in listOf(false, true)) {
            val plain = picture(activity, paper, night)
            for (id in PRESET_IMAGE_IDS) assertFalse("$id $night", picture(activity, image(id), night).sameAs(plain))
        }
    }

    @Test
    fun aThumbnailShowsThePicture() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val thumbnails = ThemeThumbnails(activity)
        fun of(spec: ThemeSpec): Bitmap? {
            var made: Bitmap? = null
            thumbnails.request(spec, false, activity.filesDir) { made = it }
            for (i in 0 until 100) {
                if (made != null) break
                Thread.sleep(50)
                Shadows.shadowOf(Looper.getMainLooper()).idle()
            }
            return made
        }
        val plain = of(paper)
        val photo = of(image("coast"))
        assertNotNull(plain)
        assertNotNull(photo)
        assertFalse(photo!!.sameAs(plain))
        thumbnails.release()
    }

    private fun nameOf(view: View): String? = when (view) {
        is TextView -> view.text.toString()
        is SettingsLink -> view.name
        is ImageButton -> view.contentDescription?.toString()
        is ViewGroup -> view.contentDescription?.toString()
        else -> null
    }

    private fun buttons(view: View, into: MutableList<View> = ArrayList()): List<View> {
        if (view.isClickable && nameOf(view) != null) into += view
        if (view is ViewGroup) for (i in 0 until view.childCount) buttons(view.getChildAt(i), into)
        return into
    }

    @Test
    fun everyEditorButtonCanBePressed() {
        val control = Robolectric.buildActivity(Activity::class.java)
        control.get().setTheme(R.style.Theme_FsKeyboard)
        val activity = control.setup().get()
        val host = FrameLayout(activity)
        val undo = View(activity)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val tools = LinearLayout(activity)
        activity.setContentView(column)
        column.addView(tools)
        column.addView(host, LinearLayout.LayoutParams(720, 1400))
        val page = ThemeEditorPage(activity, KeyboardPreferences(activity), host, undo, tools, 1)
        fun settle() {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            column.measure(
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY),
            )
            column.layout(0, 0, 720, 1500)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        fun press(label: String): Boolean {
            val button = buttons(column).firstOrNull { nameOf(it) == label } ?: return false
            button.performClick()
            settle()
            return true
        }
        val pages = listOf(
            R.string.theme_tab_background, R.string.theme_tab_keys, R.string.theme_tab_text, R.string.theme_tab_candidates,
            R.string.theme_section_shelf, R.string.theme_section_quick, R.string.theme_section_share,
        ).map { activity.getString(it) }
        fun pressAll(skip: List<String> = emptyList()) {
            for (label in buttons(column).mapNotNull { nameOf(it) }.distinct()) if (label !in skip) press(label)
            draw(column)
            repeat(60) { undo.performClick() }
            settle()
        }
        fun atHome() = buttons(column).any { it.id == R.id.theme_open_background }
        page.onShown()
        settle()
        pressAll(skip = pages)
        for (name in pages) {
            assertTrue(name, press(name))
            assertFalse("$name did not open", atHome())
            pressAll()
            // One of the buttons may have opened the picture's position, which closes first.
            while (!atHome()) {
                assertTrue(name, page.onBack())
                settle()
            }
        }
        assertFalse(page.onBack())
        page.onHidden()
        page.onShown(tab = ThemeTab.FEEL)
        settle()
        pressAll()
        assertFalse(page.onBack())
        page.onHidden()
        page.release()
    }
}

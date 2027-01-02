package com.fskeyboard.ime.settings

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.TextView
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The settings with words that are longer than the English ones, as in German. Nothing may be cut off,
 * pushed out of the screen or broken in the middle of a word.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LongTextTest {
    private val pages = mapOf(
        R.id.menu_appearance to R.id.page_appearance, R.id.menu_keyboard to R.id.page_keyboard, R.id.menu_feel to R.id.page_appearance,
        R.id.menu_pick to R.id.page_pick, R.id.menu_quick to R.id.page_quick, R.id.menu_pen to R.id.page_pen, R.id.menu_voice to R.id.page_voice, R.id.menu_language to R.id.page_language,
        R.id.menu_about to R.id.page_about, R.id.menu_records to R.id.page_records,
    )

    private val innerPages = listOf(
        R.id.computer_keys_row to R.id.page_directions, R.id.handwriting_gestures_row to R.id.page_gestures,
        R.id.privacy_row to R.id.page_privacy, R.id.licences_row to R.id.page_licences,
    )

    /** The way to each page of the theme editor. */
    private val editorPages = listOf(
        listOf(R.string.theme_section_shelf), listOf(R.string.theme_section_quick), listOf(R.string.theme_section_share),
        listOf(R.string.theme_tab_background), listOf(R.string.theme_tab_background, R.string.theme_section_pattern),
        listOf(R.string.theme_tab_background, R.string.theme_section_frame),
        listOf(R.string.theme_tab_keys), listOf(R.string.theme_tab_keys, R.string.theme_section_key_depth),
        listOf(R.string.theme_tab_keys, R.string.theme_section_key_colors), listOf(R.string.theme_tab_keys, R.string.theme_section_key_border),
        listOf(R.string.theme_tab_text), listOf(R.string.theme_tab_text, R.string.theme_section_size),
        listOf(R.string.theme_tab_text, R.string.theme_section_zones), listOf(R.string.theme_tab_text, R.string.theme_section_hints),
        listOf(R.string.theme_tab_candidates), listOf(R.string.theme_tab_candidates, R.string.theme_section_cand_colors),
        listOf(R.string.theme_tab_candidates, R.string.theme_section_cand_reading), listOf(R.string.theme_tab_candidates, R.string.theme_section_cand_tools),
    )

    @Test
    fun theEnglishTextFits() = check(longer = false, fontScale = 1f)

    @Test
    fun theEnglishTextFitsInALargeFont() = check(longer = false, fontScale = 1.3f)

    @Test
    fun longerWordsFit() = check(longer = true, fontScale = 1f)

    private fun check(longer: Boolean, fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        val found = ArrayList<String>()
        for ((row, pageId) in pages) {
            val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
            val menu = activity.findViewById<View>(R.id.settings_menu)
            if (row == R.id.menu_appearance) found += problems("menu", menu, longer)
            menu.findViewById<View>(row).performClick()
            val page = activity.findViewById<View>(pageId)
            found += problems(activity.resources.getResourceEntryName(row), page, longer)
            // The rows that open a page of their own.
            for ((link, inner) in innerPages) {
                val opens = page.findViewById<View>(link) ?: continue
                opens.performClick()
                found += problems(activity.resources.getResourceEntryName(inner), activity.findViewById(inner), longer)
                activity.findViewById<View>(row).performClick()
            }
        }
        for (path in editorPages) {
            val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
            activity.findViewById<View>(R.id.menu_appearance).performClick()
            val page = activity.findViewById<View>(R.id.page_appearance)
            for (name in path) tap(page, activity.getString(name))
            found += problems(path.joinToString(" / ") { activity.resources.getResourceEntryName(it) }, page, longer)
        }
        assertEquals("\n" + found.joinToString("\n") + "\n", emptyList<String>(), found)
    }

    /** Taps the row, tile or tab that starts with [word]. */
    private fun tap(page: View, word: String) {
        val text = shown(page).filterIsInstance<TextView>().firstOrNull { it.text.lines().first() == word }
        var view: View? = checkNotNull(text) { "nothing says $word" }
        while (view != null && !view.isClickable) view = view.parent as? View
        checkNotNull(view) { "$word can not be tapped" }.performClick()
    }

    private fun problems(name: String, page: View, longer: Boolean): List<String> {
        val root = page.rootView
        fun lay() {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, WIDTH, HEIGHT)
        }
        lay()
        val texts = shown(page).filterIsInstance<TextView>().filter { it !is EditText && it.text.isNotEmpty() }
        if (longer) {
            for (text in texts) text.text = stretch(text.text.toString())
            lay()
        }
        return texts.mapNotNull { text -> problem(text)?.let { "$name: $it: \"${text.text}\"" } }
    }

    private fun shown(view: View): List<View> {
        // The keyboard in the preview is laid out in its own width and drawn smaller.
        if (view.visibility != View.VISIBLE || view is ThemePreview) return emptyList()
        return listOf(view) + ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { shown(group.getChildAt(it)) } }.orEmpty())
    }

    private fun problem(view: TextView): String? {
        val layout = view.layout ?: return "no layout"
        val text = layout.text
        val room = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
        if (layout.height > room + 1) return "cut off below, ${layout.height} in $room"
        for (line in 0 until layout.lineCount) {
            if (layout.getEllipsisCount(line) > 0) return "shortened"
            val end = layout.getLineEnd(line)
            if (end in 1 until text.length && inAWord(text[end - 1]) && inAWord(text[end])) return "a word is broken"
        }
        // A row that scrolls sideways may be wider than the screen.
        var parent = view.parent
        var left = view.left
        while (parent is View) {
            if (parent is HorizontalScrollView) return null
            left += parent.left - parent.scrollX
            parent = parent.parent
        }
        if (left < 0 || left + view.width > WIDTH) return "outside the screen, $left to ${left + view.width}"
        return null
    }

    /** Chinese may go on in the next line after any character. */
    private fun inAWord(char: Char) = char.isLetter() && !Character.isIdeographic(char.code)

    /** "Suggestion bar" becomes "Suggestionenem barem": every word of four letters or more is 40 % longer. */
    private fun stretch(text: String): String = Regex("""\p{L}{4,}""").replace(text) { word ->
        word.value + "enemerung".repeat(3).take(kotlin.math.ceil(word.value.length * 0.4).toInt())
    }

    private companion object {
        const val WIDTH = 720
        const val HEIGHT = 1560
    }
}

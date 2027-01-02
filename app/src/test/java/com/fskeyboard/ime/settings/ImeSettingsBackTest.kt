package com.fskeyboard.ime.settings

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ThemeImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

/** Back on the real settings screen. Android 16 needs [SettingsBackGate] armed on every page but the menu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class ImeSettingsBackTest {
    private lateinit var activity: ImeSettingsActivity

    private val pages = listOf(
        R.id.settings_menu, R.id.page_appearance, R.id.page_keyboard, R.id.page_directions, R.id.page_pick,
        R.id.page_quick, R.id.page_pen, R.id.page_voice, R.id.page_gestures, R.id.page_about, R.id.page_records,
        R.id.page_privacy, R.id.page_licences, R.id.page_licence_text,
    )

    @Before
    fun openSettings() {
        val spec = BuiltinTheme.PAPER.spec()
        KeyboardPreferences(RuntimeEnvironment.getApplication()).setThemeSpec(
            spec.copy(
                shape = spec.shape.copy(backgroundKind = BackgroundKind.IMAGE),
                lightImage = ThemeImage.preset("coast"),
                darkImage = ThemeImage.preset("coast"),
            ),
            true,
        )
        activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        settle()
    }

    private fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    private fun tap(id: Int) {
        activity.findViewById<View>(id).performClick()
        settle()
    }

    @Suppress("DEPRECATION")
    private fun back() {
        activity.onBackPressed()
        settle()
    }

    private fun assertShows(page: Int) {
        for (id in pages) {
            val expected = if (id == page) View.VISIBLE else View.GONE
            assertEquals(activity.resources.getResourceEntryName(id), expected, activity.findViewById<View>(id).visibility)
        }
        assertEquals(page != R.id.settings_menu, activity.backGate.armed)
        assertFalse(activity.isFinishing)
    }

    @Test
    fun backReturnsToTheMenuAndIsTheSystemsOnlyThere() {
        assertShows(R.id.settings_menu)
        for ((menu, page) in listOf(
            R.id.menu_keyboard to R.id.page_keyboard,
            R.id.menu_appearance to R.id.page_appearance,
            R.id.menu_feel to R.id.page_appearance,
            R.id.menu_pick to R.id.page_pick,
            R.id.menu_quick to R.id.page_quick,
            R.id.menu_pen to R.id.page_pen,
            R.id.menu_voice to R.id.page_voice,
            R.id.menu_about to R.id.page_about,
            R.id.menu_records to R.id.page_records,
        )) {
            tap(menu)
            assertShows(page)
            back()
            // Nothing is armed here, so the next back is the system's and leaves the app.
            assertShows(R.id.settings_menu)
        }
    }

    @Test
    fun theHelpPageGoesBackToThePageItCameFrom() {
        tap(R.id.menu_pen)
        tap(R.id.handwriting_gestures_row)
        assertShows(R.id.page_gestures)
        back()
        assertShows(R.id.page_pen)
        back()
        assertShows(R.id.settings_menu)
    }

    @Test
    fun aLicenceGoesBackOnePageAtATime() {
        tap(R.id.menu_records)
        tap(R.id.privacy_row)
        assertShows(R.id.page_privacy)
        back()
        assertShows(R.id.page_records)
        back()
        tap(R.id.menu_about)
        tap(R.id.licences_row)
        assertShows(R.id.page_licences)
        tap(R.id.licence_apache_row)
        assertShows(R.id.page_licence_text)
        back()
        assertShows(R.id.page_licences)
        back()
        assertShows(R.id.page_about)
        back()
        assertShows(R.id.settings_menu)
    }

    @Test
    fun theButtonOnThePageDoesTheSameAsBack() {
        tap(R.id.menu_pen)
        tap(R.id.handwriting_gestures_row)
        activity.findViewById<View>(R.id.page_gestures).findViewById<View>(R.id.page_back).performClick()
        assertShows(R.id.page_pen)
        activity.findViewById<View>(R.id.page_pen).findViewById<View>(R.id.page_back).performClick()
        assertShows(R.id.settings_menu)
    }

    @Test
    fun theDirectionsPageGoesBackToTheShortcutsPage() {
        KeyboardPreferences(activity).setComputerKeys(true)
        tap(R.id.menu_quick)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.computer_keys_row).visibility)
        tap(R.id.computer_keys_row)
        assertShows(R.id.page_directions)
        back()
        assertShows(R.id.page_quick)
    }

    private fun button(view: View, label: String): View? {
        if (view.visibility != View.VISIBLE) return null
        if (view is TextView && view.isClickable && view.text.toString() == label) return view
        if (view is SettingsLink && view.name == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) button(view.getChildAt(i), label)?.let { return it }
        }
        return null
    }

    private fun press(label: Int) {
        val name = activity.getString(label)
        val found = button(activity.findViewById(R.id.theme_editor_host), name)
        assertNotNull(name, found)
        found!!.performClick()
        settle()
    }

    /** The feel rows have no home above them, and opening the look again starts on its home. */
    @Test
    fun theFeelPageLeavesStraightToTheMenu() {
        tap(R.id.menu_appearance)
        tap(R.id.theme_open_keys)
        back()
        back()
        tap(R.id.menu_feel)
        val page = activity.findViewById<SettingsPageView>(R.id.page_appearance)
        assertEquals(activity.getString(R.string.menu_feel), page.title)
        assertEquals(null, activity.findViewById<View>(R.id.theme_open_keys))
        back()
        assertShows(R.id.settings_menu)
        tap(R.id.menu_appearance)
        assertEquals(activity.getString(R.string.menu_appearance), page.title)
        assertNotNull(activity.findViewById<View>(R.id.theme_open_keys))
    }

    @Test
    fun backClosesThePicturePositionBeforeItLeavesTheEditor() {
        tap(R.id.menu_appearance)
        press(R.string.theme_tab_background)
        press(R.string.theme_adjust_position)
        val host = activity.findViewById<ViewGroup>(R.id.theme_editor_host)
        val done = button(host, activity.getString(R.string.theme_position_done))
        assertNotNull(done)
        // Built is not enough: the controls once sat below the bottom of the screen.
        assertTrue("the done button is off the screen", done!!.getGlobalVisibleRect(Rect()) && done.height > 0)
        back()
        assertShows(R.id.page_appearance)
        assertNotNull(button(host, activity.getString(R.string.theme_adjust_position)))
        // From a page of the editor to its home first, and only then to the menu.
        back()
        assertShows(R.id.page_appearance)
        assertNotNull(activity.findViewById<View>(R.id.theme_open_background))
        assertEquals(activity.getString(R.string.menu_appearance), activity.findViewById<SettingsPageView>(R.id.page_appearance).title)
        back()
        assertShows(R.id.settings_menu)
    }
}

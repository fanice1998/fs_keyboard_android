package com.fskeyboard.ime.settings

import android.content.res.Configuration
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** The settings screen keeps its place: when going back a page, and when the phone is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h640dp-port-xhdpi")
class ImeSettingsPlaceTest {
    private lateinit var control: ActivityController<ImeSettingsActivity>
    private val activity: ImeSettingsActivity get() = control.get()

    @Before
    fun openSettings() {
        control = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup()
        settle()
    }

    private fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    private fun tap(id: Int) {
        activity.findViewById<View>(id).performClick()
        settle()
    }

    private fun turn() {
        val before = activity
        val next = Configuration(before.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp = 640
            screenHeightDp = 360
        }
        control.configurationChange(next)
        settle()
        assertNotSame("the screen was not built again", before, activity)
    }

    private fun shown(id: Int): Boolean = activity.findViewById<View>(id).visibility == View.VISIBLE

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
        val found = button(activity.findViewById(R.id.theme_editor_host), activity.getString(label))
        assertNotNull(activity.getString(label), found)
        found!!.performClick()
        settle()
    }

    private fun isChosen(label: Int): Boolean =
        button(activity.findViewById(R.id.theme_editor_host), activity.getString(label))?.isSelected == true

    @Test
    @Suppress("DEPRECATION")
    fun goingBackReturnsToTheSameSpotAndOpeningStartsAtTheTop() {
        KeyboardPreferences(activity).setComputerKeys(true)
        tap(R.id.menu_keyboard)
        val page: ScrollView = activity.findViewById<SettingsPageView>(R.id.page_keyboard).scroll
        page.scrollTo(0, 200)
        assertEquals(200, page.scrollY)
        tap(R.id.computer_keys_row)
        activity.onBackPressed()
        settle()
        assertEquals(200, page.scrollY)
        activity.onBackPressed()
        settle()
        tap(R.id.menu_keyboard)
        assertEquals(0, page.scrollY)
    }

    @Test
    fun turningThePhoneStaysOnThePage() {
        tap(R.id.menu_pen)
        tap(R.id.handwriting_gestures_row)
        turn()
        assertTrue(shown(R.id.page_gestures))
        assertTrue(activity.backGate.armed)
    }

    @Test
    fun turningThePhoneKeepsTheEditorWhereItWasAndItsUndo() {
        tap(R.id.menu_appearance)
        press(R.string.theme_tab_keys)
        press(R.string.theme_section_key_border)
        press(R.string.theme_border_bottom)
        turn()
        assertTrue(shown(R.id.page_appearance))
        assertEquals(activity.getString(R.string.theme_tab_keys), activity.findViewById<SettingsPageView>(R.id.page_appearance).title)
        assertTrue(isChosen(R.string.theme_section_key_border))
        assertTrue(isChosen(R.string.theme_border_bottom))
        val undo = activity.findViewById<View>(R.id.theme_undo)
        assertTrue(undo.isEnabled)
        undo.performClick()
        settle()
        assertTrue(!isChosen(R.string.theme_border_bottom))
    }

    @Test
    fun turningThePhoneNeverPutsAnOldSwitchBack() {
        val prefs = KeyboardPreferences(activity)
        val before = prefs.fullWidthSymbols()
        // Changed somewhere else, so the switch on the page is behind.
        prefs.setFullWidthSymbols(!before)
        turn()
        assertEquals(!before, prefs.fullWidthSymbols())
        assertEquals(!before, activity.findViewById<Switch>(R.id.full_width_switch).isChecked)
    }

    /** In landscape the categories stay on the left, so another page is one tap away. */
    @Test
    @Suppress("DEPRECATION")
    fun landscapeKeepsTheCategoriesBesideThePage() {
        turn()
        tap(R.id.menu_input)
        assertTrue(shown(R.id.page_input))
        val beside = button(activity.findViewById(R.id.page_input), activity.getString(R.string.menu_pen))
        assertNotNull(beside)
        beside!!.performClick()
        settle()
        assertTrue(shown(R.id.page_pen))
        activity.onBackPressed()
        settle()
        assertTrue(shown(R.id.settings_menu))
    }

    @Test
    fun turningThePhoneKeepsTheLicenceThatIsOpen() {
        tap(R.id.menu_system)
        tap(R.id.licences_row)
        tap(R.id.licence_fonts_row)
        turn()
        assertTrue(shown(R.id.page_licence_text))
        assertEquals(
            activity.getString(R.string.licence_text_fonts),
            activity.findViewById<SettingsPageView>(R.id.page_licence_text).title,
        )
        val list = activity.findViewById<ListView>(R.id.licence_text_list)
        val end = System.nanoTime() + 10_000_000_000
        while (list.adapter.count == 0 && System.nanoTime() < end) {
            Thread.sleep(10)
            settle()
        }
        assertTrue("the text never came", list.adapter.count > 0)
        assertTrue((0 until list.adapter.count).any { "SIL OPEN FONT LICENSE" in list.adapter.getItem(it).toString() })
    }
}

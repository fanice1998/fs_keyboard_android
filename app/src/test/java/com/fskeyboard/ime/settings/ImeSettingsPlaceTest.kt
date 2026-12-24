package com.fskeyboard.ime.settings

import android.content.res.Configuration
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
        setUpQuietWorkManager(RuntimeEnvironment.getApplication())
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
        tap(R.id.menu_input)
        val input = activity.findViewById<ScrollView>(R.id.page_input)
        input.scrollTo(0, 400)
        assertEquals(400, input.scrollY)
        tap(R.id.handwriting_gestures_row)
        activity.onBackPressed()
        settle()
        assertEquals(400, input.scrollY)
        activity.onBackPressed()
        settle()
        tap(R.id.menu_input)
        assertEquals(0, input.scrollY)
    }

    @Test
    fun turningThePhoneStaysOnThePage() {
        tap(R.id.menu_input)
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
        assertTrue(isChosen(R.string.theme_tab_keys))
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
        val before = prefs.vibrationEnabled()
        // Changed somewhere else, as the theme editor does, so the switch on the keyboard page is behind.
        prefs.setVibrationEnabled(!before)
        turn()
        assertEquals(!before, prefs.vibrationEnabled())
        assertEquals(!before, activity.findViewById<Switch>(R.id.vibration_switch).isChecked)
    }
}

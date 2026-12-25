package com.fskeyboard.ime.settings

import android.view.View
import android.widget.TextView
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The tests run in the debug build, which GitHub releases can not update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class VersionRowTest {
    @Test
    fun aTestBuildSaysWhereNewVersionsComeFromAndOffersNoCheck() {
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        activity.findViewById<View>(R.id.menu_about).performClick()
        val page = activity.findViewById<View>(R.id.page_about)
        assertEquals(activity.getString(R.string.update_test_build), page.findViewById<TextView>(R.id.update_status).text.toString())
        assertNull(page.findViewById<View>(R.id.update_check))
        assertNull(page.findViewById<View>(R.id.update_install))
    }
}

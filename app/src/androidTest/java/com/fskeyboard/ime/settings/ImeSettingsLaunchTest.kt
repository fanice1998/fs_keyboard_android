package com.fskeyboard.ime.settings

import android.app.Activity
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fskeyboard.ime.CrashLog
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * System keyboard settings starts [ImeSettingsActivity] (method.xml
 * `android:settingsActivity`). Issue 43: the debug build left that screen
 * on every open. One launch has no crash file. The other has a large
 * `filesDir/crash/last-crash.txt`, which `bindCrashLog` reads during onCreate.
 */
@RunWith(AndroidJUnit4::class)
class ImeSettingsLaunchTest {
    @Test
    fun noCrashFileReachesResumed() {
        val crash = CrashLog.file(filesDir())
        crash.delete()
        assertFalse(crash.exists())
        launchAndWalkPages()
    }

    @Test
    fun largeCrashFileReachesResumed() {
        val crash = CrashLog.file(filesDir())
        crash.parentFile?.mkdirs()
        val line = "IllegalStateException: settings-launch-probe\n".encodeToByteArray()
        crash.outputStream().buffered().use { output ->
            var written = 0
            while (written < LARGE_CRASH_BYTES) {
                output.write(line)
                written += line.size
            }
        }
        assertTrue(crash.isFile)
        assertTrue(crash.length() >= LARGE_CRASH_BYTES)
        launchAndWalkPages()
    }

    private fun launchAndWalkPages() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(ImeSettingsActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                show(activity, R.id.menu_keyboard, R.id.page_keyboard)
                show(activity, R.id.menu_appearance, R.id.page_appearance)
                show(activity, R.id.menu_pick, R.id.page_pick)
                show(activity, R.id.menu_pen, R.id.page_pen)
                show(activity, R.id.menu_records, R.id.page_records)
                show(activity, R.id.menu_about, R.id.page_about)
                activity.findViewById<View>(R.id.page_about)
                    .findViewById<View>(R.id.page_back)
                    .performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.settings_menu).visibility)
                assertFalse(activity.isFinishing)
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(1_000)
            instrumentation.waitForIdleSync()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { activity -> assertFalse(activity.isFinishing) }
        }
    }

    private fun show(activity: Activity, menuId: Int, pageId: Int) {
        activity.findViewById<View>(menuId).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(pageId).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.settings_menu).visibility)
        assertFalse(activity.isFinishing)
    }

    private fun filesDir() = InstrumentationRegistry.getInstrumentation().targetContext.filesDir

    private companion object {
        /** Bigger than a normal stack trace. `bindCrashLog` reads the whole file. */
        const val LARGE_CRASH_BYTES = 512 * 1024
    }
}

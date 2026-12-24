package com.fskeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugCrashCaptureTest {
    @Test
    fun onlyDebugBuildsRecordCrashes() {
        val main = readProjectFile("src/main/AndroidManifest.xml")
        val debug = readProjectFile("src/debug/AndroidManifest.xml")
        assertFalse(main.contains("android:name=\".DebugApp\""))
        assertTrue(debug.contains("android:name=\".DebugApp\""))
        val app = readProjectFile("src/debug/java/com/fskeyboard/ime/DebugApp.kt")
        assertTrue(app.contains("CrashLog.install"))
    }

    /** The home screen shows one icon, the settings. The last crash is on a settings page. */
    @Test
    fun debugBuildsAddNoSecondLauncherIcon() {
        val main = readProjectFile("src/main/AndroidManifest.xml")
        val debug = readProjectFile("src/debug/AndroidManifest.xml")
        assertFalse(main.contains("ImeHostActivity"))
        assertTrue(debug.contains("android:name=\".settings.ImeHostActivity\""))
        assertFalse(debug.contains("android.intent.category.LAUNCHER"))
    }
}

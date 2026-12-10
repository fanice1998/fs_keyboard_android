package com.fskeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugCrashCaptureTest {
    @Test
    fun releaseManifestDoesNotShipTheCrashLauncherOrDebugApplication() {
        val main = readProjectFile("src/main/AndroidManifest.xml")
        val debug = readProjectFile("src/debug/AndroidManifest.xml")
        val debugStrings = readProjectFile("src/debug/res/values/strings.xml")
        assertFalse(main.contains("android:name=\".DebugApp\""))
        assertFalse(main.contains("CrashLogActivity"))
        assertFalse(main.contains("ImeHostActivity"))
        assertFalse(main.contains("FsKeyboard 當機紀錄"))
        assertTrue(debug.contains("android:name=\".DebugApp\""))
        assertTrue(debug.contains("android:name=\".crash.CrashLogActivity\""))
        assertTrue(debug.contains("android.intent.action.MAIN"))
        assertTrue(debug.contains("android.intent.category.LAUNCHER"))
        assertTrue(debug.contains("@string/crash_log_launcher"))
        assertTrue(debug.contains("android:name=\".settings.ImeHostActivity\""))
        assertFalse(debug.substringAfter("ImeHostActivity").contains("LAUNCHER"))
        assertTrue(debugStrings.contains(">FsKeyboard 當機紀錄<"))
        val app = readProjectFile("src/debug/java/com/fskeyboard/ime/DebugApp.kt")
        assertTrue(app.contains("CrashLog.install"))
        val screen = readProjectFile("src/debug/java/com/fskeyboard/ime/crash/CrashLogActivity.kt")
        assertTrue(screen.contains("Intent.ACTION_SEND"))
        assertTrue(screen.contains("text/plain"))
        assertTrue(screen.contains("CrashLog.read"))
    }
}

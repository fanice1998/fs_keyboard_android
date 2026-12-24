package com.fskeyboard.ime.feixue

import android.content.pm.PackageManager
import com.fskeyboard.ime.readProjectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** ONNX Runtime must have no way to report to Microsoft. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnnxReportsTest {
    /** The finished manifest, with what every library adds to it. A new version may bring the reporter under another name. */
    @Test
    fun noPartOfOnnxRuntimeStartsWithTheApp() {
        val app = RuntimeEnvironment.getApplication()
        val everything = PackageManager.GET_PROVIDERS or PackageManager.GET_RECEIVERS or
            PackageManager.GET_SERVICES or PackageManager.GET_ACTIVITIES
        val info = app.packageManager.getPackageInfo(app.packageName, everything)
        val names = listOfNotNull(info.providers, info.receivers, info.services, info.activities)
            .flatMap { it.toList() }.map { it.name }
        // The list is the merged one: other libraries' parts are there.
        assertTrue("$names", names.any { it.startsWith("com.google.mlkit") })
        assertEquals(emptyList<String>(), names.filter { "onnx" in it.lowercase() || "telemetry" in it.lowercase() })
    }

    @Test
    fun theSwitchIsTheOneInTheirPrivacyNotes() {
        val set = ArrayList<Pair<String, String>>()
        OnnxReports.turnOff { name, value -> set += name to value }
        assertEquals(listOf("ORT_DISABLE_TELEMETRY" to "1"), set)
    }

    /** Only this path opens models in the app, and the switch has to come before the library loads. */
    @Test
    fun theSwitchComesBeforeTheModels() {
        val open = readProjectFile("src/main/java/com/fskeyboard/ime/feixue/Feixue.kt").substringAfter("private fun open(")
        val off = open.indexOf("OnnxReports.turnOff()")
        assertTrue(off >= 0 && off < open.indexOf("DecoderLoader("))
    }
}

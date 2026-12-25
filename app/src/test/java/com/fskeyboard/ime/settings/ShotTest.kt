package com.fskeyboard.ime.settings

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView

import com.fskeyboard.ime.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotTest {
    private fun idle() { for (i in 0..5) { Thread.sleep(60); Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    private fun save(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }
    private fun lay(v: View, w: Int, h: Int, mode: Int = View.MeasureSpec.EXACTLY) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, mode)); v.layout(0, 0, w, v.measuredHeight)
    }
    private fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } }.orEmpty())
    private fun shot(a: ImeSettingsActivity, name: String, scroll: Int = 0) {
        val root = a.window.decorView; lay(root, 768, 1640); idle()
        root.draw(Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))); Thread.sleep(1500); idle()
        all(root).filterIsInstance<ScrollView>().filter { it.isShown }.maxByOrNull { it.getChildAt(0)?.height ?: 0 }?.scrollTo(0, scroll); idle()
        save(root, name)
    }
    private fun dialog(name: String) {
        idle(); val d: AlertDialog = ShadowAlertDialog.getLatestAlertDialog(); val v = d.window!!.decorView
        lay(v, 700, 1000, View.MeasureSpec.AT_MOST); save(v, name)
    }
    private fun run(tag: String) {
        val a = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
        shot(a, "$tag-menu", 3000)
        a.findViewById<View>(R.id.menu_about).performClick(); shot(a, "$tag-about")
        Shadows.shadowOf(a.application).checkActivities(true)
        a.findViewById<View>(R.id.report_row).performClick(); dialog("$tag-nomail")
        com.fskeyboard.ime.CrashSummary.write(a.filesDir, IllegalStateException("x"), "0.1.380", System.currentTimeMillis())
        a.findViewById<View>(R.id.report_row).performClick(); dialog("$tag-crash")
        Shadows.shadowOf(a.application).checkActivities(false)
        ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick(); idle()
        println("ROW|" + Shadows.shadowOf(a).nextStartedActivity.getStringExtra("android.intent.extra.TEXT")!!.replace("\n", "\nROW|"))
        val b = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()
        b.findViewById<View>(R.id.menu_records).performClick(); b.findViewById<View>(R.id.privacy_row).performClick(); shot(b, "$tag-privacy", 2500); shot(b, "$tag-privacyend", 99999)
    }
    @Test fun day() = run("day")
    @Test @Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-night-xhdpi") fun night() = run("night")
    @Test @Config(sdk = [34], qualifiers = "en-w384dp-h820dp-xhdpi") fun english() = run("en")
}

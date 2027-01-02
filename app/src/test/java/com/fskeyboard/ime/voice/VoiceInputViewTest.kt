package com.fskeyboard.ime.voice

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What can be pressed in each state, on a phone held upright and on its side, also with large text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceInputViewTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val said = ArrayList<String>()
    private val view = VoiceInputView(activity).apply {
        onBack = { said += "back" }
        onGet = { said += "get" }
        onEngine = { said += it.id }
        downloadMegabytes = 39
    }

    private fun lay(widthDp: Int, heightDp: Int) {
        val density = activity.resources.displayMetrics.density
        fun exactly(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
        view.measure(exactly(widthDp), exactly(heightDp))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun shown(of: View = view): List<View> {
        if (of.visibility != View.VISIBLE) return emptyList()
        return listOf(of) + ((of as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { shown(group.getChildAt(it)) } }.orEmpty())
    }

    private fun named(text: Int, vararg args: Any) = activity.getString(text, *args).let { name ->
        shown().filter { it.contentDescription == name || (it as? android.widget.TextView)?.text == name }
    }

    @Test
    fun whileTheModelIsMissingItCanBeDownloadedAndThePhoneIsOneTapAway() {
        view.engine = VoiceEngine.OWN
        view.model = VoiceModelState.Missing
        lay(360, 228)
        named(R.string.voice_get, 39).single().performClick()
        named(R.string.voice_engine_phone).single().performClick()
        named(R.string.voice_keyboard).single().performClick()
        // The half that is on already does nothing.
        named(R.string.voice_engine_own).single().performClick()
        assertEquals(listOf("get", "phone", "back"), said)
        view.model = VoiceModelState.Failed
        assertEquals(1, named(R.string.voice_get_again).size)
        view.model = VoiceModelState.Coming(40)
        lay(360, 228)
        assertEquals(0, named(R.string.voice_get_again).size)
        assertEquals(1, named(R.string.voice_engine_phone).size)
        assertEquals(1, named(R.string.voice_keyboard).size)
    }

    @Test
    fun nothingToPressLiesOnSomethingElse() {
        val states = listOf<VoiceModelState?>(null, VoiceModelState.Missing, VoiceModelState.Coming(5), VoiceModelState.Failed)
        for (font in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(font)
            for ((width, height) in listOf(360 to 228, 320 to 190, 780 to 170, 780 to 138)) {
                for (listening in listOf(false, true)) for (state in states) {
                    view.engine = VoiceEngine.OWN
                    view.listening = listening
                    view.model = state
                    lay(width, height)
                    val boxes = shown().filter { it.isClickable && it !== view && it.contentDescription != null || it is android.widget.TextView }
                        .map { part -> android.graphics.Rect(0, 0, part.width, part.height).also { view.offsetDescendantRectToMyCoords(part, it) } }
                    assertTrue(boxes.size >= 3)
                    for ((index, one) in boxes.withIndex()) {
                        assertTrue("$one $width x $height", one.left >= 0 && one.top >= 0 && one.right <= view.width && one.bottom <= view.height)
                        for (other in boxes.drop(index + 1)) assertTrue("$one $other $width x $height font $font", !android.graphics.Rect.intersects(one, other))
                    }
                }
            }
        }
    }

    private fun drawn(): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    @Test
    fun theWordsShowOnEveryScreenAndWithLargeText() {
        view.engine = VoiceEngine.OWN
        view.listening = true
        for (font in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(font)
            for ((width, height) in listOf(360 to 228, 320 to 190, 780 to 170, 780 to 138)) {
                view.message = activity.getString(R.string.voice_speak)
                view.partial = ""
                lay(width, height)
                val before = drawn()
                // Only the end of a long text fits, and that is what has to be seen.
                view.partial = "今天下午三點的會議改到四點半，".repeat(6) + "一"
                val one = drawn()
                view.partial = "今天下午三點的會議改到四點半，".repeat(6) + "鑫"
                val other = drawn()
                assertFalse("$width x $height font $font", before.sameAs(one))
                assertFalse("the end, $width x $height font $font", one.sameAs(other))
            }
        }
    }

    @Test
    fun withOneEngineThereIsNoSwitch() {
        lay(360, 228)
        assertEquals(0, named(R.string.voice_engine_phone).size)
    }
}

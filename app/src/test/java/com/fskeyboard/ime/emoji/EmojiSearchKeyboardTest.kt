package com.fskeyboard.ime.emoji

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.fskeyboard.ime.FsKeyboardService
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.candidate.CenterCandidateView
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** The emoji search in the whole keyboard, with a real text field to type into. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmojiSearchKeyboardTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val field = EditText(activity)
    private val controller = Robolectric.buildService(FsKeyboardService::class.java)
    private val service = controller.get()
    private val root: View

    init {
        val info = EditorInfo().apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
        controller.create()
        ReflectionHelpers.setField(service, "mInputConnection", field.onCreateInputConnection(EditorInfo()))
        ReflectionHelpers.setField(service, "mInputEditorInfo", info)
        root = service.onCreateInputView()
        val screen = FrameLayout(activity)
        screen.addView(field)
        screen.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(screen)
        idle()
    }

    @After
    fun end() {
        controller.destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(400) {
            idle()
            if (done()) return
            Thread.sleep(25)
        }
        throw AssertionError("never happened: $what")
    }

    private fun views(view: View = root): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private inline fun <reified T : View> the(): T = views().filterIsInstance<T>().first()

    private val keys get() = the<KeyboardView>()
    private val panel get() = the<EmojiKeyboardView>()
    private val row get() = the<EmojiRowView>()
    private val bar get() = the<CandidateBarView>()

    private fun key(action: KeyAction) {
        keys.onKey(action)
        idle()
    }

    private fun type(text: String) = text.forEach { key(KeyAction.Character(it)) }

    private fun cells(): List<TextView> =
        views(row).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }

    private fun press(name: String) {
        views(panel).first { it.contentDescription == name }.performClick()
        idle()
    }

    private fun openSearch(base: KeyboardMode = KeyboardMode.LATIN) {
        if (base == KeyboardMode.LATIN) key(KeyAction.NextKeyboard)
        key(KeyAction.SetMode(KeyboardMode.EMOJI))
        press(service.getString(R.string.emoji_search))
    }

    private fun waitForWords() = waitFor("the emoji words are read") {
        ReflectionHelpers.getField<Any?>(ReflectionHelpers.getField(service, "emojiFinder"), "words") != null
    }

    @Test
    fun anEnglishWordFindsEmojiAndOnlyTheEmojiReachesTheField() {
        openSearch()
        waitForWords()
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, keys.visibility)
        type("hap")
        assertEquals("", field.text.toString())
        assertEquals(View.VISIBLE, row.visibility)
        val found = cells().map { it.text.toString() }
        assertTrue("$found", "😀" in found)

        cells().first().performClick()
        cells().first().performClick()
        idle()
        assertEquals(found.first().repeat(2), field.text.toString())
        assertEquals("the emoji stay under the finger", found, cells().map { it.text.toString() })

        key(KeyAction.Enter)
        assertEquals(found.first().repeat(3), field.text.toString())
        // Delete takes what is searched for, never what was typed before.
        repeat(5) { key(KeyAction.Backspace) }
        assertEquals(found.first().repeat(3), field.text.toString())
    }

    @Test
    fun theKeysStayWhereTheyAre() {
        openSearch(KeyboardMode.ZHUYIN)
        waitForWords()
        val top = { (keys.parent as View).top }
        val height = root.height
        val before = top()
        assertEquals(View.VISIBLE, row.visibility)
        key(KeyAction.Bopomofo("ㄕ", 'g'))
        assertEquals("the words to pick take the row", View.GONE, row.visibility)
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals(before, top())
        assertEquals(height, root.height)
        key(KeyAction.Backspace)
        key(KeyAction.NextKeyboard)
        type("zzzz")
        assertEquals(View.GONE, row.visibility)
        val said = views(bar).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() }
        assertTrue("$said", service.getString(R.string.emoji_search_nothing) in said)
        assertEquals(before, top())
        assertEquals("", field.text.toString())
    }

    @Test
    fun theWayBackLeadsToTheSamePage() {
        key(KeyAction.SetMode(KeyboardMode.EMOJI))
        val name = EmojiCatalog.load(activity)[3].label
        press(name)
        press(service.getString(R.string.emoji_search))
        assertTrue(keys.emojiSearch)
        key(KeyAction.SetMode(KeyboardMode.EMOJI))
        assertFalse(keys.emojiSearch)
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, keys.visibility)
        assertEquals(View.GONE, row.visibility)
        assertTrue(views(panel).first { it.contentDescription == name }.isSelected)
    }

    @Test
    fun closingTheKeyboardEndsTheSearch() {
        openSearch()
        type("hap")
        service.onFinishInputView(false)
        idle()
        assertFalse(keys.emojiSearch)
        press(service.getString(R.string.emoji_search))
        waitForWords()
        // Nothing of the last search is left. What is offered first is what was used, or the first page.
        val offered = cells().map { it.text.toString() }
        assertEquals(EmojiCatalog.load(activity).first().items.take(offered.size), offered)
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rTW-w780dp-h360dp-land-xhdpi")
    fun inLandscapeTheEmojiAreInTheMiddle() {
        openSearch()
        waitForWords()
        type("hap")
        val center = the<CenterCandidateView>()
        assertEquals(View.VISIBLE, center.visibility)
        assertEquals(View.GONE, row.visibility)
        val chip = center.visibleChips.first()
        chip.performClick()
        idle()
        assertEquals(chip.text.toString(), field.text.toString())
    }

    private fun save(name: String) {
        idle()
        val bubble = shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).latestPopupWindow
        val up = 80
        val b = android.graphics.Bitmap.createBitmap(root.width, root.height + up, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawColor(-1)
        c.save(); c.translate(0f, up.toFloat()); root.draw(c); c.restore()
        if (bubble != null && bubble.isShowing) {
            val v = bubble.contentView
            v.measure(View.MeasureSpec.makeMeasureSpec(bubble.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(bubble.height, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, bubble.width, bubble.height)
            c.save(); c.translate(16f, (up - bubble.height).toFloat()); v.draw(c); c.restore()
        }
        println("SIZE $name ${root.width}x${root.height} bubble=${bubble?.isShowing}")
        val bytes = java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        java.util.Base64.getEncoder().encodeToString(bytes).chunked(6000).forEachIndexed { i, part -> println("SHOT|$name|$i|$part|") }
    }

    private fun shots(kind: String) {
        key(KeyAction.SetMode(KeyboardMode.EMOJI))
        save("$kind-0-panel")
        press(service.getString(R.string.emoji_search)); waitForWords()
        save("$kind-1-empty")
        fun now() = ReflectionHelpers.getField<com.fskeyboard.ime.candidate.ImeUiState>(service, "pending").candidates.candidates
        runCatching {
            waitFor("candidates") {
                key(KeyAction.Bopomofo("ㄕ", 'g')); key(KeyAction.Bopomofo("ㄨ", 'j'))
                val any = now().any { it.text == "樹" }
                if (!any) { repeat(4) { key(KeyAction.Backspace) }; Thread.sleep(100) }
                any
            }
        }.onFailure { println("NOWORDS $it") }
        save("$kind-2-compose")
        now().firstOrNull { it.text == "樹" }?.let { bar.onCandidate(it) }
        save("$kind-3-picked")
        repeat(6) { key(KeyAction.Backspace) }
        key(KeyAction.NextKeyboard)
        type("hap")
        save("$kind-4-hap")
        type("zzz")
        save("$kind-5-nothing")
    }

    @Test fun shotsDay() = shots("day")

    @Test @Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-night-xhdpi") fun shotsNight() = shots("night")

    @Test @Config(sdk = [34], qualifiers = "zh-rTW-w780dp-h360dp-land-xhdpi") fun shotsLand() = shots("land")
}

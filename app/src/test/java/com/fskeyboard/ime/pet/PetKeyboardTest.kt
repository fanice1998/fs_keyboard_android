package com.fskeyboard.ime.pet

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.fskeyboard.ime.FsKeyboardService
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.concurrent.Executor

/** A pet on the space key of the whole keyboard, with a real text field to type into. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PetKeyboardTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val field = EditText(activity)
    private val fish = PlainPet("fish")
    private val keeper = PetKeeper(activity)
    private val thread = PetPicture.thread
    private lateinit var running: ServiceController<FsKeyboardService>
    private lateinit var service: FsKeyboardService
    private lateinit var root: View

    @Before
    fun setUp() {
        Pets.forTests = listOf(fish)
        PetPicture.thread = Executor { it.run() }
    }

    @After
    fun tearDown() {
        if (::running.isInitialized) running.destroy()
        Pets.forTests = null
        PetPicture.thread = thread
    }

    private fun open(pet: KeyboardPet? = fish, input: Int = InputType.TYPE_CLASS_TEXT, options: Int = 0) {
        keeper.choose(pet)
        running = Robolectric.buildService(FsKeyboardService::class.java)
        service = running.get()
        val info = EditorInfo().apply { inputType = input; imeOptions = options }
        running.create()
        ReflectionHelpers.setField(service, "mInputConnection", field.onCreateInputConnection(EditorInfo()))
        ReflectionHelpers.setField(service, "mInputEditorInfo", info)
        root = service.onCreateInputView()
        val screen = FrameLayout(activity)
        screen.addView(field)
        screen.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(screen)
        idle(100)
    }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun views(view: View = root): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private val keys get() = views().filterIsInstance<KeyboardView>().first()
    private val pet get() = views().filterIsInstance<PetView>().single()

    private fun key(action: KeyAction) {
        keys.onKey(action)
        idle()
    }

    private fun english() = key(KeyAction.NextKeyboard)
    private fun type(text: String) = text.forEach { key(if (it == ' ') KeyAction.Space else KeyAction.Character(it)) }

    private fun picture(view: View = root): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun Bitmap.has(color: Int): Boolean {
        val all = IntArray(width * height)
        getPixels(all, 0, width, 0, 0, width, height)
        return color in all
    }

    @Test
    fun whatIsTypedIsCountedOnce() {
        open()
        english()
        type("hello ")
        idle(2_000)
        assertEquals("hello ", field.text.toString())
        type("go")
        key(KeyAction.Enter)
        idle(2_000)
        service.onFinishInputView(true)
        assertEquals(7, PetKeeper(activity).count(fish))
    }

    @Test
    fun aPasswordIsNotCountedAndNotWatched() {
        open(input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        service.onStartInputView(service.currentInputEditorInfo, false)
        idle(6_000)
        english()
        val before = picture(pet)
        type("secret ")
        tap(0.9f, 0.1f)
        idle(200)
        assertTrue("the pet does not stir", before.sameAs(picture(pet)))
        service.onFinishInputView(true)
        assertEquals(0, PetKeeper(activity).count(fish))
    }

    @Test
    fun aFieldThatAsksNotToLearnIsNotCounted() {
        open(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        english()
        type("hello ")
        service.onFinishInputView(true)
        assertEquals(0, PetKeeper(activity).count(fish))
    }

    @Test
    fun itLivesOnTheSpaceKey() {
        open()
        val shown = picture()
        assertTrue(shown.has(PlainPet.PET))
        assertTrue(shown.has(PlainPet.HOME))
        // Its home is where the space key is, and nowhere else.
        val home = pet
        assertTrue(home.width < root.width / 2 + 40)
        assertTrue(home.height < 80 * 2)
    }

    @Test
    fun theSpaceKeyStillWorksUnderIt() {
        open()
        english()
        field.setText("")
        tap(pet.left + pet.width / 2f, pet.top + pet.height * 0.6f, inPixels = true)
        idle(100)
        assertEquals(" ", field.text.toString())
    }

    @Test
    fun itSleepsAfterAWhileAndThenNothingIsDrawn() {
        open()
        tap(0.5f, 0.1f)
        idle(500)
        fish.shown.clear()
        idle(500)
        assertTrue("it moves while someone types", fish.shown.size > 10)
        idle(8_000)
        assertTrue(fish.shown.last().second.eyesShut)
        fish.shown.clear()
        idle(60_000)
        assertEquals(0, fish.shown.size)
    }

    @Test
    fun itGrowsWhileTyping() {
        keeper.feed(fish, 48)
        keeper.save()
        open()
        assertEquals(0, fish.shown.last().first)
        english()
        type("hi ")
        idle(3_000)
        assertEquals(1, fish.shown.last().first)
    }

    @Test
    fun aPanelLiesOverIt() {
        open()
        key(KeyAction.SetMode(KeyboardMode.EMOJI))
        idle(50)
        assertNotEquals(View.VISIBLE, pet.visibility)
        assertFalse(picture().has(PlainPet.HOME))
        key(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        idle(50)
        assertEquals(View.VISIBLE, pet.visibility)
        assertTrue(picture().has(PlainPet.HOME))
    }

    @Test
    fun withoutAPetTheSpaceKeyIsAsBefore() {
        open(pet = null)
        assertFalse(picture().has(PlainPet.HOME))
        assertNotEquals(View.VISIBLE, pet.visibility)
        english()
        type("hello ")
        assertEquals("hello ", field.text.toString())
        assertTrue(fish.shown.isEmpty())
    }

    @Test
    fun aBuildWithoutPetsHasNoViewForOne() {
        Pets.forTests = emptyList()
        open(pet = null)
        assertTrue(views().none { it is PetView })
    }

    /** A tap at a share of the keys' width and height, or at a place in pixels. */
    private fun tap(x: Float, y: Float, inPixels: Boolean = false) {
        val stage = keys.parent as View
        val px = if (inPixels) x else x * stage.width
        val py = if (inPixels) y else y * stage.height
        val at = SystemClock.uptimeMillis()
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to at, MotionEvent.ACTION_UP to at + 40)) {
            MotionEvent.obtain(at, time, action, px, py, 0).let {
                stage.dispatchTouchEvent(it)
                it.recycle()
            }
        }
    }
}

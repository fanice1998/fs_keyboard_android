package com.fskeyboard.ime.shop

import android.app.Activity
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.fskeyboard.ime.FsKeyboardService
import com.fskeyboard.ime.pet.PetKeeper
import com.fskeyboard.ime.pet.PetPicture
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.pet.PlainPet
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import java.util.concurrent.Executor

/** The keyboard is usually still in memory when the trial ends, with its views made days ago. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrialOnKeyboardTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val field = EditText(activity)
    private val thread = PetPicture.thread
    private val shelf = FakeShelf(pet = "fish")
    private lateinit var running: ServiceController<FsKeyboardService>
    private val service get() = running.get()
    private lateinit var root: View

    @Before
    fun setUp() {
        Pets.forTests = listOf(PlainPet("fish"))
        PetPicture.thread = Executor { it.run() }
    }

    @After
    fun tearDown() {
        running.destroy()
        Pets.forTests = null
        PetPicture.thread = thread
        shelf.close()
    }

    /** The theme the keyboard draws, which can be another than the saved one. */
    private val drawn get() = ReflectionHelpers.getField<ThemeSpec>(service, "themeSpec").scene

    private fun openKeyboard(restarting: Boolean = false) {
        service.onStartInputView(service.currentInputEditorInfo, restarting)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theTrialEndsTheNextTimeTheKeyboardOpensAndNotBefore() {
        val prefs = KeyboardPreferences(activity)
        val mine = BuiltinTheme.MATCHA.spec()
        prefs.setThemeSpec(mine, flush = true)
        running = Robolectric.buildService(FsKeyboardService::class.java).create()
        ReflectionHelpers.setField(service, "mInputConnection", field.onCreateInputConnection(EditorInfo()))
        ReflectionHelpers.setField(service, "mInputEditorInfo", EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        root = service.onCreateInputView()
        activity.setContentView(root)
        Paid.startTrial {}
        Paid.wear(activity, "sea")
        Paid.wear(activity, "fish")
        openKeyboard()
        assertEquals("sea", drawn)

        shelf.time.pass(FakeShelf.THREE_DAYS)
        // An app that starts the field again after every word.
        openKeyboard(restarting = true)
        assertEquals("sea", prefs.themeSpec().scene)
        assertEquals("fish", PetKeeper(activity).chosenId)
        assertEquals("sea", drawn)

        service.onFinishInputView(true)
        openKeyboard()
        assertEquals(mine, prefs.themeSpec())
        assertNull(PetKeeper(activity).chosenId)
        assertNull(drawn)
    }
}

package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.otp.MailOtp
import com.fskeyboard.ime.otp.MailOtpBox
import com.fskeyboard.ime.selection.DelayedJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class ClipboardCandidateTest {
    @Test
    fun aLongClipboardBecomesOneShortLineAndKeepsThePaste() {
        val raw = "你好\n世界\t" + "字".repeat(40)
        val offer = clipOffer(raw)
        assertEquals(raw, offer!!.text)
        assertFalse(offer.label.contains('\n'))
        assertFalse(offer.label.contains('\t'))
        assertTrue(offer.label.endsWith("…"))
        assertEquals(CLIP_LABEL_LIMIT + 1, offer.label.codePointCount(0, offer.label.length))
        assertEquals("a b", clipOffer("  a\n\nb\t ")!!.label)
        assertEquals("  a\n\nb\t ", clipOffer("  a\n\nb\t ")!!.text)
        assertNull(clipOffer(" \n\t"))
        val emoji = "a".repeat(CLIP_LABEL_LIMIT) + "\uD83D\uDE00"
        assertEquals("a".repeat(CLIP_LABEL_LIMIT) + "…", clipLabel(emoji))
    }

    @Test
    fun textWinsOverAnImageAndHtmlFallsBackToCoercedText() {
        val both = clipOffer("hi", imageUri = "content://x", imageMime = "image/png")
        assertEquals("hi", both!!.text)
        assertNull(both.imageUri)
        val image = clipOffer(
            text = " \n",
            imageUri = "content://clipboard/picture",
            imageMime = "image/png",
            coerced = "content://clipboard/picture",
        )
        assertEquals("", image!!.label)
        assertNull(image.text)
        assertEquals("content://clipboard/picture", image.imageUri)
        assertEquals("from html", clipOffer(text = null, coerced = "from html")!!.text)
    }

    @Test
    fun anImageIsAcceptedOnlyWhenTheFieldListsThatType() {
        assertFalse(mimeAccepted(null, "image/png"))
        assertFalse(mimeAccepted(emptyArray(), "image/png"))
        assertFalse(mimeAccepted(arrayOf("text/plain"), "image/png"))
        assertTrue(mimeAccepted(arrayOf("image/*"), "image/png"))
        assertFalse(mimeAccepted(arrayOf("image/png"), "image/jpeg"))
        assertTrue(mimeAccepted(arrayOf("image/png"), "image/png"))
        assertTrue(mimeAccepted(arrayOf("*/*"), "image/jpeg"))
    }

    @Test
    fun openingShowsTheShortLabelAndATapPastesTheWholeClip() {
        val raw = "第一行\n第二行" + "文".repeat(30)
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            handler = handler,
            states = states,
            clipboard = { clipOffer(raw) },
        )

        controller.onStartInput(restarting = false)

        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.CLIPBOARD, chip.source)
        assertEquals(clipLabel(raw), chip.text)
        assertTrue(chip.text.endsWith("…"))
        assertTrue(chip.text.length < raw.length)

        controller.onCandidate(chip)

        assertEquals(raw, handler.committed.single())
        assertEquals(CandidateSource.CLIPBOARD, states.last().candidates.candidates.single().source)
    }

    @Test
    fun typingHidesTheClipboardUntilTheKeyboardOpensAgain() {
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            handler = handler,
            states = states,
            clipboard = { clipOffer("複製的句子") },
        )

        controller.onStartInput(restarting = false)
        assertEquals("複製的句子", states.last().candidates.candidates.single().text)

        controller.onKey(KeyAction.Shift)
        controller.onKey(KeyAction.Backspace)
        assertEquals(CandidateSource.CLIPBOARD, states.last().candidates.candidates.single().source)

        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertTrue(states.last().candidates.candidates.isEmpty())
        assertEquals(KeyboardMode.SYMBOLS, states.last().mode)

        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertEquals(CandidateSource.CLIPBOARD, states.last().candidates.candidates.single().source)

        controller.onKey(KeyAction.Punctuation("。"))
        assertTrue(states.last().candidates.candidates.none { it.source == CandidateSource.CLIPBOARD })
        assertEquals("。", handler.committed.last())

        controller.onKey(KeyAction.Backspace)
        assertTrue(states.last().candidates.candidates.none { it.source == CandidateSource.CLIPBOARD })

        controller.onStartInput(restarting = true)
        assertEquals(CandidateSource.CLIPBOARD, states.last().candidates.candidates.single().source)
    }

    @Test
    fun aNumberFieldShowsOnlyTheOtpChip() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER } },
            clipboard = { clipOffer("驗證碼 123456", copiedAt = System.currentTimeMillis()) },
        )

        controller.onStartInput(restarting = false)

        assertEquals(KeyboardMode.NUMBER, states.last().mode)
        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.OTP, chip.source)
        assertEquals("驗證碼 123456", chip.text)
    }

    @Test
    fun anOldClipHasNoOtpChipEvenWhenTheFieldOpensAgain() {
        val states = mutableListOf<ImeUiState>()
        val sixMinutesAgo = System.currentTimeMillis() - 6 * 60 * 1000L
        val controller = controller(
            states = states,
            clipboard = { clipOffer("驗證碼 123456", copiedAt = sixMinutesAgo) },
        )

        controller.onStartInput(restarting = false)
        assertTrue(states.last().candidates.candidates.none { it.source == CandidateSource.OTP })

        controller.onStartInput(restarting = false)
        assertTrue(states.last().candidates.candidates.none { it.source == CandidateSource.OTP })
    }

    @Test
    fun theOtpChipSurvivesTypingAndIsUsedOnce() {
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        // One clip, one copy time: the system reports the same timestamp on every read.
        val copiedAt = System.currentTimeMillis()
        val controller = controller(
            handler = handler,
            states = states,
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER } },
            clipboard = { clipOffer("驗證碼 123456", copiedAt = copiedAt) },
        )

        controller.onStartInput(restarting = false)
        controller.onKey(KeyAction.Character('1'))
        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.OTP, chip.source)

        controller.onCandidate(chip)
        assertEquals(listOf("1", "123456"), handler.committed)
        assertTrue(states.last().candidates.candidates.isEmpty())

        controller.onStartInput(restarting = false)
        assertTrue(states.last().candidates.candidates.isEmpty())
    }

    @Test
    fun inlineSuggestionsHideTheOtpChipUntilTheyAreGone() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER } },
            clipboard = { clipOffer("驗證碼 123456", copiedAt = System.currentTimeMillis()) },
        )
        controller.onStartInput(restarting = false)
        assertEquals(CandidateSource.OTP, states.last().candidates.candidates.single().source)

        controller.inlineSuggestionCount = 2
        assertTrue(states.last().candidates.candidates.isEmpty())

        controller.inlineSuggestionCount = 0
        assertEquals(CandidateSource.OTP, states.last().candidates.candidates.single().source)
    }

    @Test
    fun aLabeledOtpTextFieldShowsOnlyTheOtpChipForALooseCode() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            editorInfo = {
                EditorInfo().apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    hintText = "請輸入驗證碼"
                }
            },
            clipboard = { clipOffer("您的代碼 482913，請勿告訴他人", copiedAt = System.currentTimeMillis()) },
        )

        controller.onStartInput(restarting = false)

        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.OTP, chip.source)
        assertEquals("驗證碼 482913", chip.text)
    }

    @Test
    fun anUnlabeledNumberFieldIgnoresABareYearButTakesAKeywordCode() {
        val info = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER } }
        val now = System.currentTimeMillis()
        val bare = mutableListOf<ImeUiState>()
        controller(states = bare, editorInfo = info, clipboard = { clipOffer("2024", copiedAt = now) })
            .onStartInput(restarting = false)
        assertTrue(bare.last().candidates.candidates.none { it.source == CandidateSource.OTP })

        val keyword = mutableListOf<ImeUiState>()
        controller(states = keyword, editorInfo = info, clipboard = { clipOffer("驗證碼 482913", copiedAt = now) })
            .onStartInput(restarting = false)
        assertEquals(CandidateSource.OTP, keyword.last().candidates.candidates.single().source)
    }

    @Test
    fun anUnlabeledNumberFieldTakesABareSixDigitCodeWhileItIsFresh() {
        fun chips(clip: ClipOffer?, type: Int = InputType.TYPE_CLASS_NUMBER): List<String> {
            val states = mutableListOf<ImeUiState>()
            controller(
                states = states,
                editorInfo = { EditorInfo().apply { inputType = type } },
                clipboard = { clip },
            ).onStartInput(restarting = false)
            return states.last().candidates.candidates.map { "${it.source} ${it.text}" }
        }
        val now = System.currentTimeMillis()
        assertEquals(listOf("OTP 驗證碼 482913"), chips(clipOffer("482913", copiedAt = now)))
        assertEquals(
            listOf("OTP 驗證碼 482913"),
            chips(clipOffer("482913", copiedAt = now), InputType.TYPE_CLASS_PHONE),
        )
        assertEquals(emptyList<String>(), chips(clipOffer("482913", copiedAt = now - 6 * 60 * 1000L)))
        assertEquals(emptyList<String>(), chips(clipOffer("4829", copiedAt = now)))
        assertEquals(
            listOf("OTP 驗證碼 4829"),
            chips(clipOffer("4829", copiedAt = now)!!.copy(sensitive = true)),
        )
    }

    @Test
    fun aCodeWithLettersFillsALabeledTextFieldButNotANumberField() {
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        var type = InputType.TYPE_CLASS_TEXT
        val controller = controller(
            handler = handler,
            states = states,
            editorInfo = {
                EditorInfo().apply {
                    inputType = type
                    hintText = "驗證碼"
                }
            },
            clipboard = { clipOffer("7K3QX9", copiedAt = System.currentTimeMillis()) },
        )
        controller.onStartInput(restarting = false)
        val chip = states.last().candidates.candidates.single()
        assertEquals("驗證碼 7K3QX9", chip.text)

        type = InputType.TYPE_CLASS_NUMBER
        controller.onStartInput(restarting = false)
        assertTrue(states.last().candidates.candidates.isEmpty())

        type = InputType.TYPE_CLASS_TEXT
        controller.onStartInput(restarting = false)
        controller.onCandidate(states.last().candidates.candidates.single())
        assertEquals(listOf("7K3QX9"), handler.committed)
    }

    @Test
    fun aMailCodeShowsWhereAFieldCanTakeItAndIsUsedOnce() {
        val now = System.currentTimeMillis()
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        var field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val box = MailOtpBox()
        val controller = controller(
            handler = handler,
            states = states,
            editorInfo = { field },
            clipboard = { clipOffer("複製的句子", copiedAt = now) },
        )
        controller.mailCodes = box
        box.onChange = { controller.refreshOtp() }
        fun chips() = states.last().candidates.candidates.map { "${it.source} ${it.text}" }

        controller.onStartInput(restarting = false)
        assertEquals(emptyList<String>(), chips())
        // The mail comes while the keyboard is open.
        box.put("a", MailOtp.find("您的驗證碼是 4829", now)!!)
        assertEquals(listOf("OTP 驗證碼 4829"), chips())

        field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        controller.onStartInput(restarting = false)
        assertEquals(listOf("OTP 驗證碼 4829"), chips())
        field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        controller.onStartInput(restarting = false)
        assertEquals(listOf("CLIPBOARD 複製的句子"), chips())

        field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER }
        controller.onStartInput(restarting = false)
        controller.onCandidate(states.last().candidates.candidates.single())
        assertEquals(listOf("4829"), handler.committed)
        assertEquals(emptyList<String>(), chips())
        controller.onStartInput(restarting = false)
        assertEquals(emptyList<String>(), chips())
    }

    @Test
    fun theLaterOfAMailCodeAndACopiedCodeIsOffered() {
        val now = System.currentTimeMillis()
        val states = mutableListOf<ImeUiState>()
        val box = MailOtpBox()
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER } },
            clipboard = { clipOffer("482913", copiedAt = now - 10_000L) },
        )
        controller.mailCodes = box
        box.put("a", MailOtp.find("驗證碼 111111", now - 20_000L)!!)
        controller.onStartInput(restarting = false)
        assertEquals("驗證碼 482913", states.last().candidates.candidates.single().text)
        box.put("b", MailOtp.find("驗證碼 222222", now - 5_000L)!!)
        controller.onStartInput(restarting = false)
        assertEquals("驗證碼 222222", states.last().candidates.candidates.single().text)
        // A number field cannot take letters.
        box.put("c", MailOtp.find("驗證碼 7K3QX9", now)!!)
        controller.onStartInput(restarting = false)
        assertEquals("驗證碼 482913", states.last().candidates.candidates.single().text)
    }

    @Test
    fun aPlainTextFieldNeverShowsTheOtpChip() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT } },
            clipboard = { clipOffer("驗證碼 482913", copiedAt = System.currentTimeMillis()) },
        )

        controller.onStartInput(restarting = false)

        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.CLIPBOARD, chip.source)
    }

    @Test
    fun inlineSuggestionsReplaceTheOtpChipInAnOtpField() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { hintText = "OTP" } },
            clipboard = { clipOffer("驗證碼 482913", copiedAt = System.currentTimeMillis()) },
        )
        controller.onStartInput(restarting = false)
        assertEquals(CandidateSource.OTP, states.last().candidates.candidates.single().source)

        controller.inlineSuggestionCount = 1
        assertTrue(states.last().candidates.candidates.isEmpty())

        controller.inlineSuggestionCount = 0
        assertEquals(CandidateSource.OTP, states.last().candidates.candidates.single().source)
    }

    @Test
    fun anImageClipShowsAPictureChipAndDoesNotInsertText() {
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            handler = handler,
            states = states,
            clipboard = {
                clipOffer(text = null, imageUri = "content://clipboard/picture", imageMime = "image/png")
            },
        )

        controller.onStartInput(restarting = false)
        val chip = states.last().candidates.candidates.single()
        assertEquals("圖片", chip.text)
        assertEquals(CandidateSource.CLIPBOARD, chip.source)

        controller.onCandidate(chip)

        assertTrue(handler.committed.isEmpty())
        assertEquals("圖片", states.last().candidates.candidates.single().text)
    }

    @Test
    fun clearingTheClipboardRemovesTheChip() {
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            clipboard = { clipOffer("複製的句子") },
        )

        controller.onStartInput(restarting = false)
        assertEquals(CandidateSource.CLIPBOARD, states.last().candidates.candidates.single().source)

        controller.dismissClipboard()

        assertTrue(states.last().candidates.candidates.isEmpty())
        assertFalse(clearSystemClipboard(object : ContextWrapper(null) {}))
        assertFalse(primaryClipHasContent(null, hasUri = false))
        assertFalse(primaryClipHasContent("  \n", hasUri = false))
        assertTrue(primaryClipHasContent("還在", hasUri = false))
        assertTrue(primaryClipHasContent(null, hasUri = true))
    }

    /** A clock and one waiting job, moved by hand. */
    private class HandClock(var time: Long = 1_000_000L) {
        private var job: Runnable? = null
        private var due = 0L
        val waiting get() = job != null
        val timer = DelayedJob(
            postDelayed = { runnable, ms ->
                job = runnable
                due = time + ms
            },
            removeCallbacks = { job = null },
        )

        fun pass(ms: Long) {
            time += ms
            val ready = job?.takeIf { time >= due } ?: return
            job = null
            ready.run()
        }
    }

    private fun shown(states: List<ImeUiState>): List<String> = states.last().candidates.candidates.map { it.text }

    @Test
    fun theChipGoesAwayWhenItsTimeIsUpAndDoesNotComeBack() {
        val clock = HandClock()
        val states = mutableListOf<ImeUiState>()
        val copiedAt = clock.time - 20_000L
        val controller = controller(states = states, clock = clock, limit = { 60_000L }, clipboard = { clipOffer("地址", copiedAt = copiedAt) })

        controller.onStartInput(restarting = false)
        assertEquals(listOf("地址"), shown(states))
        clock.pass(39_999L)
        assertEquals(listOf("地址"), shown(states))
        clock.pass(1L)
        assertTrue(shown(states).isEmpty())

        for (restarting in listOf(false, true)) {
            controller.onStartInput(restarting)
            assertTrue(shown(states).isEmpty())
        }
        assertFalse(clock.waiting)
    }

    @Test
    fun aPastedClipIsNotOfferedInTheNextFieldButANewCopyIs() {
        val clock = HandClock()
        val states = mutableListOf<ImeUiState>()
        val handler = RecordingConnection()
        var copiedAt = clock.time
        val controller = controller(handler, states = states, clock = clock, limit = { 60_000L }, clipboard = { clipOffer("地址", copiedAt = copiedAt) })

        controller.onStartInput(restarting = false)
        controller.onCandidate(states.last().candidates.candidates.single())
        assertEquals(listOf("地址"), shown(states))
        // Some apps start the field again after each commit. It is still the same field.
        controller.onStartInput(restarting = true)
        controller.onCandidate(states.last().candidates.candidates.single())
        assertEquals(listOf("地址", "地址"), handler.committed)

        controller.onStartInput(restarting = false)
        assertTrue(shown(states).isEmpty())
        controller.onStartInput(restarting = true)
        assertTrue(shown(states).isEmpty())

        clock.pass(5_000L)
        copiedAt = clock.time
        controller.onStartInput(restarting = false)
        assertEquals(listOf("地址"), shown(states))
    }

    @Test
    fun aPictureTheFieldRefusedIsStillOfferedInTheNextField() {
        val clock = HandClock()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(
            states = states,
            clock = clock,
            limit = { 60_000L },
            clipboard = {
                clipOffer(text = null, imageUri = "content://clipboard/picture", imageMime = "image/png", copiedAt = 1_000_000L)
            },
        )
        controller.onStartInput(restarting = false)
        controller.onCandidate(states.last().candidates.candidates.single())
        controller.onStartInput(restarting = false)
        assertEquals(listOf("圖片"), shown(states))
    }

    @Test
    fun withNoLimitAnOldOrPastedClipIsAlwaysOffered() {
        val clock = HandClock()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(states = states, clock = clock, limit = { null }, clipboard = { clipOffer("地址", copiedAt = 1L) })
        controller.onStartInput(restarting = false)
        controller.onCandidate(states.last().candidates.candidates.single())
        controller.onStartInput(restarting = false)
        assertEquals(listOf("地址"), shown(states))
        assertFalse(clock.waiting)
    }

    @Test
    fun aClipWithoutAUsableCopyTimeCountsFromWhenItWasFirstSeen() {
        for (stamp in listOf(null, 9_000_000L)) {
            val clock = HandClock()
            val states = mutableListOf<ImeUiState>()
            val controller = controller(states = states, clock = clock, limit = { 60_000L }, clipboard = { clipOffer("地址", copiedAt = stamp) })
            controller.onStartInput(restarting = false)
            assertEquals(listOf("地址"), shown(states))
            controller.onFinishInput()
            assertFalse(clock.waiting)
            clock.pass(30_000L)
            controller.onStartInput(restarting = false)
            assertEquals(listOf("地址"), shown(states))
            clock.pass(30_000L)
            assertTrue(shown(states).isEmpty())
            controller.onStartInput(restarting = false)
            assertTrue(shown(states).isEmpty())
        }
    }

    @Test
    fun theToolbarButtonPastesAClipOfAnyAge() {
        val handler = RecordingConnection()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(handler, states = states, clock = HandClock(), limit = { 60_000L }, clipboard = { clipOffer("地址", copiedAt = 1L) })
        controller.onStartInput(restarting = false)
        assertTrue(shown(states).isEmpty())
        controller.pasteFromTool()
        assertEquals(listOf("地址"), handler.committed)
    }

    @Test
    fun theTimeLimitDoesNotTouchTheOtpChip() {
        val states = mutableListOf<ImeUiState>()
        val threeMinutesAgo = System.currentTimeMillis() - 3 * 60 * 1000L
        val controller = controller(
            states = states,
            editorInfo = { EditorInfo().apply { hintText = "OTP" } },
            clock = HandClock(System.currentTimeMillis()),
            limit = { 60_000L },
            clipboard = { clipOffer("驗證碼 482913", copiedAt = threeMinutesAgo) },
        )
        controller.onStartInput(restarting = false)
        assertEquals(CandidateSource.OTP, states.last().candidates.candidates.single().source)
    }

    @Test
    fun anImagePreviewFitsInsideTheCandidateRow() {
        val portrait = clipboardPreviewSize(1000, 2000, maxHeight = 100f)
        assertEquals(50f, portrait.first, 0.01f)
        assertEquals(100f, portrait.second, 0.01f)
        val wide = clipboardPreviewSize(8000, 1000, maxHeight = 100f)
        assertEquals(400f, wide.first, 0.01f)
        assertTrue(wide.second <= 100f)
        assertEquals(0f, clipboardPreviewSize(0, 10, 100f).second, 0.01f)
        assertEquals(1, clipboardSampleSize(100, 120))
        assertEquals(32, clipboardSampleSize(4000, 120))
    }

    @Test
    fun theClipboardRowStaysAStripWhenTheWindowOffersTheWholeScreen() {
        val screen = 2400
        val chip = 72
        assertEquals(chip, stripMeasuredHeight(View.MeasureSpec.AT_MOST, screen, chip))
        assertEquals(chip, stripMeasuredHeight(View.MeasureSpec.UNSPECIFIED, screen, chip))
        assertEquals(40, stripMeasuredHeight(View.MeasureSpec.AT_MOST, 40, chip))
        assertEquals(120, stripMeasuredHeight(View.MeasureSpec.EXACTLY, 120, chip))
    }

    @Test
    fun theLastLetterKeyboardOpensAgainAndAnEmailFieldDoesNotReplaceIt() {
        val saved = mutableListOf<KeyboardMode>()
        val states = mutableListOf<ImeUiState>()
        var remembered = KeyboardMode.LATIN
        val controller = controller(
            states = states,
            letterMode = { remembered },
            clipboard = { null },
            onLetterMode = { saved.add(it) },
        )

        controller.start()
        assertEquals(KeyboardMode.LATIN, states.last().mode)
        assertEquals(KeyboardMode.LATIN, states.last().base)
        assertTrue(saved.isEmpty())

        controller.onStartInput(restarting = false)
        assertEquals(KeyboardMode.LATIN, states.last().mode)
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertTrue(saved.isEmpty())
        controller.onStartInput(restarting = true)
        assertEquals(KeyboardMode.LATIN, states.last().mode)
        assertEquals(KeyboardMode.LATIN, states.last().base)
        assertTrue(saved.isEmpty())

        val fromZhuyin = mutableListOf<KeyboardMode>()
        val zhuyin = controller(
            letterMode = { KeyboardMode.ZHUYIN },
            clipboard = { null },
            onLetterMode = { fromZhuyin.add(it) },
        )
        zhuyin.onStartInput(restarting = false)
        zhuyin.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals(listOf(KeyboardMode.LATIN), fromZhuyin)
        zhuyin.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        zhuyin.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals(listOf(KeyboardMode.LATIN), fromZhuyin)

        var email = true
        val emailInfo = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val emailWrites = mutableListOf<KeyboardMode>()
        val emailStates = mutableListOf<ImeUiState>()
        val emailController = controller(
            editorInfo = { if (email) emailInfo else EditorInfo() },
            states = emailStates,
            letterMode = { KeyboardMode.ZHUYIN },
            clipboard = { null },
            onLetterMode = { emailWrites.add(it) },
        )
        emailController.onStartInput(restarting = false)
        assertEquals(KeyboardMode.LATIN, emailStates.last().mode)
        assertEquals(KeyboardMode.LATIN, emailStates.last().base)
        assertTrue(emailWrites.isEmpty())
        email = false
        emailController.onStartInput(restarting = false)
        assertEquals(KeyboardMode.ZHUYIN, emailStates.last().mode)
        assertEquals(KeyboardMode.ZHUYIN, emailStates.last().base)
        assertTrue(emailWrites.isEmpty())
    }

    private class RecordingConnection : InvocationHandler {
        val committed = mutableListOf<String>()

        override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "commitText" -> {
                    committed.add(args?.get(0)?.toString().orEmpty())
                    true
                }
                "deleteSurroundingText" -> true
                "sendKeyEvent" -> true
                "finishComposingText" -> true
                "setComposingText" -> true
                "getSelectedText" -> null
                "toString" -> "RecordingConnection"
                "hashCode" -> 1
                "equals" -> proxy === args?.get(0)
                else -> null
            }
        }
    }

    private fun controller(
        handler: RecordingConnection = RecordingConnection(),
        editorInfo: () -> EditorInfo? = { EditorInfo() },
        states: MutableList<ImeUiState> = mutableListOf(),
        letterMode: () -> KeyboardMode = { KeyboardMode.ZHUYIN },
        clipboard: () -> ClipOffer? = { null },
        onLetterMode: (KeyboardMode) -> Unit = {},
        clock: HandClock? = null,
        limit: () -> Long? = { null },
    ): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            handler,
        ) as InputConnection
        val context = object : ContextWrapper(null) {}
        return CandidateController(
            context = context,
            connection = { connection },
            editorInfo = editorInfo,
            onUi = { states.add(it) },
            post = { it.run() },
            letterMode = letterMode,
            clipboard = clipboard,
            clipShowMillis = limit,
            clipTimer = clock?.timer,
            now = { clock?.time ?: System.currentTimeMillis() },
            words = { id, part ->
                when (id) {
                    R.string.otp_chip_label -> "驗證碼 $part"
                    R.string.clipboard_image -> "圖片"
                    else -> error("no text for $id")
                }
            },
        ).also { it.onLetterMode = onLetterMode }
    }
}

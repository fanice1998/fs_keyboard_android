package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.ZhuyinSpelling
import com.fskeyboard.ime.lexicon.FsLexicon
import com.fskeyboard.ime.lexicon.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class ZhuyinTypingTest {
    @Test
    fun aTonedReadingStaysBopomofoUntilEnterWritesIt() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(field, composing, states)
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        assertEquals("ㄋㄧˇㄏㄠˇ", composing.toString())
        assertEquals("ㄋㄧˇㄏㄠˇ", states.last().preview)
        controller.onKey(KeyAction.Enter)
        assertEquals("ㄋㄧˇㄏㄠˇ", field.toString())
        assertEquals("", composing.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun spaceMarksLevelToneWithoutSelecting() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        assertEquals("ㄊㄧㄢ", states.last().preview)
        val open = states.last().candidates.candidates.map { it.text }
        assertTrue(open.contains("天"))
        assertTrue(open.contains("甜"))
        controller.onKey(KeyAction.Space)
        assertEquals("", field.toString())
        assertEquals("ㄊㄧㄢ", states.last().preview)
        val marked = states.last().candidates.candidates.map { it.text }
        assertTrue(marked.contains("天"))
        assertFalse(marked.contains("甜"))
        type(controller, "ㄚ")
        assertEquals("ㄊㄧㄢㄚ", states.last().preview)
        assertEquals("", field.toString())
    }

    @Test
    fun spaceOnATonedSyllableIsNotSentToTheEngine() {
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(StringBuilder(), StringBuilder(), states)
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇ")
        controller.onKey(KeyAction.Space)
        assertTrue(states.last().preview.endsWith("ㄋㄧˇ"))
    }

    @Test
    fun spaceWithNoCompositionInsertsASpace() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(field, StringBuilder(), states)
        controller.onStartInput(false)
        controller.onKey(KeyAction.Space)
        assertEquals(" ", field.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun spaceAfterATonedPrefixHoldsTheWholeReading() {
        val reading = "ㄋㄧˇㄊㄧㄢ"
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(field, StringBuilder(), states)
        controller.onStartInput(false)
        type(controller, reading)
        controller.onKey(KeyAction.Space)
        assertEquals("", field.toString())
        assertEquals(reading, states.last().preview)
        // 平聲 has no glyph, and the third tone does. Each clears before its symbol.
        var guards = 0
        while (states.last().preview.isNotEmpty() && guards < reading.length + 2) {
            controller.onKey(KeyAction.Backspace)
            guards += 1
            assertFalse(states.last().preview.contains("su3"))
        }
        assertEquals("", states.last().preview)
        assertEquals("", field.toString())
    }

    @Test
    fun spaceAfterAnAnsweredToneHoldsTheWholeReading() {
        val reading = "ㄋㄧˇㄊㄧㄢ"
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(field, StringBuilder(), states)
        controller.onStartInput(false)
        type(controller, reading)
        controller.onKey(KeyAction.Space)
        assertEquals("", field.toString())
        assertEquals(reading, states.last().preview)
    }

    @Test
    fun backspaceDeletesABopomofoSymbolFromThePreview() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(field, composing, states)
        controller.onStartInput(false)
        type(controller, "ㄋㄧ")
        controller.onKey(KeyAction.Backspace)
        assertEquals("ㄋ", states.last().preview)
        assertEquals("ㄋ", composing.toString())
        assertEquals("", field.toString())
    }

    @Test
    fun tappingNiHaoWritesItWithoutAskingTheEngine() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            composing,
            states,
            partial = sampleLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        assertEquals("ㄋㄧˇㄏㄠˇ", states.last().preview)
        val chip = states.last().candidates.candidates.first { it.text == "你好" }
        controller.onCandidate(chip)
        assertEquals("你好", field.toString())
        assertEquals("", composing.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun punctuationIsNotAnEngineKey() {
        val field = StringBuilder()
        val controller = typingController(field, StringBuilder(), mutableListOf())
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        controller.onKey(KeyAction.Punctuation("。"))
        assertEquals("ㄋㄧˇㄏㄠˇ。", field.toString())
    }

    @Test
    fun englishStillTypesWithoutALexicon() {
        val field = StringBuilder()
        val controller = typingController(field, StringBuilder(), mutableListOf())
        controller.onStartInput(false)
        controller.onKey(KeyAction.Character('a'))
        assertEquals("a", field.toString())
    }

    @Test
    fun anUntonedSentenceStaysSeveralSyllablesAndTheFirstGuessCommits() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            composing,
            states,
            partial = sampleLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧㄏㄠ")
        assertEquals("ㄋㄧㄏㄠ", composing.toString())
        assertEquals("ㄋㄧㄏㄠ", states.last().preview)
        assertEquals("你好", states.last().candidates.candidates.first().text)
        controller.onKey(KeyAction.Enter)
        assertEquals("ㄋㄧㄏㄠ", field.toString())
        assertEquals("", composing.toString())
    }

    @Test
    fun aToneStillGoesToTheEngineBeforeTheNextSyllable() {
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(StringBuilder(), StringBuilder(), states)
        controller.onStartInput(false)
        type(controller, "ㄋㄧ")
        assertEquals("ㄋㄧ", states.last().preview)
        type(controller, "ˇㄏㄠˇ")
        assertEquals("ㄋㄧˇㄏㄠˇ", states.last().preview)
    }

    @Test
    fun aTonedSingleOffersTheUnigramWhenTheEngineListsNothing() {
        val cases = listOf(
            "ㄇㄨˋ" to "木",
            "ㄨㄛˇ" to "我",
            "ㄓㄨˋ" to "住",
            "ㄌㄨㄢˋ" to "亂",
        )
        for ((reading, hanzi) in cases) {
            val field = StringBuilder()
            val composing = StringBuilder()
            val states = mutableListOf<ImeUiState>()
            val controller = typingController(
                field,
                composing,
                states,
                partial = toneLexicon(),
            )
            controller.onStartInput(false)
            type(controller, reading)
            val offered = states.last().candidates.candidates
            val chip = offered.find { it.text == hanzi }
            assertTrue(
                "$reading should offer $hanzi from the unigram, got ${offered.map { it.text }}",
                chip != null && chip.source == CandidateSource.SYNTHETIC && chip.engineIndex < 0,
            )
            controller.onCandidate(chip!!)
            assertEquals(hanzi, field.toString())
            assertEquals("", states.last().preview)
            assertEquals("", composing.toString())
            assertTrue(states.last().candidates.candidates.isEmpty())
            assertFalse(states.last().hasUnconfirmedText)
        }
    }

    @Test
    fun aFiveSyllableSentenceCommitsInTypedOrder() {
        val reading = "ㄐㄧㄣㄊㄧㄢㄏㄠㄎㄞㄒㄧㄣ"
        val full = openSentence()
        type(full.controller, reading)
        assertEquals(reading, full.states.last().preview)
        assertEquals("今天好開心", full.states.last().candidates.candidates.first().text)
        full.controller.onKey(KeyAction.Enter)
        assertEquals(reading, full.field.toString())
        assertEquals("", full.composing.toString())
        assertEquals("", full.states.last().preview)

        val prefix = openSentence()
        type(prefix.controller, reading)
        val today = prefix.states.last().candidates.candidates.first { it.text == "今天" }
        assertEquals(CandidateSource.SYNTHETIC, today.source)
        prefix.controller.onCandidate(today)
        assertEquals("", prefix.field.toString())
        assertEquals("今天ㄏㄠㄎㄞㄒㄧㄣ", prefix.states.last().preview)
        assertEquals("好開心", prefix.states.last().candidates.candidates.first().text)
        prefix.controller.onKey(KeyAction.Enter)
        assertEquals("今天ㄏㄠㄎㄞㄒㄧㄣ", prefix.field.toString())
        assertEquals("", prefix.states.last().preview)

        val hello = openSentence()
        type(hello.controller, "ㄋㄧㄏㄠ")
        assertEquals("ㄋㄧㄏㄠ", hello.states.last().preview)
        hello.controller.onKey(KeyAction.Enter)
        assertEquals("ㄋㄧㄏㄠ", hello.field.toString())
        assertEquals("", hello.states.last().preview)
    }

    @Test
    fun selectingAPrefixKeepsTheTonedTailSelectable() {
        val reading = "ㄋㄧㄘㄞㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ"
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        lateinit var controller: CandidateController
        controller = typingController(
            field,
            composing,
            states,
            partial = condemnationLexicon(),
            onEditorSelection = { candidatesStart, candidatesEnd ->
                controller.onUpdateSelection(
                    oldSelStart = 0,
                    oldSelEnd = 0,
                    newSelStart = field.length,
                    newSelEnd = field.length,
                    candidatesStart = candidatesStart,
                    candidatesEnd = candidatesEnd,
                )
            },
        )
        controller.onStartInput(false)
        type(controller, reading)
        val prefix = states.last().candidates.candidates.first { it.text == "你才" }
        assertEquals(2, prefix.span)
        assertEquals(CandidateSource.SYNTHETIC, prefix.source)
        controller.onCandidate(prefix)
        assertEquals("", field.toString())
        assertEquals("你才ㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ", states.last().preview)
        val hui = states.last().candidates.candidates.first { it.text == "會" }
        assertEquals(CandidateSource.SYNTHETIC, hui.source)
        controller.onCandidate(hui)
        assertEquals("", field.toString())
        assertEquals("你才會ㄗㄠㄊㄧㄢㄑㄧㄢˇ", states.last().preview)
        val rest = states.last().candidates.candidates.first { it.text == "遭天譴" }
        controller.onCandidate(rest)
        assertEquals("你才會遭天譴", field.toString())
        assertEquals("", states.last().preview)
        assertEquals("", composing.toString())
        assertTrue(states.last().candidates.candidates.isEmpty())
    }

    @Test
    fun spaceAfterAChosenPrefixDoesNotGlueItToTheTail() {
        val reading = "ㄋㄧㄘㄞㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ"
        val tail = "ㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ"
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        lateinit var controller: CandidateController
        controller = typingController(
            field,
            composing,
            states,
            partial = condemnationLexicon(),
            onEditorSelection = { candidatesStart, candidatesEnd ->
                controller.onUpdateSelection(
                    oldSelStart = 0,
                    oldSelEnd = 0,
                    newSelStart = field.length,
                    newSelEnd = field.length,
                    candidatesStart = candidatesStart,
                    candidatesEnd = candidatesEnd,
                )
            },
        )
        controller.onStartInput(false)
        type(controller, reading)
        val prefix = states.last().candidates.candidates.first { it.text == "你才" }
        controller.onCandidate(prefix)
        assertEquals("", field.toString())
        assertEquals("你才$tail", states.last().preview)
        controller.onKey(KeyAction.Space)
        assertEquals("", field.toString())
        assertEquals("你才$tail", states.last().preview)
        assertEquals("你才$tail", composing.toString())
        type(controller, "ㄉ")
        assertEquals("", field.toString())
        assertEquals("你才${tail}ㄉ", states.last().preview)
        assertFalse(states.last().preview.startsWith("你才你才"))
    }

    @Test
    fun movingTheCaretAwayDropsAHeldTail() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        lateinit var controller: CandidateController
        controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = condemnationLexicon(),
            onEditorSelection = { candidatesStart, candidatesEnd ->
                controller.onUpdateSelection(
                    oldSelStart = 0,
                    oldSelEnd = 0,
                    newSelStart = field.length,
                    newSelEnd = field.length,
                    candidatesStart = candidatesStart,
                    candidatesEnd = candidatesEnd,
                )
            },
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧㄘㄞㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "你才" })
        assertEquals("你才ㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ", states.last().preview)
        controller.onUpdateSelection(2, 2, 0, 0, -1, -1)
        assertEquals("", states.last().preview)
        assertTrue(states.last().candidates.candidates.none { it.text == "會" })
    }

    @Test
    fun choosingTianThenAhStaysInTypedOrder() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        type(controller, "ㄚ")
        val tian = states.last().candidates.candidates.first { it.text == "天" }
        controller.onCandidate(tian)
        assertEquals("", field.toString())
        assertEquals("天ㄚ", states.last().preview)
        val ah = states.last().candidates.candidates.first { it.text == "啊" }
        controller.onCandidate(ah)
        assertEquals("天啊", field.toString())
        assertEquals("", states.last().preview)
        assertTrue(states.last().candidates.candidates.isEmpty())
    }

    @Test
    fun choosingTianWritesItBeforeTheNextSyllableStarts() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        val tian = states.last().candidates.candidates.first { it.text == "天" }
        controller.onCandidate(tian)
        assertEquals("天", field.toString())
        assertEquals("", states.last().preview)
        assertTrue(states.last().candidates.candidates.isEmpty())
        type(controller, "ㄚ")
        assertEquals("天", field.toString())
        assertEquals("ㄚ", states.last().preview)
    }

    @Test
    fun aFinishedChoiceWritesBeforeTheNextTonedSyllable() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "天" })
        assertEquals("天", field.toString())
        assertEquals("", states.last().preview)
        type(controller, "ㄚˇ")
        assertEquals("天", field.toString())
        assertEquals("ㄚˇ", states.last().preview)
        controller.onKey(KeyAction.Enter)
        assertEquals("天ㄚˇ", field.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun aTonedPrefixStaysBopomofoAheadOfTheNextSyllable() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            composing,
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄊㄧㄢ")
        assertEquals("ㄋㄧˇㄊㄧㄢ", states.last().preview)
        assertEquals("ㄋㄧˇㄊㄧㄢ", composing.toString())
        assertEquals("", field.toString())
        assertTrue(states.last().candidates.candidates.none { it.engineIndex >= 0 })
        assertFalse(states.last().preview.contains("你"))
    }

    @Test
    fun aChosenPrefixStaysAheadOfTheTail() {
        val reading = "ㄋㄧㄘㄞㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ"
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = condemnationLexicon(),
        )
        controller.onStartInput(false)
        type(controller, reading)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "你才" })
        assertEquals("", field.toString())
        assertEquals("你才ㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ", states.last().preview)
        assertTrue(states.last().candidates.candidates.any { it.text == "會" })
        controller.onKey(KeyAction.Space)
        assertEquals("你才ㄏㄨㄟㄗㄠㄊㄧㄢㄑㄧㄢˇ", states.last().preview)
    }

    @Test
    fun spaceAfterAFinishedChoiceCommitsItAndInsertsASpace() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "天" })
        assertEquals("天", field.toString())
        assertEquals("", states.last().preview)
        controller.onKey(KeyAction.Space)
        assertEquals("天 ", field.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun punctuationCommitsAFinishedChoice() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "天" })
        assertEquals("天", field.toString())
        assertEquals("", states.last().preview)
        controller.onKey(KeyAction.Punctuation("。"))
        assertEquals("天。", field.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun punctuationKeepsTheReadingStillOnScreen() {
        val parkedField = StringBuilder()
        val parkedStates = mutableListOf<ImeUiState>()
        val parkedController = typingController(
            parkedField,
            StringBuilder(),
            parkedStates,
            partial = toneLexicon(),
        )
        parkedController.onStartInput(false)
        type(parkedController, "ㄇㄨˋ")
        assertEquals("ㄇㄨˋ", parkedStates.last().preview)
        parkedController.onKey(KeyAction.Punctuation("。"))
        val parkedText = parkedField.toString()
        assertTrue(parkedText, parkedText == "ㄇㄨˋ。" || parkedText == "木。")

        val tailField = StringBuilder()
        val tailStates = mutableListOf<ImeUiState>()
        val tailController = typingController(
            tailField,
            StringBuilder(),
            tailStates,
            partial = levelToneLexicon(),
        )
        tailController.onStartInput(false)
        type(tailController, "ㄊㄧㄢ")
        tailController.onKey(KeyAction.Space)
        tailController.onCandidate(tailStates.last().candidates.candidates.first { it.text == "天" })
        assertEquals("天", tailField.toString())
        type(tailController, "ㄚˇ")
        assertEquals("ㄚˇ", tailStates.last().preview)
        tailController.onKey(KeyAction.Punctuation("。"))
        assertEquals("天ㄚˇ。", tailField.toString())
        assertEquals("", tailStates.last().preview)
    }

    @Test
    fun enterAfterLevelToneSelectsThePartialWithoutSendingKey13() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        controller.onKey(KeyAction.Enter)
        assertEquals("ㄊㄧㄢ", field.toString())
        assertEquals("", states.last().preview)
        assertFalse(field.toString().contains("天"))
    }

    @Test
    fun enterOnAnUnansweredToneCommitsThePartialWithoutSendingKey13() {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            composing,
            states,
            partial = toneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄇㄨˋ")
        assertEquals("ㄇㄨˋ", states.last().preview)
        assertEquals("木", states.last().candidates.candidates.first().text)
        controller.onKey(KeyAction.Enter)
        assertEquals("ㄇㄨˋ", field.toString())
        assertEquals("", composing.toString())
        assertEquals("", states.last().preview)
    }

    @Test
    fun anUnpickedReadingStaysBopomofoWithHanziOnlyInTheRow() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        assertEquals("ㄊㄧㄢ", states.last().preview)
        assertEquals("", field.toString())
        val texts = states.last().candidates.candidates.map { it.text }
        assertTrue(texts.contains("天"))
        assertFalse(states.last().preview.contains("天"))
    }

    @Test
    fun aPartialPickPredictsTheTailSentenceThenWordThenCharacter() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = tierLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧㄏㄠㄇㄚㄚ")
        assertEquals("ㄋㄧㄏㄠㄇㄚㄚ", states.last().preview)
        assertEquals("", field.toString())
        val open = states.last().candidates.candidates.map { it.text }
        assertEquals("你好嗎啊", open.first())
        assertTrue(open.indexOf("你好嗎") < open.indexOf("你好"))
        assertTrue(open.indexOf("你好") < open.indexOf("你"))
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "你" })
        assertEquals("", field.toString())
        assertEquals("你ㄏㄠㄇㄚㄚ", states.last().preview)
        val tail = states.last().candidates.candidates.map { it.text }
        assertEquals("好嗎啊", tail.first())
        assertTrue(tail.indexOf("好嗎啊") < tail.indexOf("好嗎"))
        assertTrue(tail.indexOf("好嗎") < tail.indexOf("好"))
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "好嗎啊" })
        assertEquals("你好嗎啊", field.toString())
        assertEquals("", states.last().preview)
        assertTrue(states.last().candidates.candidates.isEmpty())
    }

    @Test
    fun aPromotedCharacterDoesNotPassNiHao() {
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            StringBuilder(),
            StringBuilder(),
            states,
            partial = sampleLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧㄏㄠ")
        // The typed bopomofo has a chip of its own between the phrase and its first character.
        val before = states.last().candidates.candidates.filter { !it.literal }.map { it.text }
        assertEquals(before.indexOf("你好") + 1, before.indexOf("你"))
        val ni = states.last().candidates.candidates.first { it.text == "你" }
        controller.adjustCandidate(ni, CandidateWeight.PROMOTE)
        val after = states.last().candidates.candidates.map { it.text }
        assertTrue(after.indexOf("你好") < after.indexOf("你"))
    }

    @Test
    fun enterOnHanziAndBopomofoWritesThePreview() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        type(controller, "ㄚ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "天" })
        assertEquals("", field.toString())
        assertEquals("天ㄚ", states.last().preview)
        controller.onKey(KeyAction.Enter)
        assertEquals("天ㄚ", field.toString())
        assertEquals("", states.last().preview)
        assertFalse(field.toString().contains("啊"))
    }

    @Test
    fun backspaceRestoresTheLatestHanziToItsBopomofo() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = levelToneLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄊㄧㄢ")
        controller.onKey(KeyAction.Space)
        type(controller, "ㄚ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "天" })
        assertEquals("天ㄚ", states.last().preview)
        controller.onKey(KeyAction.Backspace)
        assertEquals("", field.toString())
        assertEquals("ㄊㄧㄢㄚ", states.last().preview)
        val texts = states.last().candidates.candidates.map { it.text }
        assertTrue(texts.contains("天"))
        assertFalse(texts.contains("甜"))
    }

    @Test
    fun anAssembledPhraseCanBeForgottenAndABaseWordCannot() {
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            StringBuilder(),
            states,
            partial = pieceLexicon(),
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        val whole = states.last().candidates.candidates.first { it.text == "你好" }
        controller.onCandidate(whole)
        assertEquals("你好", field.toString())
        field.setLength(0)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        val pickedWhole = states.last().candidates.candidates.first { it.text == "你好" }
        assertFalse(controller.canForgetCandidate(pickedWhole))
        controller.adjustCandidate(pickedWhole, CandidateWeight.HIDE)
        assertTrue(states.last().candidates.candidates.any { it.text == "你好" })
        controller.onKey(KeyAction.Backspace)
        repeat(8) {
            if (states.last().preview.isEmpty()) return@repeat
            controller.onKey(KeyAction.Backspace)
        }

        type(controller, "ㄋㄧˇㄏㄠˇ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "你" })
        assertEquals("", field.toString())
        assertEquals("你ㄏㄠˇ", states.last().preview)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "好" })
        assertEquals("你好", field.toString())
        assertEquals("", states.last().preview)
        field.setLength(0)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        val made = states.last().candidates.candidates.first { it.text == "你好" }
        assertTrue(controller.canForgetCandidate(made))
        controller.adjustCandidate(made, CandidateWeight.HIDE)
        val after = states.last().candidates.candidates.map { it.text }
        assertFalse(after.contains("你好"))
        assertTrue(after.contains("你"))

        val baseStates = mutableListOf<ImeUiState>()
        val base = typingController(
            StringBuilder(),
            StringBuilder(),
            baseStates,
            partial = levelToneLexicon(),
        )
        base.onStartInput(false)
        type(base, "ㄊㄧㄢ")
        val tian = baseStates.last().candidates.candidates.first { it.text == "天" }
        assertFalse(base.canForgetCandidate(tian))
        base.adjustCandidate(tian, CandidateWeight.PROMOTE)
        assertFalse(base.canForgetCandidate(baseStates.last().candidates.candidates.first { it.text == "天" }))
        base.adjustCandidate(baseStates.last().candidates.candidates.first { it.text == "天" }, CandidateWeight.HIDE)
        assertTrue(baseStates.last().candidates.candidates.any { it.text == "天" })
    }

    @Test
    fun anAssembledPhraseIsWrittenAsAUserRow() {
        val dir = File.createTempFile("fslexicon", "").apply {
            delete()
            mkdirs()
        }
        val lexicon = FsLexicon(File(dir, "fslexicon.txt"))
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            StringBuilder(),
            StringBuilder(),
            states,
            partial = pieceLexicon(),
            userLexicon = lexicon,
        )
        controller.onStartInput(false)
        type(controller, "ㄋㄧˇㄏㄠˇ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "你" })
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "好" })
        assertEquals(listOf(Row("ㄋㄧˇㄏㄠˇ", "你好", 0.0, "user")), lexicon.rows())
        assertEquals("fslexicon 1", File(dir, "fslexicon.txt").readLines().first())
    }

    @Test
    fun hidingAnEnglishWordRemovesItFromLaterSuggestions() {
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            StringBuilder(),
            StringBuilder(),
            states,
            editorInfo = { info },
            composingCountsAsBefore = true,
        )
        controller.onStartInput(false)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        // A learned word shows from its second use, so one typo does not rank first.
        repeat(EnglishLexicon.USER_MIN_COUNT) {
            for (ch in "qxword") controller.onKey(KeyAction.Character(ch))
            controller.onKey(KeyAction.Space)
        }
        controller.onKey(KeyAction.Character('q'))
        val learned = states.last().candidates.candidates.first { it.text == "qxword" }
        assertTrue(controller.canForgetCandidate(learned))
        controller.adjustCandidate(learned, CandidateWeight.HIDE)
        assertFalse(states.last().candidates.candidates.any { it.text == "qxword" })
    }

    private fun openSentence(): Sentence {
        val field = StringBuilder()
        val composing = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = typingController(
            field,
            composing,
            states,
            partial = sentenceLexicon(),
        )
        controller.onStartInput(false)
        return Sentence(field, composing, states, controller)
    }

    private class Sentence(
        val field: StringBuilder,
        val composing: StringBuilder,
        val states: MutableList<ImeUiState>,
        val controller: CandidateController,
    )

    private fun type(controller: CandidateController, glyphs: String) {
        val spelling = ZhuyinSpelling.keysOf(glyphs)
        for (index in glyphs.indices) {
            controller.onKey(KeyAction.Bopomofo(glyphs[index].toString(), spelling[index]))
        }
    }
}

private fun sampleLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), -0.5),
        UnigramRow.of("你", listOf("ㄋㄧˇ"), -2.0),
        UnigramRow.of("好", listOf("ㄏㄠˇ"), -2.0),
    ),
)

/** 你 and 好 are separate rows. 你好 appears only when those pieces are put together. */
private fun pieceLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("你", listOf("ㄋㄧˇ"), -1.0),
        UnigramRow.of("好", listOf("ㄏㄠˇ"), -1.0),
    ),
)

/** A four-syllable sentence, a shorter word, and one character, so the row can be ordered. */
private fun tierLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("你好嗎啊", listOf("ㄋㄧˇ", "ㄏㄠˇ", "ㄇㄚ", "ㄚ"), -0.2),
        UnigramRow.of("你好嗎", listOf("ㄋㄧˇ", "ㄏㄠˇ", "ㄇㄚ"), -0.3),
        UnigramRow.of("好嗎啊", listOf("ㄏㄠˇ", "ㄇㄚ", "ㄚ"), -0.3),
        UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), -0.4),
        UnigramRow.of("好嗎", listOf("ㄏㄠˇ", "ㄇㄚ"), -0.5),
        UnigramRow.of("你", listOf("ㄋㄧˇ"), -1.0),
        UnigramRow.of("好", listOf("ㄏㄠˇ"), -1.1),
        UnigramRow.of("嗎", listOf("ㄇㄚ"), -1.2),
        UnigramRow.of("啊", listOf("ㄚ"), -1.3),
    ),
)

/** 天 is 平聲. 甜 is second tone. An unmarked syllable matches both. */
private fun levelToneLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("天", listOf("ㄊㄧㄢ"), -1.0),
        UnigramRow.of("甜", listOf("ㄊㄧㄢˊ"), -1.2),
        UnigramRow.of("啊", listOf("ㄚ"), -1.1),
    ),
)

/** Small 千秋 unigram fixture. The engine double does not know these rows. */
private fun toneLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("木", listOf("ㄇㄨˋ"), -1.0),
        UnigramRow.of("母", listOf("ㄇㄨˇ"), -1.1),
        UnigramRow.of("我", listOf("ㄨㄛˇ"), -0.8),
        UnigramRow.of("住", listOf("ㄓㄨˋ"), -1.2),
        UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.3),
        UnigramRow.of("亂", listOf("ㄌㄨㄢˋ"), -1.4),
    ),
)

/** 你才會遭天譴. The last syllable is the only one with a tone, as typed. */
private fun condemnationLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("你才", listOf("ㄋㄧˇ", "ㄘㄞˊ"), -0.4),
        UnigramRow.of("你", listOf("ㄋㄧˇ"), -2.0),
        UnigramRow.of("才", listOf("ㄘㄞˊ"), -2.0),
        UnigramRow.of("會遭天譴", listOf("ㄏㄨㄟˋ", "ㄗㄠ", "ㄊㄧㄢ", "ㄑㄧㄢˇ"), -0.9),
        UnigramRow.of("會", listOf("ㄏㄨㄟˋ"), -1.5),
        UnigramRow.of("遭", listOf("ㄗㄠ"), -2.0),
        UnigramRow.of("天", listOf("ㄊㄧㄢ"), -2.0),
        UnigramRow.of("遭天譴", listOf("ㄗㄠ", "ㄊㄧㄢ", "ㄑㄧㄢˇ"), -1.0),
        UnigramRow.of("譴", listOf("ㄑㄧㄢˇ"), -1.6),
    ),
)

/** Five syllables need more than one indexed word. 你好 stays in the same table. */
private fun sentenceLexicon(): PartialLexicon = PartialLexicon.index(
    listOf(
        UnigramRow.of("今天", listOf("ㄐㄧㄣ", "ㄊㄧㄢ"), -1.0),
        UnigramRow.of("好開心", listOf("ㄏㄠˇ", "ㄎㄞ", "ㄒㄧㄣ"), -1.2),
        UnigramRow.of("開心", listOf("ㄎㄞ", "ㄒㄧㄣ"), -1.1),
        UnigramRow.of("好", listOf("ㄏㄠˇ"), -1.8),
        UnigramRow.of("號", listOf("ㄏㄠˋ"), -1.4),
        UnigramRow.of("開", listOf("ㄎㄞ"), -3.0),
        UnigramRow.of("心", listOf("ㄒㄧㄣ"), -3.0),
        UnigramRow.of("今", listOf("ㄐㄧㄣ"), -3.0),
        UnigramRow.of("天", listOf("ㄊㄧㄢ"), -3.0),
        UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), -0.5),
        UnigramRow.of("你", listOf("ㄋㄧˇ"), -2.0),
        UnigramRow.of("好", listOf("ㄏㄠˇ"), -2.0),
    ),
)

private fun typingController(
    field: StringBuilder,
    composing: StringBuilder,
    states: MutableList<ImeUiState>,
    partial: PartialLexicon = PartialLexicon.EMPTY,
    onEditorSelection: ((candidatesStart: Int, candidatesEnd: Int) -> Unit)? = null,
    editorInfo: () -> EditorInfo? = { EditorInfo() },
    composingCountsAsBefore: Boolean = false,
    userLexicon: FsLexicon? = null,
): CandidateController {
    var batch = 0
    var reportAfterBatch = false
    fun reportSelection() {
        val hook = onEditorSelection ?: return
        if (composing.isNotEmpty()) hook(0, composing.length) else hook(-1, -1)
    }
    val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader,
        arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "beginBatchEdit" -> {
                batch += 1
                true
            }
            "endBatchEdit" -> {
                if (batch > 0) batch -= 1
                if (batch == 0 && reportAfterBatch) {
                    reportAfterBatch = false
                    reportSelection()
                }
                true
            }
            "commitText" -> {
                field.append(args?.get(0)?.toString().orEmpty())
                composing.setLength(0)
                if (batch > 0) reportAfterBatch = true else reportSelection()
                true
            }
            "setComposingText" -> {
                composing.setLength(0)
                composing.append(args?.get(0)?.toString().orEmpty())
                true
            }
            "getTextBeforeCursor" -> {
                val limit = (args?.get(0) as? Number)?.toInt() ?: Int.MAX_VALUE
                val text = if (composingCountsAsBefore && composing.isNotEmpty()) {
                    composing.toString()
                } else {
                    field.toString()
                }
                if (limit >= text.length) text else text.substring(text.length - limit)
            }
            "finishComposingText", "deleteSurroundingText" -> true
            "getSelectedText" -> null
            "toString" -> "field"
            "hashCode" -> 1
            "equals" -> false
            else -> null
        }
    } as InputConnection
    return CandidateController(
        context = ContextWrapper(null),
        connection = { connection },
        editorInfo = editorInfo,
        onUi = { states.add(it) },
        post = { it.run() },
        partialLexicon = partial,
        userLexicon = userLexicon,
    )
}

package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.readProjectFile
import com.fskeyboard.ime.selection.ScriptedDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSearchSessionTest {
    private val picked = ArrayList<String>()
    private var exits = 0
    private var changes = 0
    private val under = ImeUiState(mode = KeyboardMode.EMOJI)
    private val session = EmojiSearchSession(
        decoder = ScriptedDecoder {
            when (it) {
                "ㄕㄨ" -> listOf("書", "樹")
                "ㄎㄞㄒㄧㄣ" -> listOf("開心")
                else -> emptyList()
            }
        },
        find = { word -> words.find(word, picked).map { it.emoji } },
        recent = { listOf("👍", "🎉") },
        nothingFound = "沒有",
        onChange = { changes++ },
        onPick = { picked += it },
        onExit = { exits++ },
    )

    private val ui get() = session.ui(under)
    private val row get() = ui.candidates.candidates.map { it.text }
    private fun zhuyin(glyphs: String) = glyphs.forEach { session.onKey(KeyAction.Bopomofo(it.toString(), ' ')) }
    private fun latin(word: String) = word.forEach { session.onKey(KeyAction.Character(it)) }
    private fun choose(text: String) = session.onCandidate(ui.candidates.candidates.first { it.text == text })

    @Test
    fun theRowHoldsWordsWhileComposingAndEmojiAfterThePick() {
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄕㄨ")
        assertEquals("ㄕㄨ", ui.preview)
        assertTrue(ui.hasUnconfirmedText)
        assertEquals(listOf("書", "樹"), row.take(2))
        choose("樹")
        assertEquals("樹", ui.preview)
        assertFalse(ui.hasUnconfirmedText)
        assertEquals("🌳", row.first())
        assertTrue(ui.candidates.candidates.all { it.source == CandidateSource.EMOJI })
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun aTapPutsTheEmojiInAndTheSearchStaysOpen() {
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄎㄞㄒㄧㄣ")
        session.onKey(KeyAction.Enter)
        assertEquals("開心", ui.preview)
        val before = row
        choose("🥳")
        choose("🥳")
        assertEquals(listOf("🥳", "🥳"), picked)
        assertEquals("開心", ui.preview)
        assertTrue(session.open)
        assertEquals("the emoji stay under the finger", before, row)
        // Used lately, so it leads the next time.
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄎㄞㄒㄧㄣ")
        session.onKey(KeyAction.Enter)
        assertEquals("🥳", row.first())
    }

    @Test
    fun englishFindsEmojiWhileTheWordIsTyped() {
        session.open(KeyboardMode.LATIN)
        assertEquals(KeyboardMode.LATIN, ui.mode)
        latin("hap")
        assertEquals("hap", ui.preview)
        assertTrue("😀" in row.take(8))
        session.onKey(KeyAction.Enter)
        assertEquals(1, picked.size)
    }

    @Test
    fun theGlobeKeySwitchesTheLettersAndKeepsWhatWasTyped() {
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄎㄞㄒㄧㄣ")
        session.onKey(KeyAction.NextKeyboard)
        assertEquals(KeyboardMode.LATIN, ui.mode)
        assertEquals("開心", ui.preview)
        assertFalse(ui.hasUnconfirmedText)
        session.onKey(KeyAction.NextKeyboard)
        assertEquals(KeyboardMode.ZHUYIN, ui.mode)
    }

    @Test
    fun deleteTakesTheOpenReadingThenTheWordsAndThenNothing() {
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄎㄞㄒㄧㄣ")
        session.onKey(KeyAction.Enter)
        zhuyin("ㄕ")
        session.onKey(KeyAction.Backspace)
        assertEquals("開心", ui.preview)
        assertTrue(session.canDelete())
        repeat(5) { session.onKey(KeyAction.Backspace) }
        assertEquals("", ui.preview)
        assertFalse(session.canDelete())
        assertTrue(session.open)
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun nothingTypedOffersTheEmojiUsedLately() {
        session.open(KeyboardMode.ZHUYIN)
        assertEquals(listOf("👍", "🎉"), row)
        assertEquals("", ui.preview)
        assertTrue(changes > 0)
    }

    @Test
    fun aWordWithoutEmojiSaysSo() {
        session.open(KeyboardMode.LATIN)
        latin("qqxz")
        assertEquals(emptyList<String>(), row)
        assertEquals("沒有", ui.candidates.message)
        session.onKey(KeyAction.Enter)
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun theEmojiKeyLeavesAndTheNextSearchStartsEmpty() {
        session.open(KeyboardMode.ZHUYIN)
        zhuyin("ㄕㄨ")
        session.onKey(KeyAction.SetMode(KeyboardMode.EMOJI))
        assertEquals(1, exits)
        session.close()
        assertFalse(session.open)
        session.open(KeyboardMode.ZHUYIN)
        assertEquals("", ui.preview)
        assertFalse(ui.hasUnconfirmedText)
    }

    @Test
    fun otherKeysDoNothing() {
        session.open(KeyboardMode.ZHUYIN)
        session.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        session.onKey(KeyAction.Punctuation("，"))
        session.onKey(KeyAction.Space)
        assertEquals(KeyboardMode.ZHUYIN, ui.mode)
        assertEquals("", ui.preview)
        assertEquals(0, exits)
    }

    private companion object {
        val words = EmojiSearch.read(readProjectFile("src/main/assets/emoji_words.tsv").reader())
    }
}

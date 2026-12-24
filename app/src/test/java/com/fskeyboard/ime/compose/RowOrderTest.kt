package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.selection.ZhuyinSelection
import org.junit.Assert.assertEquals
import org.junit.Test

/** The first chip is always a word for what was typed, and next words close the row. */
class RowOrderTest {
    private class Host(private val created: List<String>) : ZhuyinHost {
        var last = EngineSnapshot()
        val commits = ArrayList<String>()
        override fun mode() = KeyboardMode.ZHUYIN
        override fun commit(text: String) { commits += text }
        override fun apply(snapshot: EngineSnapshot) { last = snapshot }
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String) = created.map { Candidate(text = it, reading = reading) }
        override fun refreshIdleSuggestions() = Unit
    }

    private fun typed(host: Host): ZhuyinCompositionSession {
        val decoder = ScriptedDecoder { if (it == "ㄜㄨㄞ") listOf("額外", "我外") else emptyList() }
        val session = ZhuyinCompositionSession({ listOf("選字") }, host, ZhuyinSelection(decoder), decoder)
        for (glyph in "ㄜㄨㄞ") session.onKey(KeyAction.Bopomofo(glyph.toString(), ' '))
        return session
    }

    @Test
    fun theFirstChipIsTheFirstSentenceAndEnterSendsIt() {
        val host = Host(created = emptyList())
        val session = typed(host)
        assertEquals(listOf("額外", "我外", "ㄜㄨㄞ", "選字"), host.last.candidates.map { it.text })
        session.onEnter()
        assertEquals(listOf("額外"), host.commits)
    }

    @Test
    fun aPhraseOfTheUsersOwnLeadsAndNextWordsStayLast() {
        val host = Host(created = listOf("惡歪"))
        val session = typed(host)
        assertEquals(listOf("惡歪", "額外", "我外", "ㄜㄨㄞ", "選字"), host.last.candidates.map { it.text })
        session.onEnter()
        assertEquals(listOf("惡歪"), host.commits)
    }
}

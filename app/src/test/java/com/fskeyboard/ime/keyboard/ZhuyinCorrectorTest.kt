package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.selection.withoutOpenReading
import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.readProjectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhuyinCorrectorTest {
    private val table = SyllableTable.parse(readProjectFile("src/main/assets/zhuyin/syllables.tsv").lineSequence())
    private val corrector = ZhuyinCorrector(table)

    /** The fixed grid from the issue: ZhuyinLayout rows, every key 100x100, no stagger. */
    private val areas: List<KeyArea> = ZhuyinLayout.rows.flatMapIndexed { row, keys ->
        keys.mapIndexed { col, key -> KeyArea(key.label, col * 100f + 50f, row * 100f + 50f, 100f, 100f) }
    }

    private fun centre(label: String): List<NearbyKey> {
        val area = areas.first { it.label == label }
        val likely = TouchModel.nearby(area.centerX, area.centerY, areas)
        return TouchModel.withAdjacent(likely, label, areas)
    }

    private fun chainOf(keys: String, touch: Map<Int, List<NearbyKey>> = emptyMap(), space: Boolean = false): BopomofoChain {
        val chain = BopomofoChain()
        keys.forEachIndexed { index, ch -> chain.append(ch, touch[index] ?: centre(ch.toString())) }
        if (space) chain.markLevel()
        return chain
    }

    private fun fixed(chain: BopomofoChain): String? {
        return corrector.correct(chain.readings(), closeLast = true)?.joinToString("") { it.body + it.tone.mark }
    }

    @Test
    fun tableMatchesTheIssueTable() {
        assertEquals("ㄅㄨˋ", fixed(chainOf("ㄅㄩˋ")))
        assertEquals("ㄉㄜ˙", fixed(chainOf("ㄉㄝ˙")))
        assertEquals("ㄒㄩㄝˊ", fixed(chainOf("ㄒㄨㄝˊ")))
        assertEquals("ㄊㄧㄢ", fixed(chainOf("ㄊㄧㄤ", space = true)))
        assertEquals("ㄍㄜˋ", fixed(chainOf("ㄍㄧˋ")))
        assertNull(fixed(chainOf("ㄇㄨㄚ")))
    }

    @Test
    fun borderTouchPicksTheOtherKey() {
        val border = listOf(NearbyKey("ㄧ", 0.55f), NearbyKey("ㄨ", 0.45f)) +
            TouchModel.adjacent("ㄧ", areas).filter { it != "ㄨ" }.map { NearbyKey(it, 0f) }
        assertEquals("ㄍㄨˋ", fixed(chainOf("ㄍㄧˋ", touch = mapOf(1 to border))))
    }

    @Test
    fun secondBestIsKept() {
        val reading = chainOf("ㄒㄨㄝˊ").readings().let { SyllableReading("ㄒㄨㄝ", it.last().tone, it.flatMap { r -> r.nearby }) }
        assertEquals(listOf("ㄒㄩㄝ", "ㄒㄧㄝ"), corrector.rank(reading).map { it.body }.take(2))
    }

    @Test
    fun legalSyllablesAreNeverChanged() {
        for (syllable in table.tonedSyllables) {
            val body = syllable.trimEnd { it in "ˊˇˋ˙" }
            val chain = chainOf(syllable)
            if (syllable == body) chain.markLevel()
            assertNull(syllable, corrector.correct(chain.readings(), closeLast = true))
        }
        for (body in table.tonelessSyllables) {
            assertNull(body, corrector.correct(chainOf(body).readings(), closeLast = true))
        }
    }

    @Test
    fun wordsTypedByTheirInitialsAreKept() {
        // ㄐ and ㄑ sit next to ㄔ ㄕ, and ㄍ next to ㄓ, which are syllables by themselves.
        for (keys in listOf("ㄅㄅㄅㄅ", "ㄐㄊㄊㄑ", "ㄇㄍㄒ", "ㄨㄛㄐㄉㄜ", "ㄋㄗ", "ㄅㄗㄏ")) {
            assertNull(keys, fixed(chainOf(keys)))
        }
    }

    @Test
    fun aWrongMedialInsideFinishedSyllablesIsStillJoined() {
        // ㄗ sits next to ㄧ, ㄨ and ㄚ: with ㄏㄠ finished behind it, ㄋㄗ is one syllable with a wrong key.
        val readings = corrector.correct(chainOf("ㄋㄗㄏㄠ").readings(), closeLast = true)
        assertEquals(2, readings!!.size)
        assertEquals("ㄏㄠ", readings[1].body)
        assertEquals("ㄅㄨˋ", fixed(chainOf("ㄅㄩˋ")))
    }

    @Test
    fun keysWithoutTouchInfoAreNotChanged() {
        val chain = BopomofoChain()
        "ㄅㄩˋ".forEach { chain.append(it) }
        assertNull(corrector.correct(chain.readings(), closeLast = true))
    }

    @Test
    fun chainKeepsNearbyThroughEdits() {
        val chain = chainOf("ㄅㄚㄋㄧ")
        assertEquals(listOf(centre("ㄋ"), centre("ㄧ")), chain.readings()[1].nearby)
        chain.backspace()
        assertEquals(listOf(centre("ㄋ")), chain.readings()[1].nearby)
        chain.insertFront(listOf(SyllableReading("ㄈ", ZhuyinTone.NONE)))
        assertEquals(listOf(emptyList<NearbyKey>()), chain.readings()[0].nearby.map { it })
        chain.dropFront(1)
        assertEquals(listOf(centre("ㄅ"), centre("ㄚ")), chain.readings()[0].nearby)
    }

    @Test
    fun singleJudgementIsFast() {
        val inputs = listOf(
            chainOf("ㄅㄩˋ"), chainOf("ㄒㄨㄝˊ"), chainOf("ㄍㄧˋ"), chainOf("ㄇㄨㄚ"), chainOf("ㄋㄧㄏㄠ"),
        ).map { it.readings() }
        repeat(2000) { n -> corrector.correct(inputs[n % inputs.size], closeLast = true) }
        val nanos = LongArray(5000) { n ->
            val start = System.nanoTime()
            corrector.correct(inputs[n % inputs.size], closeLast = true)
            System.nanoTime() - start
        }
        nanos.sort()
        val p95 = nanos[(nanos.size * 95) / 100] / 1_000_000.0
        println("ZhuyinCorrector p95 = $p95 ms")
        assertTrue("p95 $p95 ms", p95 < 1.0)
    }

    // -------- session wiring --------

    private class Host : ZhuyinHost {
        override fun mode(): KeyboardMode = KeyboardMode.ZHUYIN
        override fun commit(text: String) = Unit
        override fun apply(snapshot: EngineSnapshot) = Unit
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String): List<Candidate> = emptyList()
        override fun refreshIdleSuggestions() = Unit

        val decoder = ScriptedDecoder { emptyList() }
        val lastReading get() = decoder.queries.last().reading
    }

    private fun session(enabled: () -> Boolean = { true }, host: Host = Host()) = ZhuyinCompositionSession(
        { emptyList() }, host, ZhuyinSelection(host.decoder), host.decoder,
        corrector = corrector, correctionEnabled = enabled,
    )

    private fun ZhuyinCompositionSession.type(keys: String) {
        keys.forEach { ch ->
            val label = ch.toString()
            val key = ZhuyinLayout.keys.first { it.label == label }.key
            onKey(KeyAction.Bopomofo(label, key, centre(label)))
        }
    }

    /** What was looked up last, tone marks included. */
    private val Host.lookedUp get() = lastReading.joinToString(" ") { it.marked }

    @Test
    fun aRepairIsLookedUpAndTheTypedKeysStayOnScreen() {
        val host = Host()
        val session = session(host = host)
        session.type("ㄅㄩˋ")
        assertEquals("ㄅㄩˋ", session.previewReading)
        assertEquals("ㄅㄨˋ", host.lookedUp)
        assertEquals("one syllable, though it was typed as two", 1, session.openSyllables)
    }

    @Test
    fun backspaceTakesTheLastKeyAlsoAfterARepair() {
        val host = Host()
        val session = session(host = host)
        session.type("ㄅㄩˋ")
        assertTrue(session.onBackspace())
        assertEquals("ㄅㄩ", session.previewReading)
        assertTrue(session.onBackspace())
        assertEquals("ㄅ", session.previewReading)
        assertEquals("ㄅ", host.lookedUp)
        session.type("ㄨˋ")
        assertEquals("ㄅㄨˋ", session.previewReading)
    }

    @Test
    fun backspaceLaterKeepsTheEarlierRepair() {
        val host = Host()
        val session = session(host = host)
        session.type("ㄒㄠㄌㄚ")
        assertEquals("ㄒㄠㄌㄚ", session.previewReading)
        assertEquals("ㄏㄠ ㄌㄚ", host.lookedUp)
        assertTrue(session.onBackspace())
        assertEquals("ㄒㄠㄌ", session.previewReading)
        assertEquals("ㄏㄠ ㄌ", host.lookedUp)
    }

    @Test
    fun aSyllableThatWasJoinedStaysJoinedWhileTheRestIsTyped() {
        val host = Host()
        val session = session(host = host)
        session.type("ㄋㄗㄏㄠ")
        val first = host.lastReading.first().body
        assertEquals("ㄋ and ㄗ are one syllable", 2, session.openSyllables)
        for (key in "ㄇㄌㄚ") {
            session.type(key.toString())
            assertEquals("after ㄋㄗㄏㄠ…$key", first, host.lastReading.first().body)
        }
        assertEquals("ㄋㄗㄏㄠㄇㄌㄚ", session.previewReading)
    }

    @Test
    fun switchOffLooksUpTheTypedKeys() {
        val host = Host()
        val session = session(enabled = { false }, host = host)
        session.type("ㄅㄩˋ")
        assertEquals("ㄅㄩˋ", session.previewReading)
        assertEquals("ㄅ ㄩˋ", host.lookedUp)
        assertTrue(session.onBackspace())
        assertEquals("ㄅㄩ", session.previewReading)
    }

    @Test
    fun spaceLooksUpTheRepairedReading() {
        val host = Host()
        val session = session(host = host)
        session.type("ㄊㄧㄤ")
        session.onSpace()
        assertEquals("ㄊㄧㄤ", session.previewReading)
        assertEquals("ㄊㄧㄢ", host.lookedUp)
    }

    @Test
    fun aRepairedReadingShowsWhatWasPressed() {
        val fixed = corrector.correct(chainOf("ㄅㄩˋㄋㄧ").readings(), closeLast = false)!!
        assertEquals(listOf("ㄅㄨˋ", "ㄋㄧ"), fixed.map { it.marked })
        assertEquals(listOf("ㄅㄩˋ", "ㄋㄧ"), fixed.map { it.shown })
        assertEquals("the text in the field ends with the typed keys", "好", withoutOpenReading("好ㄅㄩˋㄋㄧ", fixed))
    }
}

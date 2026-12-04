package com.fskeyboard.ime

import android.content.ContextWrapper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.candidate.CandidateController
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.engine.UnavailableZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.ZhuyinSpelling
import com.fskeyboard.ime.lingxi.LexiconRow
import com.fskeyboard.ime.lingxi.LingxiCensus
import com.fskeyboard.ime.lingxi.LingxiEngine
import com.fskeyboard.ime.lingxi.LingxiLm
import com.fskeyboard.ime.lingxi.LingxiSlot
import com.fskeyboard.ime.lingxi.LingxiTables
import com.fskeyboard.ime.lingxi.decodeLexicon
import com.fskeyboard.ime.lingxi.encodeLexicon
import com.fskeyboard.ime.rerank.CandidatePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * A debug APK that packages `lingxi/lexicon.merged` used to start neither engine.
 * Typing ㄓㄨ then had no Hanzi, and Enter wrote the bopomofo.
 */
class ZhuyinCandidateStartupTest {
    @Test
    fun mergedPackStillStartsLingxi() {
        val merged = zhuyinEnginesFor(mergedPack = true)
        assertFalse(merged.openChiaKey)
        assertTrue(merged.startLingxi)

        val plain = zhuyinEnginesFor(mergedPack = false)
        assertTrue(plain.openChiaKey)
        assertTrue(plain.startLingxi)
    }

    @Test
    fun zhuThroughTheControllerGainsHanziWhenLingxiPublishes() {
        val plan = zhuyinEnginesFor(mergedPack = true)
        assertTrue(plan.startLingxi)
        assertFalse(plan.openChiaKey)
        val slot = LingxiSlot()
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(slot, field, states)
        try {
            controller.onStartInput(false)
            type(controller, "ㄓㄨ")
            val before = states.last().candidates.candidates
            assertEquals("ㄓㄨ", states.last().preview)
            assertTrue(before.none { !it.literal && !it.completion })

            // Same order as LingxiRuntime: the engine is visible, then the service asks again.
            slot.engine = zhuEngine()
            controller.onLingxiResident()
            val after = states.last().candidates.candidates
            assertTrue(after.any { it.text == "豬" && !it.literal })

            val zhu = after.first { it.text == "豬" && !it.literal }
            controller.onCandidate(zhu)
            assertEquals("豬", field.toString())
            assertEquals("", states.last().preview)
        } finally {
            controller.close()
        }
    }

    private fun type(controller: CandidateController, glyphs: String) {
        val spelling = ZhuyinSpelling.keysOf(glyphs)
        for (index in glyphs.indices) {
            val key = spelling.getOrElse(index) { ' ' }
            controller.onKey(KeyAction.Bopomofo(glyphs[index].toString(), key))
        }
    }

    private fun zhuEngine(): LingxiEngine {
        val lexicon = decodeLexicon(
            encodeLexicon(
                listOf("ㄓㄨ"),
                listOf(LexiconRow(intArrayOf(0), "豬", 0.9f, 0)),
            ),
        )
        val lm = LingxiLm(
            byteArrayOf(),
            intArrayOf(0),
            floatArrayOf(),
            intArrayOf(0),
            byteArrayOf(),
            byteArrayOf(),
        )
        return LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), null)
    }

    private fun controller(
        lingxi: LingxiSlot,
        field: StringBuilder,
        states: MutableList<ImeUiState>,
    ): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit", "finishComposingText", "deleteSurroundingText" -> true
                "commitText" -> {
                    field.append(args?.get(0)?.toString().orEmpty())
                    true
                }
                "setComposingText" -> true
                "getTextBeforeCursor" -> ""
                "getSelectedText" -> null
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        return CandidateController(
            context = ContextWrapper(null),
            pipeline = CandidatePipeline(),
            connection = { connection },
            editorInfo = { EditorInfo() },
            onUi = { states.add(it) },
            post = { it.run() },
            // Merged pack: no ChiaKey session, so bopomofo is not swallowed.
            zhuyinEngine = UnavailableZhuyinEngine(ready = true),
            lingxi = lingxi,
        )
    }
}

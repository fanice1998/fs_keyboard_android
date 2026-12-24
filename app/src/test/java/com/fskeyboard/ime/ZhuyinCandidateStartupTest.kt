package com.fskeyboard.ime

import android.content.ContextWrapper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.candidate.CandidateController
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.ZhuyinSpelling
import com.fskeyboard.ime.selection.DecoderContract
import com.fskeyboard.ime.selection.open
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** The engine loads after the keyboard opens. A syllable typed meanwhile gains its Hanzi then. */
class ZhuyinCandidateStartupTest {
    @Test
    fun zhuThroughTheControllerGainsHanziWhenTheEngineIsReady() {
        val decoder = FeixueDecoder()
        val field = StringBuilder()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(decoder, field, states)
        try {
            controller.onStartInput(false)
            type(controller, "ㄓㄨ")
            val before = states.last().candidates.candidates
            assertEquals("ㄓㄨ", states.last().preview)
            assertTrue(before.none { !it.literal && !it.completion })

            decoder.open(DecoderContract.Words(listOf(DecoderContract.Word("豬", "ㄓㄨ")), mapOf("豬" to 0.01)))
            controller.onDecoderReady()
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

    private fun controller(
        decoder: FeixueDecoder,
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
            connection = { connection },
            editorInfo = { EditorInfo() },
            onUi = { states.add(it) },
            post = { it.run() },
            decoder = decoder,
        )
    }
}

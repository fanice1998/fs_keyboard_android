package com.fskeyboard.ime.trade

import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.ZhuyinLayout

/** Presses the keys of an example one after the other, at a pace the eye can follow. */
internal class ExampleTyping(
    private val postDelayed: (Runnable, Long) -> Unit,
    private val dropOpen: () -> Unit,
    private val type: (KeyAction.Bopomofo) -> Unit,
) : TryOut.Keyboard {
    private var playing = 0

    override fun play(glyphs: String) {
        val mine = ++playing
        val keys = glyphs.mapNotNull { KEYS[it.toString()] }
        val pace = if (keys.size > LONG) QUICK_MS else PACE_MS
        fun press(at: Int) {
            if (mine != playing || at == keys.size) return
            type(keys[at])
            postDelayed({ press(at + 1) }, pace)
        }
        val begin = Runnable {
            if (mine != playing) return@Runnable
            dropOpen()
            press(0)
        }
        postDelayed(begin, START_MS)
    }

    /** The keyboard goes away, or something else is typed. */
    fun stop() {
        playing++
    }

    private companion object {
        /** The field was just emptied, and the keyboard hears of that a moment later. */
        const val START_MS = 180L
        const val PACE_MS = 110L
        const val QUICK_MS = 60L
        const val LONG = 10
        val KEYS = ZhuyinLayout.rows.flatten().associate { it.label to KeyAction.Bopomofo(it.label, it.key) }
    }
}

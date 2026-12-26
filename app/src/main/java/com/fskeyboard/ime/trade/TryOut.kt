package com.fskeyboard.ime.trade

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * Where the page to try the trades on and the keyboard, which share a process, meet. The page types into a real
 * field with the real keyboard, and only asks what the reading is and what stands first. Main thread only.
 */
internal object TryOut {
    /** The page while it shows. */
    var page: Page? = null

    /** The keyboard while it is up. */
    var keyboard: Keyboard? = null

    fun interface Page {
        /** The open reading changed, or the words for it. [reading] is empty when nothing is open. */
        fun onRow(reading: List<SyllableReading>, first: String?)
    }

    fun interface Keyboard {
        /** Types [glyphs] one key after the other, as if they were pressed. */
        fun play(glyphs: String)
    }
}

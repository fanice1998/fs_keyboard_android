package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.NumberPad

internal data class CandidateUiState(
    val candidates: List<Candidate> = emptyList(),
    val message: String = "",
    /** Syllables still open. 0 keeps the accent on the first ordinary chip. */
    val openSyllables: Int = 0,
)

internal data class ImeUiState(
    val mode: KeyboardMode = KeyboardMode.ZHUYIN,
    /** The letter keyboard last used. */
    val base: KeyboardMode = KeyboardMode.ZHUYIN,
    /** Where the symbol and emoji pages return to: [base], or handwriting when they were opened there. */
    val home: KeyboardMode = base,
    val candidates: CandidateUiState = CandidateUiState(),
    val hasUnconfirmedText: Boolean = false,
    /** Digit-pad extras for [KeyboardMode.NUMBER]. Empty on every other keyboard. */
    val numberPad: NumberPad = NumberPad.NONE,
    /** Chosen Hanzi plus unfinished bopomofo. Underlined in the editor and shown in the bubble. */
    val preview: String = "",
    /** Characters of [preview] in front of the caret, while the user moved it inside. Null draws none. */
    val previewCaret: Int? = null,
    /** The keys type into the emoji search. [preview] is what is searched for. */
    val emojiSearch: Boolean = false,
)

/** Symbol pages keep the row clear. Zhuyin and Latin both show what was just looked up, and so does handwriting. */
internal fun shownCandidates(mode: KeyboardMode, candidates: List<Candidate>): List<Candidate> {
    return if (mode.isLetters || mode == KeyboardMode.HANDWRITING) candidates else emptyList()
}

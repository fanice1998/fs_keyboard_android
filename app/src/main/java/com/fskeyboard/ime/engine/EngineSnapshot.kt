package com.fskeyboard.ime.engine

import com.fskeyboard.ime.candidate.Candidate

/** What the composition shows: the text under the caret and the row above the keys. */
internal data class EngineSnapshot(
    val preedit: String = "",
    val composingPreview: String = "",
    val candidates: List<Candidate> = emptyList(),
    /** Milliseconds spent looking up candidates for this call. */
    val decodeMillis: Long = 0,
    /** The decoder already ordered this row. The user's rank steps leave it alone. */
    val rankLocked: Boolean = false,
)

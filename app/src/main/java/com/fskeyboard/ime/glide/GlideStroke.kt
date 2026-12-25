package com.fskeyboard.ime.glide

import com.fskeyboard.ime.keyboard.ShiftMode

/** What a finger drew over the letter keys, and where those keys were. On the English keyboard it is one word. */
internal class GlideStroke(
    val path: GlidePath,
    /** The middle of each letter key: a bopomofo glyph, or a lowercase letter. The unit is one key width. */
    val keys: Map<Char, Spot>,
    /** The path comes from the space bar, or ends on it. */
    val fromSpace: Boolean = false,
    val toSpace: Boolean = false,
    val shift: ShiftMode = ShiftMode.OFF,
)

package com.fskeyboard.ime.pet

import android.graphics.Path
import android.graphics.RectF

/** Something that lives on the space key. The keyboard tells it where the key is and what the fingers do. */
internal interface SpaceGuest {
    /**
     * The drawn [face] of the space key in pixels of the keyboard, with corners of [radius], or the
     * outline [shape] where they are not round. A null face means that there is no space key now.
     */
    fun onSpaceKey(face: RectF?, radius: Float, shape: Path?)

    /** Whether the space key looks pressed. */
    fun onSpaceHeld(held: Boolean)

    /** A finger came down at [x], from 0 at the left edge of the keyboard to 1 at the right one. */
    fun onFinger(x: Float, onSpace: Boolean)

    /** Whether the keys can be seen at all. A panel may take their place. */
    fun onKeysShown(shown: Boolean)
}

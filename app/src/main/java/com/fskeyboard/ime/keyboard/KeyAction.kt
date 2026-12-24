package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.ui.KeyKind
import com.fskeyboard.ime.ui.KeyLook

/**
 * [ZHUYIN] and [LATIN] are letter keyboards. [SYMBOLS] is the 123 page and
 * [SYMBOLS_MORE] the #+= page; both return to the letter keyboard they were opened from.
 * [NUMBER] is the digit pad. A field opens it from its input class. No key switches to it.
 * [HANDWRITING] stands beside the letter keyboards: the globe key and the system's keyboard
 * picker reach it. Its symbol and emoji pages return to it.
 */
internal enum class KeyboardMode {
    ZHUYIN,
    LATIN,
    SYMBOLS,
    SYMBOLS_MORE,
    NUMBER,
    EMOJI,
    HANDWRITING,
    ;

    val isLetters: Boolean
        get() = this == ZHUYIN || this == LATIN

    val isSymbols: Boolean
        get() = this == SYMBOLS || this == SYMBOLS_MORE
}

internal sealed interface KeyAction {
    /** A key that commits [value] as-is. Used by the Latin and symbol layouts. */
    data class Character(val value: Char) : KeyAction

    /**
     * A zhuyin key. [label] is the bopomofo glyph kept in the composition.
     * [key] is the ASCII position librime's speller accepts, and is never committed.
     * [nearby] is what [TouchModel] made of the touch that typed it, [label] included.
     * It no longer produces another reading and is not merged into the candidate row.
     * Empty when the key did not come from a touch.
     */
    data class Bopomofo(
        val label: String,
        val key: Char,
        val nearby: List<NearbyKey> = emptyList(),
    ) : KeyAction

    /** Chinese punctuation committed by the IME. It is not sent to Rime. */
    data class Punctuation(val text: String) : KeyAction

    data object Backspace : KeyAction
    data object Enter : KeyAction
    data object Space : KeyAction
    data object Shift : KeyAction
    data class SetMode(val mode: KeyboardMode) : KeyAction

    /** A tap on the globe key: the next of our keyboards, see [KeyboardSwitch]. */
    data object NextKeyboard : KeyAction

    /** A long press on the globe key: the list of our keyboards and the other input methods. */
    data object KeyboardList : KeyAction

    /** Wipes the strokes on the handwriting keyboard. */
    data object ClearInk : KeyAction

    /** A key of a panel, like the voice screen's. The panel handles it, it never reaches the text. */
    data class Panel(val name: String) : KeyAction

    /**
     * A computer key from a tap or a swipe on an English letter.
     * [repeating] is a held modifier sending its own key, instead of arming the next letter.
     * [shift] is the Latin shift Tab carries. Other computer keys leave it off.
     */
    data class Computer(
        val key: ComputerKey,
        val repeating: Boolean = false,
        val shift: ShiftMode = ShiftMode.OFF,
    ) : KeyAction
}

/** Tab carries the Latin shift the letter keys use. Other actions are unchanged. */
internal fun KeyAction.applyingShift(mode: ShiftMode): KeyAction {
    if (this is KeyAction.Computer && key == ComputerKey.TAB) return copy(shift = mode)
    return this
}

/** A letter or Tab spends a one-shot shift. Caps lock stays. */
internal fun KeyAction.consumesOneShotShift(): Boolean {
    return this is KeyAction.Character || (this is KeyAction.Computer && key == ComputerKey.TAB)
}

internal enum class KeyRole {
    NORMAL,
    MODIFIER,
    SPACE,
    ACTION,
    TONE,
}

/**
 * How a key names the keyboard it opens. These are signs in the script of that keyboard, like ABC, so
 * they are the same in every interface language.
 */
internal object KeyboardMark {
    const val ZHUYIN = "注音"
    const val ZHUYIN_SHORT = "注"

    fun short(mode: KeyboardMode): String = if (mode == KeyboardMode.ZHUYIN) ZHUYIN_SHORT else "En"
}

internal data class KeySpec(
    /** What the key says. A key with an [icon] draws that instead, and this is only its name. */
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val role: KeyRole = KeyRole.NORMAL,
    val highlighted: Boolean = false,
    val icon: KeyIcon? = null,
    val secondary: KeyAction? = null,
    /** Held while the finger stays down, instead of the tap action. */
    val holdKey: ComputerKey? = null,
    /** Computer keys reached by swiping this key. Empty keeps a normal tap. */
    val swipes: Map<SwipeDirection, ComputerKey> = emptyMap(),
    /** Swipe actions that are not computer keys, such as switching language. */
    val extraSwipes: Map<SwipeDirection, KeyAction> = emptyMap(),
    /**
     * When set, the key face is split by a real diagonal line from top-left to
     * bottom-right: [first] is drawn small in the upper-left triangle, [second]
     * in the lower-right triangle, and the main [label] is not drawn.
     */
    val diagonal: Pair<String, String>? = null,
    /** A string resource drawn in place of [label], for a word that follows the interface language. 0 is none. */
    val words: Int = 0,
)

internal fun KeySpec.swipeAction(direction: SwipeDirection): KeyAction? {
    extraSwipes[direction]?.let { return it }
    return swipes[direction]?.let { KeyAction.Computer(it) }
}

internal fun KeySpec.swipeLabels(): Map<SwipeDirection, String> {
    val labels = linkedMapOf<SwipeDirection, String>()
    for ((direction, key) in swipes) labels[direction] = key.label
    for ((direction, action) in extraSwipes) {
        val text = when (action) {
            is KeyAction.Computer -> action.key.label
            is KeyAction.SetMode -> KeyboardMark.short(action.mode)
            is KeyAction.Punctuation -> action.text
            is KeyAction.Character -> action.value.toString()
            else -> null
        }
        if (text != null) labels[direction] = text
    }
    return labels
}

internal data class KeyRow(
    val keys: List<KeySpec>,
    /** Empty key-widths before the first key. */
    val leading: Float = 0f,
    /** Empty key-widths after the last key. */
    val trailing: Float = 0f,
    /**
     * Empty key-widths before [splitAt], so a landscape row can sit in two
     * clusters. 0 keeps the keys in one run.
     */
    val splitGap: Float = 0f,
    val splitAt: Int = 0,
    /**
     * Landscape cells. Each key starts at [splitX] cells from the outer edge of
     * its own half and is [splitW] cells wide. A half is [splitSpan] cells, and
     * one cell is [splitScale] zhuyin cells. Empty rows stretch across the screen.
     */
    val splitX: List<Float> = emptyList(),
    val splitW: List<Float> = emptyList(),
    val splitSpan: Float = 0f,
    val splitScale: Float = 1f,
)

/** The kind of this key for the joined layout. Function keys, space and enter stand alone. */
internal fun KeySpec.keyKind(): KeyKind {
    val act = action
    return when {
        role == KeyRole.SPACE || act == KeyAction.Space -> KeyKind.SPACE
        act == KeyAction.Enter -> KeyKind.ENTER
        role == KeyRole.TONE -> KeyKind.TONE
        act is KeyAction.Bopomofo -> KeyLook.bopomofoKind(act.label)
        act is KeyAction.Character -> KeyLook.characterKind(act.value)
        act is KeyAction.Punctuation -> KeyKind.SYMBOL
        else -> KeyKind.FUNCTION
    }
}

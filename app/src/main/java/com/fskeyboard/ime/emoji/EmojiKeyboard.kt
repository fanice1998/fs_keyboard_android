package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.SplitLayout

/**
 * Category shown when the emoji keyboard opens.
 * Index 0 is history. An empty history page has no emoji, so the keyboard
 * opens on the first catalog category. [categoryCount] includes history.
 */
internal fun emojiOpeningCategory(historyEmpty: Boolean, categoryCount: Int): Int {
    if (categoryCount <= 0) return 0
    val preferred = if (historyEmpty) 1 else 0
    return preferred.coerceAtMost(categoryCount - 1)
}

/**
 * Pixel height of the emoji surface. Same helper and row count as the letter
 * keyboard's key area: [KeyboardHeight.FALLBACK_ROW_COUNT] is the zhuyin
 * keyboard (four phonetic rows plus the bottom row). The emoji count is not
 * an input, so the surface does not grow as the grid gets longer.
 */
internal fun emojiKeyboardHeightPx(rowDp: Int, density: Float): Int =
    KeyboardHeight.keyAreaHeightPx(
        rowCount = KeyboardHeight.FALLBACK_ROW_COUNT,
        rowDp = rowDp,
        density = density,
    )

/**
 * Pixel height of the emoji panel. Portrait keeps [emojiKeyboardHeightPx].
 * Landscape follows the landscape zhuyin keys minus the candidate bar.
 */
internal fun panelHeightPx(
    landscape: Boolean,
    rowDp: Int,
    landscapeRowDp: Int,
    screenHeightPx: Int,
    density: Float,
): Int {
    if (!landscape) return emojiKeyboardHeightPx(rowDp, density)
    val dp = SplitLayout.panelDp(screenHeightPx / density, KeyboardHeight.clampLandscape(landscapeRowDp).toFloat())
    return (dp * density).toInt().coerceAtLeast(1)
}

/**
 * Height of the key row under the emoji: one row of the keyboard this panel replaces, so Enter stays
 * where it was. The landscape panel has the candidate bar above it, and four rows, like handwriting.
 */
internal fun emojiKeyRowPx(panelPx: Int, landscape: Boolean): Int =
    panelPx / if (landscape) LANDSCAPE_ROWS else KeyboardHeight.FALLBACK_ROW_COUNT

private const val LANDSCAPE_ROWS = 4

/** Eight emoji across on an upright phone. Anything wider gets more of them instead of larger ones. */
internal fun emojiColumns(widthPx: Int, density: Float): Int {
    val widthDp = widthPx / density
    return if (widthDp < WIDE_DP) PHONE_COLUMNS else (widthDp / WIDE_CELL_DP).toInt()
}

private const val PHONE_COLUMNS = 8
private const val WIDE_DP = 560f
private const val WIDE_CELL_DP = 44f

/** The picture on a category's tab. */
internal fun emojiTabIcon(id: String): KeyIcon = when (id) {
    EmojiCatalog.HISTORY_ID -> KeyIcon.CLOCK
    "Smileys" -> KeyIcon.SMILE
    "Gestures" -> KeyIcon.THUMB
    "People" -> KeyIcon.PERSON
    "Animals" -> KeyIcon.PAW
    "Food" -> KeyIcon.FOOD
    "Activities" -> KeyIcon.TROPHY
    "Objects" -> KeyIcon.BULB
    "Symbols" -> KeyIcon.HEART
    "Travel" -> KeyIcon.CAR
    "Flags" -> KeyIcon.FLAG
    else -> KeyIcon.SYMBOLS
}

/** What a category is called, for a screen reader. */
internal fun emojiTabName(id: String): Int = when (id) {
    EmojiCatalog.HISTORY_ID -> R.string.emoji_tab_history
    "Smileys" -> R.string.emoji_tab_smileys
    "Gestures" -> R.string.emoji_tab_gestures
    "People" -> R.string.emoji_tab_people
    "Animals" -> R.string.emoji_tab_animals
    "Food" -> R.string.emoji_tab_food
    "Activities" -> R.string.emoji_tab_activities
    "Objects" -> R.string.emoji_tab_objects
    "Symbols" -> R.string.emoji_tab_symbols
    "Travel" -> R.string.emoji_tab_travel
    "Flags" -> R.string.emoji_tab_flags
    else -> R.string.emoji_tab_symbols
}

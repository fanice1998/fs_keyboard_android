package com.fskeyboard.ime.keyboard

/**
 * The letter keys while they type into the emoji search. Symbols find no emoji, so the key to them is
 * the way back to the emoji. The usual emoji key makes room for the space bar.
 */
internal fun emojiSearchRows(rows: List<KeyRow>): List<KeyRow> = rows.map { row ->
    val symbols = row.keys.indexOfFirst { it.opens(KeyboardMode.SYMBOLS) }
    if (symbols < 0) return@map row
    val back = KeySpec("emoji", KeyAction.SetMode(KeyboardMode.EMOJI), role = KeyRole.ACTION, icon = KeyIcon.SMILE)
    val emoji = row.keys.indexOfFirst { it.opens(KeyboardMode.EMOJI) }
    val swapped = row.copy(
        keys = row.keys.mapIndexed { index, key -> if (index == symbols) back.copy(weight = key.weight) else key },
    )
    val space = emoji + 1
    if (emoji < 0 || swapped.keys.getOrNull(space)?.role != KeyRole.SPACE) swapped else swapped.withoutKeyBefore(space)
}

private fun KeySpec.opens(mode: KeyboardMode): Boolean = (action as? KeyAction.SetMode)?.mode == mode

/** Drops the key before [space] and gives the space bar its place as well. */
private fun KeyRow.withoutKeyBefore(space: Int): KeyRow {
    val gone = space - 1
    fun <T> List<T>.without(index: Int) = filterIndexed { at, _ -> at != index }
    return copy(
        keys = keys.mapIndexed { index, key -> if (index == space) key.copy(weight = key.weight + keys[gone].weight) else key }
            .without(gone),
        splitAt = if (splitAt > gone) splitAt - 1 else splitAt,
        // A landscape cell keeps its left edge, so the space bar starts where the key was.
        splitX = if (splitX.isEmpty()) splitX else splitX.without(space),
        splitW = if (splitW.isEmpty()) {
            splitW
        } else {
            splitW.mapIndexed { index, width -> if (index == space) width + splitW[gone] else width }.without(gone)
        },
    )
}

package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.KeyboardMode

/**
 * Landscape modes with two key groups put the composition and the candidates
 * in the blank between them. Number, emoji and handwriting have no such blank
 * and keep the bar above the keys. Portrait always keeps the bar.
 */
internal fun usesCenterCandidates(landscape: Boolean, mode: KeyboardMode): Boolean {
    if (!landscape) return false
    return mode == KeyboardMode.ZHUYIN || mode == KeyboardMode.LATIN || mode.isSymbols
}

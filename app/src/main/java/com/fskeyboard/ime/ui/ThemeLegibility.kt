package com.fskeyboard.ime.ui

/**
 * Checks and repairs text contrast for one side of a theme. Pure functions, no Android types.
 *
 * The background is described by [backgroundSamples]: its darkest and lightest colors. A solid
 * background gives one, a gradient two, a picture the 2nd and 98th percentile of its brightness.
 * Reporting never blocks anything. [fix] is for a button the editor offers.
 */
internal object ThemeLegibility {
    const val THRESHOLD = 4.5

    private const val DARK_TEXT = 0xFF111111.toInt()
    private const val LIGHT_TEXT = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    /** Worst contrast over key labels (normal and function keys) and the space key's hint. */
    fun keys(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double {
        val side = spec.side(night)
        val behind = dimmed(spec.shape, side, night, backgroundSamples)
        return worstKeys(side, spec.shape, behind)
    }

    /** Worst contrast over the candidate text on the selected and the unselected face. */
    fun candidates(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double {
        val side = spec.side(night)
        val behind = candidateBehind(spec.shape, side, dimmed(spec.shape, side, night, backgroundSamples))
        return worstCandidates(side, spec.shape, behind)
    }

    /**
     * Returns [spec] itself when both groups already pass. Otherwise, for each failing group:
     * lower the see-through share by 2 at a time, then switch the text to #111111 or white (pure
     * black on the few mid tones where neither is enough), then move the function key (or selected
     * chip) face away from the text. Always ends passing.
     */
    fun fix(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): ThemeSpec {
        var next = spec
        if (keys(next, night, backgroundSamples) < THRESHOLD) next = fixKeys(next, night, backgroundSamples)
        if (candidates(next, night, backgroundSamples) < THRESHOLD) {
            next = fixCandidates(next, night, backgroundSamples)
        }
        return next
    }

    /**
     * Bare keys have no face, so the text sits straight on the background. Pick the text color
     * that reads best. If a busy picture still fails, wash it out a step at a time. A plain color
     * or gradient is moved away from the text instead.
     */
    private fun fixBare(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        fun withText(base: ThemeSpec, text: Int): ThemeSpec {
            val side = base.side(night)
            return withSide(base, night, side.copy(label = text, spaceLabel = text))
        }
        fun best(base: ThemeSpec, behind: List<Int>): Int =
            listOf(DARK_TEXT, LIGHT_TEXT, BLACK).maxByOrNull { keys(withText(base, it), night, behind) } ?: DARK_TEXT
        var next = withText(spec, best(spec, samples))
        if (keys(next, night, samples) >= THRESHOLD) return next
        if (next.shape.backgroundKind == BackgroundKind.IMAGE) {
            while (next.shape.dimPercent < MAX_DIM && keys(next, night, samples) < THRESHOLD) {
                val more = (next.shape.dimPercent + 2).coerceAtMost(MAX_DIM)
                next = next.copy(shape = next.shape.copy(dimPercent = more))
                next = withText(next, best(next, samples))
            }
            return next
        }
        val text = next.side(night).label
        val target = if (text == LIGHT_TEXT) BLACK else LIGHT_TEXT
        val from = next.side(night)
        for (step in 1..STEPS) {
            val t = step.toFloat() / STEPS
            val side = from.copy(
                background = mix(from.background.solidColor(), target, t),
                backgroundEnd = mix(from.backgroundEnd.solidColor(), target, t),
            )
            val moved = withSide(next, night, side)
            val behind = samples.map { mix(it.solidColor(), target, t) }
            if (keys(moved, night, behind) >= THRESHOLD || step == STEPS) return moved
        }
        return next
    }

    private const val MAX_DIM = 80

    private fun fixKeys(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        if (spec.shape.keyLayout == KeyLayout.BARE) return fixBare(spec, night, samples)
        var next = spec
        // A bottom-edge or cap key has an opaque face already, so lowering the share changes nothing.
        if (!opaqueFace(next.shape)) {
            while (next.shape.keyThroughPercent > 0 && keys(next, night, samples) < THRESHOLD) {
                val lower = (next.shape.keyThroughPercent - 2).coerceAtLeast(0)
                next = next.copy(shape = next.shape.copy(keyThroughPercent = lower))
            }
        }
        // Gloss lightens the top of a key and darkens the bottom, so it can hide either kind of text.
        while (gloss(next.shape) > 0 && keys(next, night, samples) < THRESHOLD) {
            val lower = (next.shape.keyGlossPercent - 5).coerceAtLeast(0)
            next = next.copy(shape = next.shape.copy(keyGlossPercent = lower))
        }
        if (keys(next, night, samples) >= THRESHOLD) return next
        val side = next.side(night)
        // Only the space key's hint fails: give it the label color and keep the chosen label.
        val hintOnly = withSide(next, night, side.copy(spaceLabel = side.label))
        if (keys(hintOnly, night, samples) >= THRESHOLD) return hintOnly
        val text = betterText(side.key)
        next = withSide(next, night, side.copy(label = text, spaceLabel = text))
        if (keys(next, night, samples) >= THRESHOLD) return next
        val away = if (text == LIGHT_TEXT) BLACK else LIGHT_TEXT
        val base = next
        val action = awayFrom(base.side(night).keyAction, away) { face ->
            keys(withSide(base, night, base.side(night).copy(keyAction = face)), night, samples)
        }
        return withSide(base, night, base.side(night).copy(keyAction = action))
    }

    private fun fixCandidates(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        var next = spec
        while (next.shape.candidateThroughPercent > 0 && candidates(next, night, samples) < THRESHOLD) {
            val lower = (next.shape.candidateThroughPercent - 2).coerceAtLeast(0)
            next = next.copy(shape = next.shape.copy(candidateThroughPercent = lower))
        }
        if (candidates(next, night, samples) >= THRESHOLD) return next
        val side = next.side(night)
        val text = betterText(side.candidateUnselected)
        next = withSide(next, night, side.copy(candidateText = text))
        if (candidates(next, night, samples) >= THRESHOLD) return next
        val away = if (text == LIGHT_TEXT) BLACK else LIGHT_TEXT
        val base = next
        val selected = awayFrom(base.side(night).candidateSelected, away) { face ->
            candidates(withSide(base, night, base.side(night).copy(candidateSelected = face)), night, samples)
        }
        return withSide(base, night, base.side(night).copy(candidateSelected = selected))
    }

    /** Moves [start] toward [target] a step at a time until [score] passes. The last step is [target]. */
    private fun awayFrom(start: Int, target: Int, score: (Int) -> Double): Int {
        for (step in 1..STEPS) {
            val face = mix(start, target, step.toFloat() / STEPS)
            if (score(face) >= THRESHOLD) return face
        }
        return target
    }

    private const val STEPS = 20

    /** On some mid tones neither #111111 nor white reaches the threshold. Pure black does. */
    private fun betterText(face: Int): Int {
        val text = if (contrastRatio(DARK_TEXT, face) >= contrastRatio(LIGHT_TEXT, face)) DARK_TEXT else LIGHT_TEXT
        return if (contrastRatio(text, face) >= THRESHOLD) text else BLACK
    }

    private fun withSide(spec: ThemeSpec, night: Boolean, side: ThemeSide): ThemeSpec =
        if (night) spec.copy(dark = side) else spec.copy(light = side)

    /** The samples after the wash [ThemeBackdropDrawable] puts on a picture: white by day, black by night. */
    private fun dimmed(shape: ThemeShape, side: ThemeSide, night: Boolean, samples: List<Int>): List<Int> {
        val dim = if (shape.backgroundKind == BackgroundKind.IMAGE) shape.dimPercent.coerceIn(0, 80) / 100f else 0f
        val wash = if (night) BLACK else LIGHT_TEXT
        return samples.ifEmpty { listOf(side.background) }.map { mix(it.solidColor(), wash, dim) }
    }

    private fun candidateBehind(shape: ThemeShape, side: ThemeSide, background: List<Int>): List<Int> {
        val clear = shape.backgroundKind != BackgroundKind.SOLID && !shape.candidateBarOwn
        return if (clear) background else listOf(side.candidateBar.solidColor())
    }

    private fun worstKeys(side: ThemeSide, shape: ThemeShape, behind: List<Int>): Double {
        val through = if (opaqueFace(shape)) 0 else shape.keyThroughPercent.coerceIn(0, 80)
        val bare = shape.keyLayout == KeyLayout.BARE
        var worst = Double.MAX_VALUE
        for (back in behind) {
            // Bare keys have no face: the text is on the background itself.
            val key = if (bare) back else showThrough(side.key, back, through)
            val action = if (bare) back else showThrough(side.keyAction, back, through)
            for (face in KeyLook.glossed(key, gloss(shape))) {
                worst = minOf(
                    worst,
                    contrastRatio(side.label.solidColor(), face),
                    contrastRatio(side.spaceLabel.solidColor(), face),
                )
            }
            for (face in KeyLook.glossed(action, gloss(shape))) {
                worst = minOf(worst, contrastRatio(side.label.solidColor(), face))
            }
        }
        return worst
    }

    /** The gloss that is drawn. Joined, grid and bare keys have none. */
    private fun gloss(shape: ThemeShape): Int =
        if (shape.keyLayout == KeyLayout.SPLIT || shape.keyLayout == KeyLayout.CAP) {
            shape.keyGlossPercent.coerceIn(0, 100)
        } else {
            0
        }

    private fun opaqueFace(shape: ThemeShape): Boolean =
        shape.effectiveBorder == KeyBorderStyle.BOTTOM || shape.keyLayout == KeyLayout.CAP

    private fun worstCandidates(side: ThemeSide, shape: ThemeShape, behind: List<Int>): Double {
        val through = shape.candidateThroughPercent.coerceIn(0, 80)
        val text = side.candidateText.solidColor()
        var worst = contrastRatio(text, side.candidateSelected.solidColor())
        for (back in behind) {
            worst = minOf(worst, contrastRatio(text, showThrough(side.candidateUnselected, back, through)))
        }
        return worst
    }

    /** A face that lets [percent] of [behind] show. The face itself is opaque. */
    private fun showThrough(face: Int, behind: Int, percent: Int): Int =
        mix(face.solidColor(), behind, percent / 100f)

    private fun Int.solidColor(): Int = this or BLACK
}

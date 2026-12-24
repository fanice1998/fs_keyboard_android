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
    fun keys(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double =
        minOf(baseKeys(spec, night, backgroundSamples), ownKeys(spec, night, backgroundSamples))

    /** The key labels every theme has: normal keys, function keys and the space hint. */
    private fun baseKeys(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double {
        val side = spec.side(night)
        val behind = dimmed(spec.shape, side, night, backgroundSamples)
        return worstKeys(side, spec.shape, behind)
    }

    /** Worst contrast over the colors some keys carry apart: own text and faces, and the zones. */
    private fun ownKeys(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double {
        val side = spec.side(night)
        val behind = dimmed(spec.shape, side, night, backgroundSamples)
        var worst = Double.MAX_VALUE
        for (slot in OwnSlot.values()) worst = minOf(worst, slotScore(slot, side, spec.shape, behind, night))
        return worst
    }

    /** Worst contrast over the candidate text on the selected and the unselected face. */
    fun candidates(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): Double {
        val side = spec.side(night)
        val behind = candidateBehind(spec.shape, side, dimmed(spec.shape, side, night, backgroundSamples))
        return minOf(worstCandidates(side, spec.shape, behind), bubble(spec, night))
    }

    /** Contrast of the reading bubble's own text on its own face. Not checked while it follows the candidates. */
    private fun bubble(spec: ThemeSpec, night: Boolean): Double {
        if (!spec.shape.bubbleOwn || spec.shape.readingPlace != ReadingPlace.BUBBLE) return Double.MAX_VALUE
        val side = spec.side(night)
        return contrastRatio(side.bubbleText.solidColor(), side.bubbleFill.solidColor())
    }

    /**
     * Returns [spec] itself when both groups already pass. Otherwise, for each failing group:
     * lower the see-through share by 2 at a time, then switch the text to #111111 or white (pure
     * black on the few mid tones where neither is enough), then move the function key (or selected
     * chip) face away from the text. Always ends passing.
     */
    fun fix(spec: ThemeSpec, night: Boolean, backgroundSamples: List<Int>): ThemeSpec {
        var next = spec
        // Fixing the own colors can lower the see-through share, and that moves the plain keys,
        // so the two passes take turns until both hold.
        for (round in 0 until MAX_ROUNDS) {
            val samples = samplesFor(next, night, backgroundSamples)
            if (baseKeys(next, night, samples) < THRESHOLD) next = fixKeys(next, night, samples)
            val now = samplesFor(next, night, backgroundSamples)
            if (ownKeys(next, night, now) < THRESHOLD) next = fixOwn(next, night, now)
            if (keys(next, night, samplesFor(next, night, backgroundSamples)) >= THRESHOLD) break
        }
        if (bubble(next, night) < THRESHOLD) {
            val side = next.side(night)
            next = withSide(next, night, side.copy(bubbleText = betterText(side.bubbleFill.solidColor())))
        }
        if (candidates(next, night, backgroundSamples) < THRESHOLD) {
            next = fixCandidates(next, night, backgroundSamples)
        }
        return next
    }

    /** Bare keys sit on the background, which fixing may have moved. A picture keeps its samples. */
    private fun samplesFor(spec: ThemeSpec, night: Boolean, given: List<Int>): List<Int> {
        if (spec.shape.keyLayout != KeyLayout.BARE || spec.shape.backgroundKind == BackgroundKind.IMAGE) return given
        val side = spec.side(night)
        val plain = if (spec.shape.backgroundKind == BackgroundKind.SOLID) {
            listOf(side.background)
        } else {
            listOf(side.background, side.backgroundEnd)
        }
        return BackgroundPatterns.withPattern(plain, spec.shape, side)
    }

    private const val MAX_ROUNDS = 4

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
            listOf(DARK_TEXT, LIGHT_TEXT, BLACK).maxByOrNull { baseKeys(withText(base, it), night, behind) } ?: DARK_TEXT
        var next = withText(spec, best(spec, samples))
        if (baseKeys(next, night, samples) >= THRESHOLD) return next
        if (next.shape.backgroundKind == BackgroundKind.IMAGE) {
            while (next.shape.dimPercent < MAX_DIM && baseKeys(next, night, samples) < THRESHOLD) {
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
            if (baseKeys(moved, night, behind) >= THRESHOLD || step == STEPS) return moved
        }
        return next
    }

    private const val MAX_DIM = 80

    private fun fixKeys(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        if (spec.shape.keyLayout == KeyLayout.BARE) return fixBare(spec, night, samples)
        var next = spec
        // A bottom-edge or cap key has an opaque face already, so lowering the share changes nothing.
        if (!opaqueFace(next.shape)) {
            while (next.shape.keyThroughPercent > 0 && baseKeys(next, night, samples) < THRESHOLD) {
                val lower = (next.shape.keyThroughPercent - 2).coerceAtLeast(0)
                next = next.copy(shape = next.shape.copy(keyThroughPercent = lower))
            }
        }
        // Gloss lightens the top of a key and darkens the bottom, so it can hide either kind of text.
        while (gloss(next.shape) > 0 && baseKeys(next, night, samples) < THRESHOLD) {
            val lower = (next.shape.keyGlossPercent - 5).coerceAtLeast(0)
            next = next.copy(shape = next.shape.copy(keyGlossPercent = lower))
        }
        if (baseKeys(next, night, samples) >= THRESHOLD) return next
        val side = next.side(night)
        // Only the space key's hint fails: give it the label color and keep the chosen label.
        val hintOnly = withSide(next, night, side.copy(spaceLabel = side.label))
        if (baseKeys(hintOnly, night, samples) >= THRESHOLD) return hintOnly
        val text = betterText(side.key)
        next = withSide(next, night, side.copy(label = text, spaceLabel = text))
        if (baseKeys(next, night, samples) >= THRESHOLD) return next
        val away = if (text == LIGHT_TEXT) BLACK else LIGHT_TEXT
        val base = next
        val action = awayFrom(base.side(night).keyAction, away) { face ->
            baseKeys(withSide(base, night, base.side(night).copy(keyAction = face)), night, samples)
        }
        return withSide(base, night, base.side(night).copy(keyAction = action))
    }

    /**
     * Moves each failing own color on its own. It goes toward black or white, whichever reads
     * better, a step at a time so the hue stays. Pure black or white comes last. Only when that is
     * not enough does it ease the gloss, and then the see-through share, as the plain keys do.
     */
    private fun fixOwn(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        var next = spec
        for (slot in OwnSlot.values()) {
            fun score(s: ThemeSpec): Double {
                val side = s.side(night)
                return slotScore(slot, side, s.shape, dimmed(s.shape, side, night, samples), night)
            }
            fun recolored(base: ThemeSpec, color: Int): ThemeSpec =
                withSide(base, night, slotWrite(slot, base.side(night), color))
            var tries = 0
            while (score(next) < THRESHOLD && tries < MAX_OWN_TRIES) {
                tries++
                val base = next
                val toBlack = score(recolored(base, BLACK))
                val toWhite = score(recolored(base, LIGHT_TEXT))
                val target = if (toBlack >= toWhite) BLACK else LIGHT_TEXT
                next = recolored(base, awayFrom(slotColor(slot, base.side(night)), target) { color -> score(recolored(base, color)) })
                if (score(next) >= THRESHOLD) break
                if (zoneOf(slot) >= 0 && next.shape.zoneMode == ZoneMode.KEY) {
                    // A zone that colors the whole key can sit on a key face that already hides the
                    // text. Move that face away from the text as well.
                    val side = next.side(night)
                    val ink = slotInk(slot, side, next.shape)
                    // One of the two always passes, also for a text of middle brightness.
                    val away = if (contrastRatio(ink, BLACK) >= contrastRatio(ink, LIGHT_TEXT)) BLACK else LIGHT_TEXT
                    val keyBase = next
                    val face = awayFrom(side.key, away) { color ->
                        score(withSide(keyBase, night, keyBase.side(night).copy(key = color)))
                    }
                    next = withSide(keyBase, night, keyBase.side(night).copy(key = face))
                    if (score(next) >= THRESHOLD) break
                    val zoneBase = next
                    next = recolored(
                        zoneBase,
                        awayFrom(slotColor(slot, zoneBase.side(night)), away) { color -> score(recolored(zoneBase, color)) },
                    )
                    if (score(next) >= THRESHOLD) break
                }
                // The gloss lightens and darkens the face, so even the best text can fail on it.
                if (gloss(next.shape) > 0) {
                    val lower = (next.shape.keyGlossPercent - 5).coerceAtLeast(0)
                    next = next.copy(shape = next.shape.copy(keyGlossPercent = lower))
                } else if (!opaqueFace(next.shape) && next.shape.keyThroughPercent > 0) {
                    // Like the plain keys: a face that shows less of what is behind it reads better.
                    val lower = (next.shape.keyThroughPercent - 2).coerceAtLeast(0)
                    next = next.copy(shape = next.shape.copy(keyThroughPercent = lower))
                } else {
                    break
                }
            }
        }
        return next
    }

    private const val MAX_OWN_TRIES = 90

    private fun fixCandidates(spec: ThemeSpec, night: Boolean, samples: List<Int>): ThemeSpec {
        var next = spec
        if (next.shape.candidateStyle != CandidateStyle.CHIP) {
            val behind = candidateBehind(next.shape, next.side(night), dimmed(next.shape, next.side(night), night, samples))
            // The best of the three inks over every color the text can sit on.
            val ink = listOf(DARK_TEXT, LIGHT_TEXT, BLACK).maxByOrNull { c ->
                behind.minOf { contrastRatio(c, it.solidColor()) }
            } ?: DARK_TEXT
            next = withSide(next, night, next.side(night).copy(candidateText = ink))
            if (candidates(next, night, samples) >= THRESHOLD) return next
            // A gradient or picture can have no single ink that works. Give the text its own face.
            next = next.copy(shape = next.shape.copy(candidateStyle = CandidateStyle.CHIP))
        }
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
        val clear = shape.hasBackdrop && !shape.candidateBarOwn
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
                worst = minOf(worst, contrastRatio(side.label.solidColor(), face))
                // A space key with its own face and text is checked with the own colors.
                if (!shape.spaceOwn) worst = minOf(worst, contrastRatio(side.spaceLabel.solidColor(), face))
            }
            if (!shape.actionLabelOwn) {
                for (face in KeyLook.glossed(action, gloss(shape))) {
                    worst = minOf(worst, contrastRatio(side.label.solidColor(), face))
                }
            }
        }
        return worst
    }

    /** The own colors that are checked and repaired one by one. */
    private enum class OwnSlot { ACTION_LABEL, TONE_LABEL, SPACE_LABEL, ENTER_LABEL, ZONE_INITIAL, ZONE_MEDIAL, ZONE_FINAL, ZONE_TONE }

    private fun slotColor(slot: OwnSlot, side: ThemeSide): Int = when (slot) {
        OwnSlot.ACTION_LABEL -> side.actionLabel
        OwnSlot.TONE_LABEL -> side.toneLabel
        OwnSlot.SPACE_LABEL -> side.spaceLabel
        OwnSlot.ENTER_LABEL -> side.enterLabel
        OwnSlot.ZONE_INITIAL -> side.zoneInitial
        OwnSlot.ZONE_MEDIAL -> side.zoneMedial
        OwnSlot.ZONE_FINAL -> side.zoneFinal
        OwnSlot.ZONE_TONE -> side.zoneTone
    }

    private fun slotWrite(slot: OwnSlot, side: ThemeSide, color: Int): ThemeSide = when (slot) {
        OwnSlot.ACTION_LABEL -> side.copy(actionLabel = color)
        OwnSlot.TONE_LABEL -> side.copy(toneLabel = color)
        OwnSlot.SPACE_LABEL -> side.copy(spaceLabel = color)
        OwnSlot.ENTER_LABEL -> side.copy(enterLabel = color)
        OwnSlot.ZONE_INITIAL -> side.copy(zoneInitial = color)
        OwnSlot.ZONE_MEDIAL -> side.copy(zoneMedial = color)
        OwnSlot.ZONE_FINAL -> side.copy(zoneFinal = color)
        OwnSlot.ZONE_TONE -> side.copy(zoneTone = color)
    }

    /** The text color the slot's score is measured with. A zone that colors the key keeps the label. */
    private fun slotInk(slot: OwnSlot, side: ThemeSide, shape: ThemeShape): Int =
        if (zoneOf(slot) >= 0 && shape.zoneMode == ZoneMode.KEY) side.label.solidColor() else slotColor(slot, side).solidColor()

    private fun zoneOf(slot: OwnSlot): Int = when (slot) {
        OwnSlot.ZONE_INITIAL -> 0
        OwnSlot.ZONE_MEDIAL -> 1
        OwnSlot.ZONE_FINAL -> 2
        OwnSlot.ZONE_TONE -> 3
        else -> -1
    }

    /**
     * The contrast of one own color against what it is drawn on. [Double.MAX_VALUE] when the
     * theme does not draw it. The text of a face that is its own is checked on that face; a zone
     * in label mode is checked on the key face; a zone in key mode puts the label on the blend.
     */
    private fun slotScore(slot: OwnSlot, side: ThemeSide, shape: ThemeShape, behind: List<Int>, night: Boolean): Double {
        val zone = zoneOf(slot)
        val active = when (slot) {
            OwnSlot.ACTION_LABEL -> shape.actionLabelOwn
            OwnSlot.TONE_LABEL -> shape.toneOwn
            OwnSlot.SPACE_LABEL -> shape.spaceOwn
            OwnSlot.ENTER_LABEL -> shape.enterOwn
            // The tone zone gives way to the tone key's own colors.
            OwnSlot.ZONE_TONE -> shape.zoneMode != ZoneMode.OFF && !shape.toneOwn
            else -> shape.zoneMode != ZoneMode.OFF
        }
        if (!active) return Double.MAX_VALUE
        val through = if (opaqueFace(shape)) 0 else shape.keyThroughPercent.coerceIn(0, 80)
        val bare = shape.keyLayout == KeyLayout.BARE
        var worst = Double.MAX_VALUE
        for (back in behind) {
            val ink: Int
            val face: Int
            when (slot) {
                OwnSlot.ACTION_LABEL -> {
                    ink = side.actionLabel
                    face = if (bare) back else showThrough(side.keyAction, back, through)
                }
                OwnSlot.TONE_LABEL -> {
                    ink = side.toneLabel
                    face = showThrough(side.toneKey, back, through)
                }
                OwnSlot.SPACE_LABEL -> {
                    ink = side.spaceLabel
                    face = showThrough(side.spaceKey, back, through)
                }
                OwnSlot.ENTER_LABEL -> {
                    ink = side.enterLabel
                    face = showThrough(side.enterKey, back, through)
                }
                else -> if (shape.zoneMode == ZoneMode.KEY) {
                    ink = side.label
                    face = showThrough(KeyColoring.zoneBlend(side, zone, night), back, through)
                } else {
                    ink = slotColor(slot, side)
                    face = if (bare) back else showThrough(side.key, back, through)
                }
            }
            // Bare keys draw no gloss, and the layouts with a gloss draw it on the face.
            for (shown in KeyLook.glossed(face, gloss(shape))) {
                worst = minOf(worst, contrastRatio(ink.solidColor(), shown))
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
        if (shape.candidateStyle != CandidateStyle.CHIP) {
            // No face under the text: it sits straight on the bar, or on what shows through it.
            // The line under a chosen word is an accent, not text, so only the text is checked.
            val ink = side.candidateText.solidColor()
            return behind.minOf { contrastRatio(ink, it.solidColor()) }
        }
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

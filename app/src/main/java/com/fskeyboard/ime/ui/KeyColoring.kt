package com.fskeyboard.ime.ui

/** How the zhuyin keys are colored by zone. */
internal enum class ZoneMode {
    OFF, LABEL, KEY;

    companion object {
        fun of(stored: String?): ZoneMode? = values().firstOrNull { it.name == stored }
    }
}

/** The five kinds of key the editor colors apart. */
internal enum class KeyGroup {
    LETTER, TONE, ACTION, SPACE, ENTER;

    companion object {
        /** [actionRole] is true for the keys that draw the function face (shift, delete, comma...). */
        fun of(kind: KeyKind, actionRole: Boolean): KeyGroup = when {
            kind == KeyKind.TONE -> TONE
            kind == KeyKind.SPACE -> SPACE
            kind == KeyKind.ENTER -> ENTER
            actionRole -> ACTION
            else -> LETTER
        }
    }
}

/**
 * The colors a theme gives to some keys apart from the rest. A value of [NONE] means "draw the
 * key the way it was drawn before". Nothing here allocates while reading, so the keyboard can ask
 * for every key on every frame. No Android types.
 */
internal data class KeyColoring(
    val actionInk: Int = NONE,
    val toneFace: Int = NONE,
    val tonePressed: Int = NONE,
    val toneInk: Int = NONE,
    val spaceFace: Int = NONE,
    val spacePressed: Int = NONE,
    val spaceInk: Int = NONE,
    val enterFace: Int = NONE,
    val enterPressed: Int = NONE,
    val enterInk: Int = NONE,
    val zoneMode: ZoneMode = ZoneMode.OFF,
    /** Initial, medial, final, tone. Empty while the zone mode is off. */
    val zoneInk: List<Int> = emptyList(),
    val zoneFace: List<Int> = emptyList(),
    val zonePressed: List<Int> = emptyList(),
) {
    /** The face this key draws apart from the stock one, or [NONE]. */
    fun face(kind: KeyKind, group: KeyGroup, pressed: Boolean): Int {
        when (group) {
            KeyGroup.TONE -> if (toneFace != NONE) return if (pressed) tonePressed else toneFace
            KeyGroup.SPACE -> return if (spaceFace == NONE) NONE else if (pressed) spacePressed else spaceFace
            KeyGroup.ENTER -> return if (enterFace == NONE) NONE else if (pressed) enterPressed else enterFace
            else -> Unit
        }
        if (zoneMode == ZoneMode.KEY && (group == KeyGroup.LETTER || group == KeyGroup.TONE)) {
            val zone = zoneIndex(kind)
            if (zone >= 0 && zone < zoneFace.size) return if (pressed) zonePressed[zone] else zoneFace[zone]
        }
        return NONE
    }

    /** The text or icon color this key draws apart from the stock one, or [NONE]. */
    fun ink(kind: KeyKind, group: KeyGroup): Int {
        when (group) {
            KeyGroup.TONE -> if (toneInk != NONE) return toneInk
            KeyGroup.SPACE -> return spaceInk
            KeyGroup.ENTER -> return if (enterInk != NONE) enterInk else actionInk
            KeyGroup.ACTION -> return actionInk
            KeyGroup.LETTER -> Unit
        }
        if (zoneMode == ZoneMode.LABEL) {
            val zone = zoneIndex(kind)
            if (zone >= 0 && zone < zoneInk.size) return zoneInk[zone]
        }
        return NONE
    }

    companion object {
        /** No real color is 0: faces keep at least 20% of their alpha and inks are opaque. */
        const val NONE = 0

        /** Share of the zone color mixed into the key face. */
        const val ZONE_SHARE_DAY = 0.20f
        const val ZONE_SHARE_NIGHT = 0.30f

        val EMPTY = KeyColoring()

        fun zoneShare(night: Boolean): Float = if (night) ZONE_SHARE_NIGHT else ZONE_SHARE_DAY

        /** 0 initial, 1 medial, 2 final, 3 tone, or -1 for a key with no zone. */
        fun zoneIndex(kind: KeyKind): Int = when (kind) {
            KeyKind.INITIAL -> 0
            KeyKind.MEDIAL -> 1
            KeyKind.FINAL -> 2
            KeyKind.TONE -> 3
            else -> -1
        }

        fun zoneColors(side: ThemeSide): List<Int> =
            listOf(side.zoneInitial, side.zoneMedial, side.zoneFinal, side.zoneTone)

        /** The face of a key colored by [zone], before the see-through share. */
        fun zoneBlend(side: ThemeSide, zone: Int, night: Boolean): Int =
            mix(side.key, zoneColors(side)[zone], zoneShare(night))

        /**
         * [through] is the share of the face that shows (100 minus the see-through share). A
         * [solidFace] key sits over another layer, so its face is opaque.
         */
        fun of(side: ThemeSide, shape: ThemeShape, through: Int, solidFace: Boolean, night: Boolean): KeyColoring {
            fun face(color: Int): Int =
                if (solidFace) color or 0xFF000000.toInt() else colorWithAlpha(color, through)
            fun ink(color: Int): Int = color or 0xFF000000.toInt()
            var out = KeyColoring(actionInk = if (shape.actionLabelOwn) ink(side.actionLabel) else NONE)
            if (shape.toneOwn) {
                out = out.copy(
                    toneFace = face(side.toneKey),
                    tonePressed = face(pressedFill(side.toneKey)),
                    toneInk = ink(side.toneLabel),
                )
            }
            if (shape.spaceOwn) {
                out = out.copy(
                    spaceFace = face(side.spaceKey),
                    spacePressed = face(pressedFill(side.spaceKey)),
                    spaceInk = ink(side.spaceLabel),
                )
            }
            if (shape.enterOwn) {
                out = out.copy(
                    enterFace = face(side.enterKey),
                    enterPressed = face(pressedFill(side.enterKey)),
                    enterInk = ink(side.enterLabel),
                )
            }
            if (shape.zoneMode != ZoneMode.OFF) {
                val blends = List(4) { zoneBlend(side, it, night) }
                out = out.copy(
                    zoneMode = shape.zoneMode,
                    zoneInk = zoneColors(side).map { ink(it) },
                    zoneFace = blends.map { face(it) },
                    zonePressed = blends.map { face(pressedFill(it)) },
                )
            }
            return out
        }
    }
}

/** The first look of a color that was switched on for the first time. Pure, so it can be tested. */
internal object OwnDefaults {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    const val TONE_SHARE = 0.22f
    const val SPACE_SHARE = 0.12f

    /** Black or white, whichever reads better on [face]. */
    fun inkOn(face: Int): Int = if (contrastRatio(BLACK, face) >= contrastRatio(WHITE, face)) BLACK else WHITE

    fun toneKey(side: ThemeSide): Int = mix(side.key, side.accent, TONE_SHARE)

    fun spaceKey(side: ThemeSide): Int = mix(side.key, side.accent, SPACE_SHARE)

    fun enterKey(side: ThemeSide): Int = side.accent or BLACK

    /** A stored color that still looks like the key it follows has never been chosen by the user. */
    fun untouched(stored: Int, base: Int): Boolean = (stored or BLACK) == (base or BLACK)
}

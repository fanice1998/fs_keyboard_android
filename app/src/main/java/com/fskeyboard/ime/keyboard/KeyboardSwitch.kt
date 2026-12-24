package com.fskeyboard.ime.keyboard

/** The keyboards a user switches between, in the order the globe key goes through them. */
internal object KeyboardSwitch {
    /** What the globe key's list shows. [handwriting] is false when it is turned off or refused by the field. */
    fun list(handwriting: Boolean): List<KeyboardMode> = buildList {
        add(KeyboardMode.ZHUYIN)
        add(KeyboardMode.LATIN)
        if (handwriting) add(KeyboardMode.HANDWRITING)
    }

    /**
     * The keyboard after [current], round to the first again. Without handwriting this is the old
     * toggle between zhuyin and Latin. The pen can open handwriting while it is not in the list;
     * the globe key then goes back to [base], the letter keyboard it was opened from.
     */
    fun next(current: KeyboardMode, base: KeyboardMode, handwriting: Boolean): KeyboardMode {
        val all = list(handwriting)
        val index = all.indexOf(current)
        return if (index < 0) base else all[(index + 1) % all.size]
    }
}

/**
 * Keeps our own choice of the handwriting keyboard and the system's keyboard picker together.
 * The choice is ours. The system only wins when its subtype changed since we last looked, which
 * is what a pick in the system's list does.
 */
internal object SystemKeyboardChoice {
    /**
     * Whether handwriting is the chosen keyboard. [now] is whether the system's current subtype is
     * handwriting, null when it does not say. [seen] is what it was the last time.
     */
    fun handwriting(now: Boolean?, seen: Boolean, chosen: Boolean): Boolean =
        if (now == null || now == seen) chosen else now
}

package com.fskeyboard.ime.glide

/** How long a finger rests to say that a syllable is over. [id] is what the setting stores. */
internal enum class GlidePause(val id: String, val millis: Long) {
    SHORT("short", 90),
    MIDDLE("middle", 140),
    LONG("long", 230),
    ;

    companion object {
        val DEFAULT = MIDDLE

        fun of(id: String?): GlidePause = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

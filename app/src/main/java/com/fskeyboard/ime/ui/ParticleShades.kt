package com.fskeyboard.ime.ui

/** The few shades one animation color gives, so that an animation needs no colors of its own. No Android types. */
internal object ParticleShades {
    /** [tint] of [ink]. [key] is the key face, which the two other hues have to stand out from. */
    fun of(ink: Int, key: Int, tint: ParticleTint): Int {
        if (tint == ParticleTint.MAIN) return ink
        val (hue, saturation, light) = ThemeGenerator.hslOf(ink)
        val night = luminance(key) < 0.5
        return when (tint) {
            ParticleTint.SOFT -> ThemeGenerator.hsl(hue, saturation, light + if (night) 0.14f else 0.1f)
            ParticleTint.DEEP -> ThemeGenerator.hsl(hue, saturation, light - if (night) 0.08f else 0.12f)
            ParticleTint.SECOND -> other(hue + 150f, saturation.coerceAtLeast(0.6f), if (night) 0.68f else 0.58f, key)
            else -> other(hue - 55f, saturation.coerceAtLeast(0.45f), if (night) 0.7f else 0.55f, key)
        }
    }

    private fun other(hue: Float, saturation: Float, light: Float, key: Int): Int =
        VisibleInk.of(ThemeGenerator.hsl(hue, saturation, light), listOf(key))
}

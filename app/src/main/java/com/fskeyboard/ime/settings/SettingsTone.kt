package com.fskeyboard.ime.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.contrastRatio
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.ui.luminance
import com.fskeyboard.ime.ui.mix

/**
 * The colors of the settings pages, taken from the keyboard's theme. The pages are glass in front of
 * a photo, so a color that lies on glass carries alpha, and every text color is checked against the
 * darkest and the lightest the photo can be behind it. Day or night follows the phone. No Android types.
 */
internal data class SettingsTone(
    val night: Boolean,
    /** The photo is redrawn between these two: its dark parts in the first, its light parts in the second. */
    val photoDark: Int,
    val photoLight: Int,
    /** Laid over the blurred photo to make a card. */
    val glass: Int,
    /** The light edge of the glass, at the top and at the bottom. */
    val rimTop: Int,
    val rimBottom: Int,
    /** A field, a pill or a bar on a card. */
    val fill: Int,
    val line: Int,
    val text: Int,
    val soft: Int,
    val accent: Int,
    val onAccent: Int,
    val tonal: Int,
    val onTonal: Int,
    val danger: Int,
    val track: Int,
    val switchOff: Int,
    val press: Int,
) {
    /** What stands behind the pages until the photo is read. */
    val page: Int get() = mix(photoDark, photoLight, 0.6f)

    /** The darkest and the lightest color text can stand on. */
    fun backs(): List<Int> {
        val photo = photoRange(night, photoDark, photoLight)
        val card = photo.map { over(glass, it) }
        return photo + card + card.map { over(fill, it) }
    }

    companion object {
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val BLACK = 0xFF000000.toInt()

        /** How much of the photo's own color is replaced. */
        const val DUOTONE = 0.82f

        /** Nearly the darkest and lightest pixels of the two photos (2nd and 98th percentile). */
        private val DAY_PHOTO = 0xFF607282.toInt() to 0xFFFEFEFE.toInt()
        private val NIGHT_PHOTO = 0xFF091128.toInt() to 0xFF6579B4.toInt()

        private const val TEXT_CONTRAST = 7.0
        private const val SMALL_CONTRAST = 4.6
        private const val SHAPE_CONTRAST = 3.0

        fun of(spec: ThemeSpec, night: Boolean): SettingsTone {
            val side = spec.side(night)
            val top = settled(side.background, night)
            val bottom = settled(if (spec.shape.backgroundKind == BackgroundKind.GRADIENT) side.backgroundEnd else side.background, night)
            val seed = side.defaultEffect
            val dark = if (night) mix(bottom, BLACK, 0.45f) else mix(top, seed, 0.22f)
            val light = if (night) mix(top, seed, 0.34f) else mix(bottom, WHITE, 0.55f)
            val glass = if (night) alpha(mix(bottom, BLACK, 0.35f), 0.46f) else alpha(WHITE, 0.5f)

            val photo = photoRange(night, dark, light)
            val card = photo.map { over(glass, it) }
            val fill = if (night) alpha(WHITE, 0.09f) else alpha(seed, 0.1f)
            val filled = card.map { over(fill, it) }
            val everywhere = photo + card + filled
            val text = readable(if (night) mix(seed, WHITE, 0.88f) else mix(seed, 0xFF0B0F18.toInt(), 0.78f), everywhere, TEXT_CONTRAST, night)
            val soft = readable(if (night) mix(seed, WHITE, 0.6f) else mix(seed, 0xFF2B303A.toInt(), 0.55f), everywhere, SMALL_CONTRAST, night)
            val accent = readable(seed, card + filled, SMALL_CONTRAST, night)
            val tonal = alpha(accent, if (night) 0.24f else 0.16f)
            val onTonal = readable(accent, card.map { over(tonal, it) } + filled.map { over(tonal, it) }, SMALL_CONTRAST, night)
            val middle = mix(card.first(), card.last(), 0.5f)
            return SettingsTone(
                night = night,
                photoDark = dark,
                photoLight = light,
                glass = glass,
                rimTop = alpha(WHITE, if (night) 0.3f else 0.9f),
                rimBottom = alpha(WHITE, if (night) 0.08f else 0.4f),
                fill = fill,
                line = alpha(text, if (night) 0.15f else 0.11f),
                text = text,
                soft = soft,
                accent = accent,
                onAccent = if (contrastRatio(WHITE, accent) >= contrastRatio(BLACK, accent)) WHITE else 0xFF10131A.toInt(),
                tonal = tonal,
                onTonal = onTonal,
                danger = readable(if (night) 0xFFFFB3A1.toInt() else 0xFFAD321C.toInt(), card + filled, SMALL_CONTRAST, night),
                track = alpha(text, 0.26f),
                switchOff = readable(mix(middle, text, 0.45f), card, SHAPE_CONTRAST, night),
                press = alpha(accent, 0.2f),
            )
        }

        /** The photo at its darkest and lightest, once it is redrawn between [dark] and [light]. */
        fun photoRange(night: Boolean, dark: Int, light: Int): List<Int> {
            val (low, high) = if (night) NIGHT_PHOTO else DAY_PHOTO
            return listOf(low, high).map { redrawn(it, dark, light) }
        }

        /** The same sum as the color matrix the photo is drawn with. */
        fun redrawn(pixel: Int, dark: Int, light: Int): Int {
            fun part(color: Int, shift: Int) = (color ushr shift) and 0xFF
            val level = (LUMA_R * part(pixel, 16) + LUMA_G * part(pixel, 8) + LUMA_B * part(pixel, 0)) / 255f
            return mix(pixel, mix(dark, light, level), DUOTONE)
        }

        const val LUMA_R = 0.2126f
        const val LUMA_G = 0.7152f
        const val LUMA_B = 0.0722f

        /** A theme can be dark by day. The settings then keep its color, but not its darkness. */
        private fun settled(color: Int, night: Boolean): Int {
            var now = color or BLACK
            for (step in 0 until STEPS) {
                val light = luminance(now)
                if (if (night) light <= 0.045 else light >= 0.45) break
                now = mix(now, if (night) BLACK else WHITE, 0.1f)
            }
            return now
        }

        private fun readable(color: Int, backs: List<Int>, least: Double, night: Boolean): Int {
            var now = color or BLACK
            for (step in 0 until STEPS) {
                if (backs.all { contrastRatio(now, it) >= least }) break
                now = mix(now, if (night) WHITE else BLACK, 0.08f)
            }
            return now
        }

        private fun alpha(color: Int, share: Float): Int = (color and 0xFFFFFF) or ((share * 255).toInt() shl 24)

        /** [color], which can be half clear, over an opaque [back]. */
        fun over(color: Int, back: Int): Int = mix(back, color or BLACK, (color ushr 24) / 255f)

        private const val STEPS = 40

        private var last: Triple<ThemeSpec, Boolean, SettingsTone>? = null

        /** The tone in use. Read again from the stored theme by [refresh]. Main thread only. */
        fun of(context: Context): SettingsTone {
            val night = context.isNightMode()
            last?.let { if (it.second == night) return it.third }
            return refresh(context)
        }

        /** Reads the stored theme. The same theme gives the same tone, without a new sum. */
        fun refresh(context: Context): SettingsTone {
            val night = context.isNightMode()
            val spec = loadThemeSpec(context)
            last?.let { if (it.first == spec && it.second == night) return it.third }
            return of(spec, night).also { last = Triple(spec, night, it) }
        }
    }
}

/** What part of a view a [toned] block colors, so that a second block for the same part replaces the first. */
internal enum class TonePart(val tag: Int) {
    TEXT(R.id.tone_text),
    BACK(R.id.tone_back),
    EXTRA(R.id.tone_extra),
}

/**
 * Colors this view now, and again whenever the theme changes. The pages stay built, so what is
 * open and scrolled stays as it is.
 */
internal fun <V : View> V.toned(part: TonePart, paint: V.(SettingsTone) -> Unit): V {
    val block: (SettingsTone) -> Unit = { paint(it) }
    setTag(part.tag, block)
    block(SettingsTone.of(context))
    return this
}

/** Runs every [toned] block under [view] again. */
internal fun retone(view: View, tone: SettingsTone) {
    for (part in TonePart.values()) {
        @Suppress("UNCHECKED_CAST")
        (view.getTag(part.tag) as? (SettingsTone) -> Unit)?.invoke(tone)
    }
    if (view is ViewGroup) for (i in 0 until view.childCount) retone(view.getChildAt(i), tone)
}

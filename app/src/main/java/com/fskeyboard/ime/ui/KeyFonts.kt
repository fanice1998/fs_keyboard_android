package com.fskeyboard.ime.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.fskeyboard.ime.R

/**
 * The typefaces of the key text. Each file is read once and kept, so typing never reads a file.
 * A file that cannot be read gives the system font.
 */
internal object KeyFonts {
    private val cache = HashMap<String, Typeface>()

    private val FILES: Map<String, Int> = mapOf(
        "keys_round_400" to R.font.keys_round_400,
        "keys_round_500" to R.font.keys_round_500,
        "keys_round_700" to R.font.keys_round_700,
        "keys_soft_400" to R.font.keys_soft_400,
        "keys_kai_400" to R.font.keys_kai_400,
        "keys_kai_700" to R.font.keys_kai_700,
        "keys_serif_400" to R.font.keys_serif_400,
        "keys_serif_500" to R.font.keys_serif_500,
        "keys_serif_700" to R.font.keys_serif_700,
    )

    /** The system font at [weight]. Before Android 9 only regular and bold exist. */
    fun system(weight: Int): Typeface {
        if (weight == KeyText.WEIGHT_REGULAR) return Typeface.DEFAULT
        val key = "system_$weight"
        cache[key]?.let { return it }
        val face = if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(Typeface.DEFAULT, weight, false)
        } else if (weight >= KeyText.WEIGHT_BOLD) {
            Typeface.DEFAULT_BOLD
        } else {
            Typeface.DEFAULT
        }
        cache[key] = face
        return face
    }

    /** The typeface of [pick]. Loaded on first use; call it while laying out, not while drawing. */
    fun of(context: Context, pick: FontPick): Typeface {
        val file = pick.file ?: return system(pick.weight)
        cache[file]?.let { return it }
        val id = FILES[file] ?: return system(pick.weight)
        var loaded: Typeface? = null
        try {
            loaded = ResourcesCompat.getFont(context, id)
        } catch (e: Exception) {
            // The system font stands in.
        }
        val face = loaded ?: return system(pick.weight)
        cache[file] = face
        return face
    }

    /**
     * The typeface for [text] under [style]. A font that lacks a glyph of the whole string is left
     * for the system font, so one string is never drawn in two faces.
     */
    fun forText(context: Context, style: KeyTextStyle, text: String): Typeface {
        val pick = KeyText.pick(style.font, style.weight)
        if (pick.file == null || text.isEmpty()) return of(context, pick)
        val face = of(context, pick)
        return if (KeyText.fontCovers(style.font, text) && text.all { it in glyphs(context) }) face else system(pick.weight)
    }

    private var glyphs: Set<Char>? = null

    /**
     * The characters the files were cut down to. The system cannot be asked: Paint.hasGlyph takes one
     * glyph at a time, and also says yes when only a fallback font has it.
     */
    private fun glyphs(context: Context): Set<Char> = glyphs ?: try {
        context.resources.openRawResource(R.raw.key_font_glyphs).use { it.readBytes() }.toString(Charsets.UTF_8).toSet()
    } catch (e: Exception) {
        emptySet()
    }.also { glyphs = it }

    /** Whether a label in [style] is bolded by the paint on top of the font. */
    fun fakeBold(style: KeyTextStyle, face: Typeface, context: Context): Boolean {
        val pick = KeyText.pick(style.font, style.weight)
        return pick.fakeBold && face === of(context, pick)
    }
}

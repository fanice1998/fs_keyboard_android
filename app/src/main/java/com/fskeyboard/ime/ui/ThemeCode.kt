package com.fskeyboard.ime.ui

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/** What reading a theme code gave. */
internal sealed class ThemeCodeResult {
    data class Ok(val spec: ThemeSpec) : ThemeCodeResult()
    object Invalid : ThemeCodeResult()
}

/**
 * A whole theme as one piece of text: `FX1.` and then [ThemeSpec.encode] deflated and written as
 * URL-safe Base64. The user's own photos are not in it, so a side that used one is written with
 * the bundled snow picture. No Android types.
 */
internal object ThemeCode {
    const val PREFIX = "FX1."

    /** Longest code that is read, in characters. */
    const val MAX_CODE_CHARS = 16 * 1024

    /** Most the deflated text may grow to. Stops a small code that expands without end. */
    const val MAX_INFLATED_BYTES = 64 * 1024

    private const val FALLBACK_PHOTO = "snow"

    /** True when [spec] draws one of the user's own photos, which a code cannot carry. */
    fun usesOwnPhoto(spec: ThemeSpec): Boolean =
        spec.shape.backgroundKind == BackgroundKind.IMAGE &&
            (spec.lightImage.presetId == null || spec.darkImage.presetId == null)

    /** The theme with each own photo swapped for the snow picture. Other themes come back as they are. */
    fun withoutOwnPhoto(spec: ThemeSpec): ThemeSpec {
        if (spec.shape.backgroundKind != BackgroundKind.IMAGE) return spec
        fun clean(image: ThemeImage): ThemeImage = if (image.presetId != null) image else ThemeImage.preset(FALLBACK_PHOTO)
        return spec.copy(lightImage = clean(spec.lightImage), darkImage = clean(spec.darkImage))
    }

    fun encode(spec: ThemeSpec): String {
        val raw = withoutOwnPhoto(spec).encode().toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val packed: ByteArray
        try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                if (n <= 0 && deflater.needsInput()) break
                out.write(buffer, 0, n)
            }
            packed = out.toByteArray()
        } finally {
            deflater.end()
        }
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
    }

    /** Never throws. Anything that is not a whole, known code is [ThemeCodeResult.Invalid]. */
    fun decode(text: String?): ThemeCodeResult {
        if (text == null) return ThemeCodeResult.Invalid
        // A code copied from a chat may carry line breaks or spaces.
        if (text.length > MAX_CODE_CHARS * 2) return ThemeCodeResult.Invalid
        val code = text.filterNot { it.isWhitespace() }
        if (code.length > MAX_CODE_CHARS) return ThemeCodeResult.Invalid
        if (!code.startsWith(PREFIX)) return ThemeCodeResult.Invalid
        val body = code.substring(PREFIX.length)
        if (body.isEmpty()) return ThemeCodeResult.Invalid
        val packed = try {
            Base64.getUrlDecoder().decode(body)
        } catch (e: IllegalArgumentException) {
            return ThemeCodeResult.Invalid
        }
        val raw = inflate(packed) ?: return ThemeCodeResult.Invalid
        val spec: ThemeSpec? = try {
            ThemeSpec.decode(String(raw, Charsets.UTF_8))
        } catch (e: RuntimeException) {
            null
        }
        if (spec == null) return ThemeCodeResult.Invalid
        return ThemeCodeResult.Ok(withoutOwnPhoto(spec))
    }

    /** The whole inflated bytes, or null for broken data, data that stops early, or too much of it. */
    private fun inflate(packed: ByteArray): ByteArray? {
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val n = try {
                    inflater.inflate(buffer)
                } catch (e: java.util.zip.DataFormatException) {
                    return null
                }
                if (n == 0) {
                    // Nothing came out and nothing more can: cut short, or a dictionary is wanted.
                    if (inflater.needsInput() || inflater.needsDictionary()) return null
                    continue
                }
                total += n
                if (total > MAX_INFLATED_BYTES) return null
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}

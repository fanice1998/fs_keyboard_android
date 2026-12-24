package com.fskeyboard.ime.ui

import java.io.File
import kotlin.math.max

internal const val IMAGE_OWN = "own"
internal const val IMAGE_PRESET_PREFIX = "preset:"
internal const val APPEARANCE_IMAGE_LIGHT_FILE = "background-light.webp"
internal const val APPEARANCE_IMAGE_DARK_FILE = "background-dark.webp"

/** The ten bundled pictures: `themes/<id>-day.webp` and `themes/<id>-night.webp`. */
internal val PRESET_IMAGE_IDS: List<String> = listOf("snow", "coast", "cloudsea", "tea", "bokeh")

internal fun presetAssetPath(id: String, night: Boolean): String =
    "themes/$id-${if (night) "night" else "day"}.webp"

/**
 * Where the picture sits in the keyboard. [x] and [y] are percents, 50 is centered.
 * [zoom] is how much larger than "just covers" the picture is drawn.
 */
internal data class ImagePosition(
    val x: Int = 50,
    val y: Int = 50,
    val zoom: Float = 1f,
) {
    fun clamped(): ImagePosition = ImagePosition(
        x = x.coerceIn(0, 100),
        y = y.coerceIn(0, 100),
        zoom = if (zoom.isNaN()) 1f else zoom.coerceIn(1f, 3f),
    )

    fun encode(): String = "$x,$y,$zoom"

    companion object {
        fun decode(raw: String?): ImagePosition? {
            val parts = raw?.trim()?.split(',') ?: return null
            if (parts.size != 3) return null
            val x = parts[0].trim().toIntOrNull() ?: return null
            val y = parts[1].trim().toIntOrNull() ?: return null
            val zoom = parts[2].trim().toFloatOrNull() ?: return null
            if (zoom.isNaN() || zoom.isInfinite()) return null
            return ImagePosition(x, y, zoom).clamped()
        }
    }
}

/** One side's picture: [image] is `preset:<id>` or `own`, with a position for each orientation. */
internal data class ThemeImage(
    val image: String = IMAGE_OWN,
    val portrait: ImagePosition = ImagePosition(),
    val landscape: ImagePosition = ImagePosition(),
) {
    /** The preset id, or null for the user's own photo or an id this build does not know. */
    val presetId: String?
        get() {
            if (!image.startsWith(IMAGE_PRESET_PREFIX)) return null
            return image.removePrefix(IMAGE_PRESET_PREFIX).takeIf { it in PRESET_IMAGE_IDS }
        }

    fun position(landscape: Boolean): ImagePosition = if (landscape) this.landscape else portrait

    companion object {
        fun preset(id: String): ThemeImage = ThemeImage(
            image = IMAGE_PRESET_PREFIX + id,
            portrait = ImagePosition(x = defaultPortraitX(id)),
            landscape = ImagePosition(y = defaultLandscapeY(id)),
        )

        /** Anything that is not a known preset reads as the user's own photo. */
        fun cleanImage(raw: String?): String {
            val text = raw?.trim() ?: return IMAGE_OWN
            if (text.startsWith(IMAGE_PRESET_PREFIX) &&
                text.removePrefix(IMAGE_PRESET_PREFIX) in PRESET_IMAGE_IDS
            ) {
                return text
            }
            return IMAGE_OWN
        }

        fun defaultPortraitX(id: String): Int = when (id) {
            "snow" -> 22
            "coast" -> 34
            "cloudsea" -> 30
            "tea" -> 64
            else -> 50
        }

        fun defaultLandscapeY(id: String): Int = when (id) {
            "snow" -> 38
            "coast" -> 40
            "cloudsea" -> 46
            "tea" -> 34
            "bokeh" -> 46
            else -> 50
        }
    }
}

/** A rectangle of the source picture, in source pixels. */
internal data class CropRect(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * The part of a [srcW]×[srcH] picture that fills a [viewW]×[viewH] view.
 * The picture first covers the view, then grows by `zoom`. What is left over is split
 * by [ImagePosition.x] and [ImagePosition.y], so the crop never leaves the picture.
 * Null when a size is not positive.
 */
internal fun coverCrop(srcW: Int, srcH: Int, viewW: Int, viewH: Int, position: ImagePosition): CropRect? {
    if (srcW <= 0 || srcH <= 0 || viewW <= 0 || viewH <= 0) return null
    val p = position.clamped()
    val cover = max(viewW.toFloat() / srcW, viewH.toFloat() / srcH)
    val scale = cover * p.zoom
    val visibleW = (viewW / scale).coerceAtMost(srcW.toFloat())
    val visibleH = (viewH / scale).coerceAtMost(srcH.toFloat())
    val extraW = srcW - visibleW
    val extraH = srcH - visibleH
    return CropRect(
        left = (extraW * p.x / 100f).coerceIn(0f, extraW),
        top = (extraH * p.y / 100f).coerceIn(0f, extraH),
        width = visibleW,
        height = visibleH,
    )
}

/**
 * The files that can hold the user's own photo, best first.
 * Each side prefers its own file, then the other side's, then the shared old `background.webp`.
 */
internal fun ownImageNames(night: Boolean): List<String> = if (night) {
    listOf(APPEARANCE_IMAGE_DARK_FILE, APPEARANCE_IMAGE_LIGHT_FILE, APPEARANCE_IMAGE_FILE)
} else {
    listOf(APPEARANCE_IMAGE_LIGHT_FILE, APPEARANCE_IMAGE_DARK_FILE, APPEARANCE_IMAGE_FILE)
}

/**
 * The photo file to use, or the shared name when none exists, so a caller can still test it.
 * [exists] is a parameter so the tests do not need a disk.
 */
internal fun ownImageFile(dir: File, night: Boolean, exists: (File) -> Boolean = { it.isFile }): File {
    for (name in ownImageNames(night)) {
        val file = File(dir, name)
        if (exists(file)) return file
    }
    return File(dir, APPEARANCE_IMAGE_FILE)
}

/** True when this side has a picture to draw: a known preset, or a photo that exists. */
internal fun imageAvailable(image: ThemeImage, dir: File?, night: Boolean, exists: (File) -> Boolean = { it.isFile }): Boolean {
    if (image.presetId != null) return true
    if (dir == null) return false
    return ownImageNames(night).any { exists(File(dir, it)) }
}

/** Alpha 0..255 of the white or black wash that [dimPercent] puts over the picture. */
internal fun dimAlpha(dimPercent: Int): Int = (dimPercent.coerceIn(0, 80) * 255) / 100

/** Alpha 0..255 at the bottom edge of the system-bar wash: 85% on light, 69% on dark. */
internal fun systemBarWashAlpha(night: Boolean): Int = ((if (night) 69 else 85) * 255) / 100

/**
 * A box blur on ARGB pixels, in place. Two running-sum passes, so the cost does not grow with
 * [radius]. Edges repeat the nearest pixel.
 */
internal fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
    if (radius <= 0 || width <= 0 || height <= 0 || pixels.size < width * height) return
    val scratch = IntArray(pixels.size)
    blurPass(pixels, scratch, width, height, radius, horizontal = true)
    blurPass(scratch, pixels, width, height, radius, horizontal = false)
}

private fun blurPass(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val lines = if (horizontal) height else width
    val length = if (horizontal) width else height
    val window = radius * 2 + 1
    fun at(line: Int, i: Int): Int {
        val k = i.coerceIn(0, length - 1)
        return if (horizontal) src[line * width + k] else src[k * width + line]
    }
    for (line in 0 until lines) {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val c = at(line, i)
            a += c ushr 24
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        for (i in 0 until length) {
            val out = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            if (horizontal) dst[line * width + i] = out else dst[i * width + line] = out
            val leaving = at(line, i - radius)
            val entering = at(line, i + radius + 1)
            a += (entering ushr 24) - (leaving ushr 24)
            r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
            g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
            b += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}

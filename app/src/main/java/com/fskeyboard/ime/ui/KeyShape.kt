package com.fskeyboard.ime.ui

import kotlin.math.min

/** A rectangle in pixels. No Android types, so the unit tests run it on the JVM. */
internal data class KeyBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * Where each layer of one key is drawn. [cell] is the key's own cell, with the gap already taken out.
 *
 * - [face] is the key face. The animations and the swipe highlight follow it.
 * - [under] is the solid border colored block drawn first. Only the BOTTOM style has one.
 * - [line] is the border line, drawn on top of the face. Only the FULL style has one.
 */
internal data class KeyLayers(
    val face: KeyBounds,
    val radius: Float,
    val under: KeyBounds?,
    val line: KeyBounds?,
    val lineRadius: Float,
    val lineWidth: Float,
)

internal object KeyShape {
    /** Corner radius, clamped so it never passes half the key's height or width. */
    fun radius(cornerPx: Float, width: Float, height: Float, split: Boolean): Float {
        val capped = if (split) min(cornerPx, height * 0.3f) else cornerPx
        return capped.coerceAtLeast(0f).coerceAtMost(min(height, width) / 2f)
    }

    /** The border thickness in pixels. A thin border still draws at least one pixel. */
    fun borderPx(borderDp: Float, density: Float): Float = (borderDp * density).coerceAtLeast(1f)

    fun layers(
        cell: KeyBounds,
        style: KeyBorderStyle,
        borderDp: Float,
        cornerDp: Float,
        density: Float,
        split: Boolean,
    ): KeyLayers {
        val corner = cornerDp * density
        return when (style) {
            KeyBorderStyle.NONE -> KeyLayers(
                face = cell,
                radius = radius(corner, cell.width, cell.height, split),
                under = null,
                line = null,
                lineRadius = 0f,
                lineWidth = 0f,
            )
            KeyBorderStyle.FULL -> {
                val width = min(borderPx(borderDp, density), min(cell.width, cell.height) / 2f)
                val half = width / 2f
                val radius = radius(corner, cell.width, cell.height, split)
                KeyLayers(
                    face = cell,
                    radius = radius,
                    under = null,
                    line = KeyBounds(cell.left + half, cell.top + half, cell.right - half, cell.bottom - half),
                    lineRadius = (radius - half).coerceAtLeast(0f),
                    lineWidth = width,
                )
            }
            KeyBorderStyle.BOTTOM -> {
                // The block under the face is the face moved down by the border. Together they
                // fill exactly the cell, so nothing reaches the next row.
                val thick = min(borderPx(borderDp, density), cell.height / 2f)
                val face = KeyBounds(cell.left, cell.top, cell.right, cell.bottom - thick)
                KeyLayers(
                    face = face,
                    radius = radius(corner, face.width, face.height, split),
                    under = KeyBounds(face.left, face.top + thick, face.right, face.bottom + thick),
                    line = null,
                    lineRadius = 0f,
                    lineWidth = 0f,
                )
            }
        }
    }
}

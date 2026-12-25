package com.fskeyboard.ime.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import com.fskeyboard.ime.ui.dp

/** The shapes of the settings' controls, in the colors of a [SettingsTone]. */
internal class SettingsShapes(private val context: Context, private val tone: SettingsTone) {
    private fun px(dp: Int) = context.dp(dp)

    fun round(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = px(radiusDp).toFloat()
        setColor(color)
    }

    private fun oval(color: Int, sizeDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(px(sizeDp), px(sizeDp))
        setColor(color)
    }

    private fun ripple(face: Drawable?, mask: Drawable?) = RippleDrawable(ColorStateList.valueOf(tone.press), face, mask)

    /** A pill straight on the photo: glass with an edge. */
    fun glassPill(radiusDp: Int = 14): GradientDrawable = round(tone.glass, radiusDp).apply { setStroke(px(1), tone.rimBottom) }

    /** A row of a card. The chosen one of the menu beside a page is filled. */
    fun row(): Drawable = ripple(
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), ColorDrawable(tone.tonal))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        },
        ColorDrawable(Color.WHITE),
    )

    fun textButton(): Drawable = ripple(null, round(Color.WHITE, 14))

    fun tonalButton(): Drawable = ripple(round(tone.tonal, 14), null)

    fun glassButton(): Drawable = ripple(glassPill(), null)

    fun divider(): Drawable = InsetDrawable(
        GradientDrawable().apply {
            setSize(0, px(1))
            setColor(tone.line)
        },
        px(16), 0, px(16), 0,
    )

    fun iconCap(): Drawable = round(tone.tonal, 14).apply { setStroke(px(1), tone.rimBottom) }

    fun switchTrack(): Drawable {
        fun track(color: Int) = round(color, 16).apply {
            setSize(px(56), px(32))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), track(tone.accent))
            addState(intArrayOf(), track(tone.switchOff))
        }
    }

    fun switchThumb(): Drawable {
        // The inset on every side keeps the thumb off the edge of the track.
        fun thumb(color: Int) = InsetDrawable(oval(color, 24), px(4))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), thumb(tone.onAccent))
            addState(intArrayOf(), thumb(Color.WHITE))
        }
    }

    fun seekTrack(): Drawable {
        val layers = LayerDrawable(
            arrayOf(round(tone.track, 4), ClipDrawable(round(tone.accent, 4), Gravity.START, ClipDrawable.HORIZONTAL)),
        )
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        for (i in 0..1) {
            layers.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
            layers.setLayerHeight(i, px(8))
        }
        return layers
    }

    fun seekThumb(): Drawable {
        val layers = LayerDrawable(arrayOf(oval(tone.accent, 28), oval(Color.WHITE, 24)))
        layers.setLayerGravity(1, Gravity.CENTER)
        layers.setLayerSize(0, px(28), px(28))
        layers.setLayerSize(1, px(24), px(24))
        return layers
    }

    /** [color], and a paler one while the button is off. */
    fun words(color: Int): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf((color and 0xFFFFFF) or (0x61 shl 24), color),
    )
}

internal fun Context.shapes(tone: SettingsTone = SettingsTone.of(this)) = SettingsShapes(this, tone)

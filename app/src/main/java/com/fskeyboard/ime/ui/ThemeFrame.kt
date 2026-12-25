package com.fskeyboard.ime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.LinearLayout
import com.fskeyboard.ime.pet.PetFood
import com.fskeyboard.ime.scene.SceneHost
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The numbers behind the keyboard frame. No Android types, so they can be tested directly. */
internal data class FrameGeometry(
    /** Line thickness in pixels, at least 1. */
    val stroke: Float,
    /** Outer corner radius, already clamped to the size. */
    val outerRadius: Float,
    /** Radius of the line's center, [stroke] / 2 inside the outer edge. */
    val lineRadius: Float,
    /** Distance from the outer edge to the line's center. */
    val half: Float,
    val width: Float,
    val height: Float,
)

internal object ThemeFrame {
    /** 0.5 dp must still show as one pixel line. */
    fun strokePx(dp: Float, density: Float): Float = max(1f, (dp * density).roundToInt().toFloat())

    /** The top corners cannot be larger than half the width or the whole height. */
    fun clampCorner(cornerPx: Float, width: Float, height: Float): Float {
        val limit = max(0f, min(width / 2f, height))
        return cornerPx.coerceIn(0f, limit)
    }

    fun geometry(width: Int, height: Int, strokePx: Float, cornerPx: Float): FrameGeometry {
        val w = max(0, width).toFloat()
        val h = max(0, height).toFloat()
        val stroke = max(1f, strokePx)
        // The center line must stay inside the bounds.
        val half = min(stroke / 2f, min(w / 2f, h))
        val outer = clampCorner(cornerPx, w, h)
        return FrameGeometry(
            stroke = stroke,
            outerRadius = outer,
            lineRadius = max(0f, outer - half),
            half = half,
            width = w,
            height = h,
        )
    }

    /** Left, top and right edge, down to the bottom of the view. Open at the bottom. */
    fun linePath(path: Path, g: FrameGeometry) {
        path.reset()
        if (g.width <= 0f || g.height <= 0f) return
        val left = g.half
        val top = g.half
        val right = g.width - g.half
        val r = g.lineRadius
        path.moveTo(left, g.height)
        path.lineTo(left, top + r)
        if (r > 0f) path.arcTo(RectF(left, top, left + 2 * r, top + 2 * r), 180f, 90f)
        path.lineTo(right - r, top)
        if (r > 0f) path.arcTo(RectF(right - 2 * r, top, right, top + 2 * r), 270f, 90f)
        path.lineTo(right, g.height)
    }

    /** The whole keyboard shape: top corners round, bottom square. */
    fun clipPath(path: Path, width: Int, height: Int, cornerPx: Float) {
        path.reset()
        if (width <= 0 || height <= 0) return
        val r = clampCorner(cornerPx, width.toFloat(), height.toFloat())
        path.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f),
            Path.Direction.CW,
        )
    }
}

/**
 * The outermost keyboard container. It draws the frame line over its children and clips
 * everything to the rounded top corners. It never changes layout and never takes a touch.
 * A theme that draws the keyboard itself runs in [scene], behind and above the children.
 */
internal class ThemeFrameLayout(context: Context) : LinearLayout(context) {
    val scene = SceneHost(this)

    /** What was typed, on its way to the pet on the space key. */
    val food = PetFood(this)

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val linePath = Path()
    private val clip = Path()
    private var frameOn = false
    private var strokePx = 1f
    private var cornerPx = 0f
    private var color = 0

    /** Cheap when nothing changed. [corner] only counts while [on]. */
    fun setFrame(on: Boolean, lineColor: Int, strokePx: Float, corner: Float) {
        val nextCorner = if (on) corner else 0f
        if (frameOn == on && color == lineColor && this.strokePx == strokePx && cornerPx == nextCorner) return
        frameOn = on
        color = lineColor
        this.strokePx = strokePx
        cornerPx = nextCorner
        rebuild()
        invalidate()
    }

    /** What still moved when the keyboard was hidden stood still since then. It goes on, so that it comes to its end. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) scene.wake()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    private fun rebuild() {
        ThemeFrame.clipPath(clip, width, height, cornerPx)
        val g = ThemeFrame.geometry(width, height, strokePx, cornerPx)
        ThemeFrame.linePath(linePath, g)
        line.strokeWidth = g.stroke
        line.color = color
    }

    override fun dispatchDraw(canvas: Canvas) {
        val rounded = cornerPx > 0f && !clip.isEmpty
        if (rounded) {
            canvas.save()
            canvas.clipPath(clip)
        }
        scene.drawBack(canvas)
        super.dispatchDraw(canvas)
        scene.drawOver(canvas)
        food.draw(canvas)
        if (rounded) canvas.restore()
        if (frameOn && !linePath.isEmpty) canvas.drawPath(linePath, line)
    }
}

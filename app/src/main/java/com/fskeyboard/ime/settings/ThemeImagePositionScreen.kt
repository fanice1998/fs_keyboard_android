package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.ImagePosition
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.coverCrop
import com.fskeyboard.ime.ui.dp
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the position screen needs from the editor. */
internal interface ThemePositionHost {
    fun spec(): ThemeSpec

    fun night(): Boolean

    fun dir(): File

    fun rowDp(): Int

    fun landscapeRowDp(): Int

    /** A drag or a slider starts. The whole drag is one undo step. */
    fun beginStep()

    /** Saves [spec] and shows it. Not flushed to disk until [endStep]. */
    fun setSpec(spec: ThemeSpec)

    fun endStep()

    /** A single change, one undo step. */
    fun oneShot(change: (ThemeSpec) -> ThemeSpec)
}

/**
 * "調整位置": the keyboard preview with the keys faded, so the picture can be placed. One finger
 * moves it, two fingers zoom it, and three sliders do the same for people who cannot use gestures.
 *
 * While a finger is down the picture that is already drawn is moved. Nothing is decoded or
 * blurred until the finger lifts.
 */
internal class ThemeImagePositionScreen(
    private val activity: Activity,
    private val host: ThemePositionHost,
    private val onDone: () -> Unit,
) {
    private val preview = ThemePreview(activity)
    private var landscape: Boolean =
        activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private var source: com.fskeyboard.ime.ui.BackdropSource? = null
    private var srcW = 0
    private var srcH = 0
    private var dragging = false
    private var binding = false

    /** The place the drawable was last given. The bitmap on screen matches it. */
    private var shownPos = ImagePosition()
    private var livePos = ImagePosition()
    private var startPos = ImagePosition()
    private var focusX = 0f
    private var focusY = 0f
    private var dx = 0f
    private var dy = 0f
    private var zoomBy = 1f

    private lateinit var zoomBar: SeekBar
    private lateinit var xBar: SeekBar
    private lateinit var yBar: SeekBar
    private lateinit var zoomCaption: TextView
    private lateinit var xCaption: TextView
    private lateinit var yCaption: TextView
    private lateinit var portraitChip: TextView
    private lateinit var landscapeChip: TextView

    val view: View = build()

    private fun build(): View {
        val deviceLandscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = LinearLayout(activity).apply {
            orientation = if (deviceLandscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        preview.rowDp = host.rowDp()
        preview.landscapeRowDp = host.landscapeRowDp()

        val previewBox = FrameLayout(activity)
        previewBox.addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val surface = Surface()
        surface.contentDescription = activity.getString(R.string.theme_position_surface)
        previewBox.addView(surface, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val previewParams = if (deviceLandscape) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(previewBox, previewParams)

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, activity.dp(12))
            setBackgroundResource(R.drawable.settings_card)
        }
        val controls = ScrollView(activity).apply {
            val holder = FrameLayout(activity).apply {
                val edge = activity.dp(SettingsKit.EDGE_DP)
                setPadding(edge, activity.dp(10), edge, activity.dp(24))
                addView(column)
            }
            addView(holder)
        }
        val controlParams = if (deviceLandscape) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(controls, controlParams)

        column.addView(ThemeViews.heading(activity, activity.getString(R.string.theme_position_title)))
        column.addView(ThemeViews.note(activity, activity.getString(R.string.theme_position_hint)))

        val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val done = ThemeViews.button(activity, activity.getString(R.string.theme_position_done)) { finishScreen() }
        val center = ThemeViews.button(activity, activity.getString(R.string.theme_position_center)) {
            host.oneShot { spec ->
                val now = spec.image(host.night()).position(landscape)
                ThemeEdits.position(spec, host.night(), landscape, now.copy(x = 50, y = 50))
            }
            refresh()
        }
        buttons.addView(done, gap())
        buttons.addView(center, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(buttons, ThemeViews.inset(activity, top = 2, bottom = 0))

        val orientationRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        portraitChip = ThemeViews.chip(activity, activity.getString(R.string.theme_position_portrait), !landscape) { setLandscape(false) }
        landscapeChip = ThemeViews.chip(activity, activity.getString(R.string.theme_position_landscape), landscape) { setLandscape(true) }
        orientationRow.addView(portraitChip, gap())
        orientationRow.addView(landscapeChip)
        column.addView(ThemeViews.heading(activity, activity.getString(R.string.theme_position_orientation)))
        column.addView(orientationRow, ThemeViews.inset(activity, bottom = 4))

        zoomCaption = caption()
        zoomBar = bar(ZOOM_MIN, ZOOM_MAX, activity.getString(R.string.theme_position_zoom))
        xCaption = caption()
        xBar = bar(0, 100, activity.getString(R.string.theme_position_x))
        yCaption = caption()
        yBar = bar(0, 100, activity.getString(R.string.theme_position_y))
        column.addView(zoomCaption)
        column.addView(zoomBar, barParams())
        column.addView(xCaption)
        column.addView(xBar, barParams())
        column.addView(yCaption)
        column.addView(yBar, barParams())

        // A key press or a screen reader moves a slider without a touch, so that move is its own step.
        var tracking = false
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                showCaptions()
                if (binding || !fromUser) return
                val place = ImagePosition(xBar.progress, yBar.progress, zoomBar.progress / 100f)
                if (!tracking) host.beginStep()
                host.setSpec(ThemeEdits.position(host.spec(), host.night(), landscape, place))
                if (!tracking) host.endStep()
                refresh()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                tracking = true
                host.beginStep()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                tracking = false
                host.endStep()
            }
        }
        zoomBar.setOnSeekBarChangeListener(listener)
        xBar.setOnSeekBarChangeListener(listener)
        yBar.setOnSeekBarChangeListener(listener)
        return root
    }

    private fun caption(): TextView = SettingsKit.name(activity, "").apply {
        setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(8), activity.dp(SettingsKit.ROW_PAD_DP), 0)
    }

    private fun bar(low: Int, high: Int, label: String): SeekBar = SettingsSeekBar(activity, null).apply {
        min = low
        max = high
        minimumHeight = activity.dp(48)
        contentDescription = label
    }

    private fun gap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(0, 0, activity.dp(8), 0)
    }

    private fun barParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun showCaptions() {
        zoomCaption.text = activity.getString(
            R.string.theme_slider_caption,
            activity.getString(R.string.theme_position_zoom),
            "${zoomBar.progress}%",
        )
        xCaption.text = activity.getString(
            R.string.theme_slider_caption,
            activity.getString(R.string.theme_position_x),
            "${xBar.progress}%",
        )
        yCaption.text = activity.getString(
            R.string.theme_slider_caption,
            activity.getString(R.string.theme_position_y),
            "${yBar.progress}%",
        )
        if (Build.VERSION.SDK_INT >= 30) {
            zoomBar.stateDescription = "${zoomBar.progress}%"
            xBar.stateDescription = "${xBar.progress}%"
            yBar.stateDescription = "${yBar.progress}%"
        }
    }

    private fun setLandscape(value: Boolean) {
        if (landscape == value) return
        landscape = value
        ThemeViews.markChip(portraitChip, !landscape)
        ThemeViews.markChip(landscapeChip, landscape)
        refresh()
    }

    /** Called when the screen opens, and after anything changed the theme. */
    fun open() {
        refresh()
    }

    fun refresh() {
        val spec = host.spec()
        val night = host.night()
        val dir = host.dir()
        val now = themeBackdropSource(spec, night, dir)
        if (now != source) {
            source = now
            val size = now?.let { ThemeImageInfo.size(activity, it) }
            srcW = size?.first ?: 0
            srcH = size?.second ?: 0
        }
        val dm = activity.resources.displayMetrics
        val longEdge = max(dm.widthPixels, dm.heightPixels)
        val shortEdge = min(dm.widthPixels, dm.heightPixels)
        preview.virtualWidthPx = if (landscape) longEdge else shortEdge
        preview.keysAlpha = if (dragging) KEYS_DRAGGING else KEYS_FADED
        preview.bind(spec, night, landscape, PreviewPanel.ZHUYIN, false, dir)
        preview.setActive(true)
        shownPos = spec.image(night).position(landscape)
        if (!dragging) livePos = shownPos
        binding = true
        zoomBar.progress = (shownPos.zoom * 100f).roundToInt().coerceIn(ZOOM_MIN, ZOOM_MAX)
        xBar.progress = shownPos.x
        yBar.progress = shownPos.y
        binding = false
        showCaptions()
    }

    fun setActive(active: Boolean) {
        preview.setActive(active)
    }

    fun release() {
        preview.release()
    }

    private fun finishScreen() {
        preview.setActive(false)
        onDone()
    }

    private fun applyGesture() {
        if (srcW <= 0 || srcH <= 0) return
        val vw = preview.virtualWidth()
        val vh = preview.virtualHeight()
        if (vw <= 0 || vh <= 0) return
        livePos = ImageGesture.moved(srcW, srcH, vw, vh, startPos, dx, dy, zoomBy)
        val from = coverCrop(srcW, srcH, vw, vh, shownPos) ?: return
        // The stored place is whole percents. The drag follows the exact crop, or it would move in steps.
        val to = ImageGesture.movedCrop(srcW, srcH, vw, vh, startPos, dx, dy, zoomBy) ?: return
        val live = ImageGesture.live(from, to, vw, vh) ?: return
        preview.backdrop.setLiveTransform(live.scaleX, live.offsetX, live.scaleY, live.offsetY)
        binding = true
        zoomBar.progress = (livePos.zoom * 100f).roundToInt().coerceIn(ZOOM_MIN, ZOOM_MAX)
        xBar.progress = livePos.x
        yBar.progress = livePos.y
        binding = false
        showCaptions()
    }

    private fun setFade(drag: Boolean) {
        dragging = drag
        preview.keysAlpha = if (drag) KEYS_DRAGGING else KEYS_FADED
    }

    private inner class Surface : View(activity) {
        /**
         * It covers the preview and asks for no room of its own. A plain view asked for the whole
         * screen, which pushed the sliders and the done button off the bottom.
         */
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val exact = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
            setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                if (exact) MeasureSpec.getSize(heightMeasureSpec) else 0,
            )
        }

        private val detector = ScaleGestureDetector(
            activity,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    zoomBy *= detector.scaleFactor
                    applyGesture()
                    return true
                }
            },
        )

        private fun rebase(event: MotionEvent, skip: Int) {
            startPos = livePos
            zoomBy = 1f
            dx = 0f
            dy = 0f
            focusX = focus(event, skip, horizontal = true)
            focusY = focus(event, skip, horizontal = false)
        }

        private fun focus(event: MotionEvent, skip: Int, horizontal: Boolean): Float {
            var sum = 0f
            var count = 0
            for (i in 0 until event.pointerCount) {
                if (i == skip) continue
                sum += if (horizontal) event.getX(i) else event.getY(i)
                count++
            }
            return if (count == 0) 0f else sum / count
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (srcW <= 0 || srcH <= 0) return false
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    host.beginStep()
                    livePos = shownPos
                    setFade(true)
                    rebase(event, -1)
                }
                MotionEvent.ACTION_POINTER_DOWN -> rebase(event, -1)
                MotionEvent.ACTION_POINTER_UP -> rebase(event, event.actionIndex)
                MotionEvent.ACTION_MOVE -> {
                    val k = preview.scale()
                    dx = (focus(event, -1, horizontal = true) - focusX) / k
                    dy = (focus(event, -1, horizontal = false) - focusY) / k
                    applyGesture()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    setFade(false)
                    if (livePos != shownPos) {
                        host.setSpec(ThemeEdits.position(host.spec(), host.night(), landscape, livePos))
                        refresh()
                    } else {
                        preview.backdrop.clearLiveTransform()
                        refresh()
                    }
                    host.endStep()
                }
            }
            return true
        }
    }

    private companion object {
        const val ZOOM_MIN = 100
        const val ZOOM_MAX = 300
        const val KEYS_FADED = 0.45f
        const val KEYS_DRAGGING = 0.2f
    }
}

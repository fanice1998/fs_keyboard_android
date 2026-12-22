package com.fskeyboard.ime.handwriting

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.CursorAnchorInfo
import android.widget.FrameLayout
import com.fskeyboard.ime.ink.InkLanguage
import com.fskeyboard.ime.ink.InkModels
import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkRequest
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.ink.MixedScriptRecognizer
import com.fskeyboard.ime.ink.MlKitInkRecognizer

/** What the system handwriting session needs from the service. All calls are on the main thread. */
internal interface SystemHandwritingHost {
    fun commit(text: String)
    fun textBefore(): String
    /** Starts or stops [CursorAnchorInfo] updates, which come back through [SystemHandwritingSession.onCursorAnchorInfo]. */
    fun monitorCursor(on: Boolean)

    /**
     * Deletes the text under [area] (screen coordinates) with a handwriting delete gesture, when the
     * editor supports it. Calls [result] once with whether it worked; false means use the fallback.
     */
    fun deleteGesture(area: Box, result: (Boolean) -> Unit) = result(false)

    /** Deletes [count] characters before the cursor. */
    fun deleteBeforeCursor(count: Int) = Unit

    /** The keyboard window's box in screen coordinates, or null when unknown. */
    fun keyboardBounds(): Box? = null

    /** Gives a pen event that started on the keyboard to the keyboard window (screen coordinates in rawX/rawY). */
    fun dispatchToKeyboard(event: MotionEvent) = Unit

    /** Ends the system handwriting session so the next pen touch goes straight to the keyboard. */
    fun finishHandwriting() = Unit
}

/**
 * One system stylus handwriting session: draws ink in the system's ink window, previews the first
 * candidate at the cursor after each stroke, and commits it once the pen pauses. The timing lives in
 * [InkFlow]. Models that are not yet downloaded are not fetched here; [start] refuses so the system
 * does not enter handwriting (the panel downloads them).
 */
internal class SystemHandwritingSession(
    private val context: Context,
    private val host: SystemHandwritingHost,
    private val englishEnabled: () -> Boolean,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val source = SystemHandwritingSource()
    private var recognizer: MixedScriptRecognizer? = null
    private var inkView: InkSurface? = null
    private var ticket = 0
    private var active = false
    private var charBoxes: Map<Int, Box> = emptyMap() // text offset -> box in screen coordinates
    private var cursorIndex = -1

    private val scheduler = object : InkScheduler {
        override fun postDelayed(task: Runnable, delayMillis: Long) {
            handler.postDelayed(task, delayMillis)
        }

        override fun cancel(task: Runnable) = handler.removeCallbacks(task)
    }

    private val flow = InkFlow(
        scheduler,
        source.collector,
        recognize = ::recognize,
        classify = ::classify,
        listener = object : InkFlow.Listener {
            override fun onGesture(gesture: InkGesture, sent: List<InkStroke>) =
                this@SystemHandwritingSession.onGesture(gesture, sent)

            override fun onInkChanged() {
                inkView?.update(source.collector)
            }

            override fun onCommit(text: String?, sent: List<InkStroke>) {
                if (text != null) host.commit(text)
                inkView?.playCommit(sent)
            }

            override fun onPreview(text: String?) {
                inkView?.setPreview(text)
            }
        },
    )

    /**
     * Called from onStartStylusHandwriting, which must answer synchronously. Returns false when the
     * Chinese model is not known to be downloaded, so the system does not start handwriting.
     */
    fun start(window: Window?): Boolean {
        if (!InkModels.chineseReady) return false
        active = true
        source.reset()
        ticket++
        flow.start()
        if (window != null) {
            val surface = InkSurface(context)
            val root = FrameLayout(context)
            root.addView(surface, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setContentView(root)
            inkView = surface
        }
        host.monitorCursor(true)
        loadRecognizer()
        return true
    }

    private fun loadRecognizer() {
        if (recognizer != null) return
        val mine = ticket
        InkModels.isDownloaded(InkLanguage.CHINESE) { zh ->
            if (mine != ticket || !active || !zh) return@isDownloaded
            val withEnglish = englishEnabled()
            if (!withEnglish) {
                recognizer = MixedScriptRecognizer(MlKitInkRecognizer(InkLanguage.CHINESE), null)
                return@isDownloaded
            }
            InkModels.isDownloaded(InkLanguage.ENGLISH) { en ->
                if (mine != ticket || !active) return@isDownloaded
                recognizer = MixedScriptRecognizer(
                    MlKitInkRecognizer(InkLanguage.CHINESE),
                    if (en) MlKitInkRecognizer(InkLanguage.ENGLISH) else null,
                )
            }
        }
    }

    private val penRouter = PenRouter()

    fun onMotionEvent(event: MotionEvent) {
        if (!active) return
        val decision = penRouter.onEvent(
            event.actionMasked,
            event.rawX,
            event.rawY,
            host.keyboardBounds(),
            !source.collector.isEmpty,
        )
        if (decision.target == PenRouter.Target.KEYBOARD) {
            if (decision.flushInk) flow.flush()
            host.dispatchToKeyboard(event)
            // Finishing makes the system stop the session, which drops a recognition still running;
            // so wait for the pending ink to be sent first (at most FINISH_WAIT_MILLIS).
            if (decision.finish) flow.whenSettled(FINISH_WAIT_MILLIS) { host.finishHandwriting() }
            return
        }
        if (!source.onMotionEvent(event)) return
        flow.onPenEvent()
    }

    fun onCursorAnchorInfo(info: CursorAnchorInfo) {
        inkView?.setCursor(info)
        readCharacters(info)
    }

    /** Remembers the screen boxes of the characters around the cursor, for gesture checks. */
    private fun readCharacters(info: CursorAnchorInfo) {
        val sel = info.selectionStart
        val next = HashMap<Int, Box>()
        if (sel >= 0) {
            val r = RectF()
            for (i in maxOf(0, sel - CHAR_WINDOW) until sel + CHAR_WINDOW) {
                val raw = info.getCharacterBounds(i) ?: continue
                r.set(raw)
                info.matrix.mapRect(r)
                if (r.width() > 0f && r.height() > 0f) next[i] = Box(r.left, r.top, r.right, r.bottom)
            }
        }
        charBoxes = next
        cursorIndex = sel
    }

    /** Decides at commit time whether the pen strokes are a gesture; null means writing. */
    private fun classify(strokes: List<InkStroke>): InkGesture? {
        val boxes = charBoxes.values
        if (boxes.isEmpty()) return null
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val local = boxes.map { Box(it.left - o[0], it.top - o[1], it.right - o[0], it.bottom - o[1]) }
        val charHeight = local.sumOf { it.height.toDouble() }.toFloat() / local.size
        return InkGestures.classify(strokes, GestureContext(charHeight, local))
    }

    private fun onGesture(gesture: InkGesture, sent: List<InkStroke>) {
        when (gesture) {
            is InkGesture.Scribble -> {
                inkView?.fadeOut(sent)
                val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
                val b = gesture.bounds
                val area = Box(b.left + o[0], b.top + o[1], b.right + o[0], b.bottom + o[1])
                val mine = ticket
                host.deleteGesture(area) { ok ->
                    if (!ok && mine == ticket && active) deleteCoveredBeforeCursor(area)
                }
            }
        }
    }

    /** Fallback: deletes the run of characters right before the cursor that [area] covers. */
    private fun deleteCoveredBeforeCursor(area: Box) {
        var i = cursorIndex - 1
        var count = 0
        while (i >= 0) {
            val box = charBoxes[i] ?: break
            if (!InkGestures.overlapsText(area, box)) break
            count++
            i--
        }
        if (count > 0) host.deleteBeforeCursor(count)
    }

    private fun recognize(strokes: List<InkStroke>, done: (String?) -> Unit) {
        val mixed = recognizer ?: return
        val request = InkRequest(
            strokes,
            InkRequest.trimContext(host.textBefore()),
            writingWidth(strokes),
            writingHeight(strokes),
        )
        mixed.recognize(request) { result ->
            if (active) done(result.getOrNull()?.merged?.firstOrNull())
        }
    }

    // The writing area is the box around these strokes (at least one character tall), not the
    // whole ink window, which ML Kit would read as one huge line.
    private fun writingWidth(strokes: List<InkStroke>): Float = bounds(strokes).width().coerceAtLeast(minSide())

    private fun writingHeight(strokes: List<InkStroke>): Float = bounds(strokes).height().coerceAtLeast(minSide())

    private fun minSide(): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        MIN_AREA_DP,
        context.resources.displayMetrics,
    )

    /** Ends the session. Pending recognition is dropped. */
    fun stop() {
        active = false
        ticket++
        flow.stop()
        source.reset()
        host.monitorCursor(false)
        inkView?.release()
        inkView = null
    }

    fun close() {
        stop()
        recognizer?.close()
        recognizer = null
    }

    private class Ghost(val path: Path, val bounds: RectF, val target: PointF, val fadeOnly: Boolean = false) {
        var progress = 0f
    }

    private class InkSurface(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK_COLOR
            style = Paint.Style.STROKE
            strokeWidth = 4f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            alpha = 128
        }
        private var path = Path() // finished strokes
        private var doneRevision = -1
        private val livePath = Path() // the stroke being drawn, only new points are added
        private var liveCount = 0
        private val liveTail = PointF() // the last smoothed point, where livePath ends
        private var liveLast: InkPoint? = null
        private var lastBounds: RectF? = null
        private var preview: String? = null
        private var cursor: PointF? = null // in this view's coordinates: right of the cursor, baseline
        private var markerTop = 0f
        private var markerBottom = 0f
        private var reportedBaseline = Float.NaN
        private var prevChar: Box? = null // the character before the cursor, this view's coordinates
        private var textSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            18f,
            context.resources.displayMetrics,
        )
        private val ghosts = ArrayList<Ghost>()
        private val animators = ArrayList<ValueAnimator>()

        // Ask for pen moves as they happen instead of batched to the frame (API 31+).
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (Build.VERSION.SDK_INT >= 31) requestUnbufferedDispatch(android.view.InputDevice.SOURCE_STYLUS)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (Build.VERSION.SDK_INT < 31 && event.actionMasked == MotionEvent.ACTION_DOWN) {
                requestUnbufferedDispatch(event)
            }
            return super.dispatchTouchEvent(event)
        }

        /** Redraws now: finished strokes are rebuilt only when they change, the live stroke only adds new points. */
        fun update(collector: StrokeCollector) {
            if (collector.doneRevision != doneRevision) {
                doneRevision = collector.doneRevision
                val next = Path()
                val strokes = collector.strokes
                strokes.forEach { next.addPath(strokePath(it)) }
                path = next
                if (strokes.isNotEmpty()) lastBounds = bounds(strokes)
            }
            val live = collector.currentPoints
            if (live.size < liveCount || live.isEmpty()) {
                livePath.reset()
                liveCount = 0
                liveLast = null
            }
            if (live.isNotEmpty()) {
                if (liveCount == 0) {
                    livePath.moveTo(live[0].x, live[0].y)
                    liveTail.set(live[0].x, live[0].y)
                    liveCount = 1
                }
                for (i in liveCount until live.size) {
                    val prev = live[i - 1]
                    val cur = live[i]
                    val mx = (prev.x + cur.x) / 2f
                    val my = (prev.y + cur.y) / 2f
                    livePath.quadTo(prev.x, prev.y, mx, my)
                    liveTail.set(mx, my)
                }
                liveCount = live.size
                liveLast = live.last()
            }
            invalidate()
        }

        fun setPreview(text: String?) {
            preview = text
            invalidate()
        }

        fun setCursor(info: CursorAnchorInfo) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            if (!info.insertionMarkerHorizontal.isNaN()) {
                val pts = floatArrayOf(
                    info.insertionMarkerHorizontal, info.insertionMarkerTop,
                    info.insertionMarkerHorizontal, info.insertionMarkerBottom,
                )
                info.matrix.mapPoints(pts)
                markerTop = pts[1] - loc[1]
                markerBottom = pts[3] - loc[1]
                reportedBaseline = if (info.insertionMarkerBaseline.isNaN()) Float.NaN else {
                    val b = floatArrayOf(info.insertionMarkerHorizontal, info.insertionMarkerBaseline)
                    info.matrix.mapPoints(b)
                    b[1] - loc[1]
                }
                cursor = PointF(pts[0] - loc[0], pts[3] - loc[1])
            }
            val sel = info.selectionStart
            val raw = if (sel > 0) info.getCharacterBounds(sel - 1) else null
            prevChar = raw?.let {
                val r = RectF(it)
                info.matrix.mapRect(r)
                if (r.height() > 0f) Box(r.left - loc[0], r.top - loc[1], r.right - loc[0], r.bottom - loc[1]) else null
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val size = info.textAppearanceInfo?.textSize ?: 0f
                // The editor's size is in its own coordinates; the matrix scales it to the screen.
                if (size > 0f) textSizePx = size * info.matrix.mapRadius(1f)
            }
            invalidate()
        }

        /** Where the preview text goes: next to the cursor, on the line of the text before it. */
        private fun previewSpot(): PointF? {
            val c = cursor ?: return null
            previewPaint.textSize = 1f
            val fm = previewPaint.fontMetrics
            val spot = PreviewLayout.compute(
                cursorX = c.x,
                markerTop = markerTop,
                markerBottom = markerBottom,
                prevChar = prevChar,
                fallbackSize = textSizePx,
                ascent = fm.ascent,
                descent = fm.descent,
                gap = 2f * density,
                reportedBaseline = reportedBaseline,
            )
            previewPaint.textSize = spot.textSize
            return PointF(spot.x, spot.baseline)
        }

        /** Where text is going to land: the cursor, or just below-left of the last stroke. */
        private fun target(): PointF {
            cursor?.let { return PointF(it.x, it.y) }
            val b = lastBounds ?: return PointF(0f, textSizePx)
            return PointF(b.left, b.bottom + textSizePx)
        }

        /** Shrinks the sent strokes into the cursor, or just drops them with reduced motion. */
        fun playCommit(sent: List<InkStroke>) = play(sent, fadeOnly = false)

        /** Fades the strokes out where they are (a gesture, nothing is sent to the cursor). */
        fun fadeOut(sent: List<InkStroke>) = play(sent, fadeOnly = true)

        /** Where this view sits on the screen. */
        fun screenOrigin(): IntArray = IntArray(2).also { getLocationOnScreen(it) }

        private fun play(sent: List<InkStroke>, fadeOnly: Boolean) {
            if (sent.isEmpty() || reducedMotion()) return
            val all = Path()
            sent.forEach { all.addPath(strokePath(it)) }
            val box = bounds(sent)
            val ghost = Ghost(all, box, if (fadeOnly) PointF(box.centerX(), box.centerY()) else target(), fadeOnly)
            ghosts.add(ghost)
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (fadeOnly) FADE_ANIM_MILLIS else COMMIT_ANIM_MILLIS
                addUpdateListener {
                    ghost.progress = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        ghosts.remove(ghost)
                        animators.remove(animation)
                        invalidate()
                    }
                })
            }
            animators.add(animator)
            animator.start()
        }

        private fun reducedMotion(): Boolean =
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

        fun release() {
            animators.toList().forEach { it.cancel() }
            ghosts.clear()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(path, inkPaint)
            liveLast?.let { last ->
                canvas.drawPath(livePath, inkPaint)
                canvas.drawLine(liveTail.x, liveTail.y, last.x, last.y, inkPaint)
            }
            val text = preview
            if (!text.isNullOrEmpty()) {
                val at = previewSpot()
                if (at != null) {
                    canvas.drawText(text, at.x, at.y, previewPaint)
                } else {
                    previewPaint.textSize = textSizePx
                    val fallback = target()
                    canvas.drawText(text, fallback.x, fallback.y, previewPaint)
                }
            }
            for (ghost in ghosts) {
                val t = ghost.progress
                val scale = if (ghost.fadeOnly) 1f else 1f - 0.9f * t
                val cx = ghost.bounds.centerX()
                val cy = ghost.bounds.centerY()
                val save = canvas.save()
                if (!ghost.fadeOnly) canvas.translate((ghost.target.x - cx) * t, (ghost.target.y - cy) * t)
                canvas.scale(scale, scale, cx, cy)
                inkPaint.alpha = (255 * (1f - t)).toInt()
                canvas.drawPath(ghost.path, inkPaint)
                inkPaint.alpha = 255
                canvas.restoreToCount(save)
            }
        }
    }

    private companion object {
        const val MIN_AREA_DP = 48f
        const val FINISH_WAIT_MILLIS = 1000L
        const val COMMIT_ANIM_MILLIS = 200L
        const val FADE_ANIM_MILLIS = 150L
        const val CHAR_WINDOW = 300 // characters on each side of the cursor whose boxes we read
        const val INK_COLOR = 0xFF3D8BFD.toInt()

        /** A smooth path through the stroke's points. */
        fun strokePath(stroke: InkStroke): Path {
            val out = Path()
            val pts = stroke.points
            if (pts.isEmpty()) return out
            out.moveTo(pts[0].x, pts[0].y)
            if (pts.size == 1) {
                out.lineTo(pts[0].x, pts[0].y)
                return out
            }
            for (i in 1 until pts.size) {
                val prev = pts[i - 1]
                val cur = pts[i]
                out.quadTo(prev.x, prev.y, (prev.x + cur.x) / 2f, (prev.y + cur.y) / 2f)
            }
            out.lineTo(pts.last().x, pts.last().y)
            return out
        }

        fun bounds(strokes: List<InkStroke>): RectF {
            var l = Float.MAX_VALUE
            var t = Float.MAX_VALUE
            var r = -Float.MAX_VALUE
            var b = -Float.MAX_VALUE
            for (s in strokes) for (p in s.points) {
                if (p.x < l) l = p.x
                if (p.x > r) r = p.x
                if (p.y < t) t = p.y
                if (p.y > b) b = p.y
            }
            return if (l > r) RectF() else RectF(l, t, r, b)
        }
    }
}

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

internal const val DELETE_GESTURE_SUCCESS = 1
internal const val DELETE_GESTURE_UNSUPPORTED = -1

/** The editor's answer to a text bounds request. [code] is a framework result code or one of ours. */
internal class TextBounds(val code: Int, val boxes: List<Box>, val offsets: List<Int> = emptyList()) {
    init {
        require(offsets.isEmpty() || offsets.size == boxes.size) { "offsets must match boxes" }
    }

    /** The boxes by text offset (screen coordinates); empty when the editor gave no offsets. */
    fun positioned(): Map<Int, Box> =
        if (offsets.size == boxes.size) offsets.zip(boxes).toMap() else emptyMap()

    companion object {
        const val SUCCESS = 1
        const val UNSUPPORTED = 2
        const val FAILED = 3
        const val CANCELLED = 4
        const val TIMEOUT = -2
        const val NOT_ASKED = -1

        fun name(code: Int): String = when (code) {
            SUCCESS -> "成功"
            UNSUPPORTED -> "不支援"
            FAILED -> "失敗"
            CANCELLED -> "取消"
            TIMEOUT -> "逾時"
            NOT_ASKED -> "沒問"
            else -> "代碼$code"
        }
    }
}

/** What the system handwriting session needs from the service. All calls are on the main thread. */
internal interface SystemHandwritingHost {
    fun commit(text: String)
    fun textBefore(): String
    /** Starts or stops [CursorAnchorInfo] updates, which come back through [SystemHandwritingSession.onCursorAnchorInfo]. */
    fun monitorCursor(on: Boolean)

    /**
     * Deletes the text under [area] (screen coordinates) with a handwriting delete gesture, when the
     * editor supports it. Calls [result] once with the editor's result code ([DELETE_GESTURE_SUCCESS]
     * when it worked, [DELETE_GESTURE_UNSUPPORTED] when it was not even tried).
     */
    fun deleteGesture(area: Box, result: (Int) -> Unit) = result(DELETE_GESTURE_UNSUPPORTED)

    /**
     * Asks the editor for the boxes of the characters under [area] (screen coordinates), which does
     * not depend on composing text. Calls [result] once; boxes are in screen coordinates.
     */
    fun requestTextBounds(area: Box, result: (TextBounds) -> Unit) = result(TextBounds(TextBounds.UNSUPPORTED, emptyList()))

    /**
     * Selects the text under [area] (screen coordinates) with a handwriting select gesture, when the
     * editor supports it. Calls [result] like [deleteGesture].
     */
    fun selectGesture(area: Box, result: (Int) -> Unit) = result(DELETE_GESTURE_UNSUPPORTED)

    /** Selects the text [start, end) with the input connection. */
    fun selectRange(start: Int, end: Int) = Unit

    /** True when the field takes several lines (`TYPE_TEXT_FLAG_MULTI_LINE`). */
    fun isMultiLine(): Boolean = false

    /** Moves the cursor to [position] and commits a line break there. */
    fun newlineAt(position: Int) = Unit

    /** Puts a space at text offset [position]. */
    fun insertSpaceAt(position: Int) = Unit

    /** Removes the text [start, end) (a space) with the input connection. */
    fun removeRange(start: Int, end: Int) = Unit

    /** Simple names of the handwriting gestures the editor supports, e.g. `DeleteGesture`. */
    fun editorGestures(): List<String> = emptyList()

    /** Up to [count] characters before and after the cursor (before, after). */
    fun textAround(count: Int): Pair<String, String> = "" to ""

    /**
     * Gets the real boxes (screen coordinates, by text offset) of the characters in [start, end) by
     * making them composing text for a moment. Always ends the composing text, then calls [result]
     * once; the map is empty when no boxes came back.
     */
    fun probeCharBoxes(start: Int, end: Int, result: (Map<Int, Box>) -> Unit) = result(emptyMap())

    /** Removes text with the input connection, following [plan]. */
    fun applyDelete(plan: DeletePlan) = Unit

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
    private val gestureLog: GestureLog? = null,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val source = SystemHandwritingSource()
    private var recognizer: MixedScriptRecognizer? = null
    private var inkView: InkSurface? = null
    private var ticket = 0
    private var active = false
    private var charBoxes: Map<Int, Box> = emptyMap() // text offset -> box in screen coordinates
    private var cursorIndex = -1
    private var lineBoxes: List<Box> = emptyList() // visible line boxes, screen coordinates
    private var markerHeight = 0f // insertion marker height
    private var textSizeScreen = 0f // editor text size on screen
    private var markerX = Float.NaN // insertion marker x on screen
    private var markerTopScreen = 0f
    private var markerBottomScreen = 0f
    private var editorBounds: Box? = null // the editor's visible box on screen
    private val measurePaint = Paint()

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
        judge = ::judge,
        looksLikeGesture = ::looksLikeGesture,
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
        val lines = ArrayList<Box>()
        if (Build.VERSION.SDK_INT >= 34) {
            val r = RectF()
            for (raw in info.visibleLineBounds) {
                r.set(raw)
                info.matrix.mapRect(r)
                if (r.width() > 0f && r.height() > 0f) lines.add(Box(r.left, r.top, r.right, r.bottom))
            }
        }
        lineBoxes = lines
        markerHeight = if (info.insertionMarkerHorizontal.isNaN()) 0f else {
            val pts = floatArrayOf(info.insertionMarkerHorizontal, info.insertionMarkerTop, info.insertionMarkerHorizontal, info.insertionMarkerBottom)
            info.matrix.mapPoints(pts)
            markerX = pts[0]
            markerTopScreen = pts[1]
            markerBottomScreen = pts[3]
            pts[3] - pts[1]
        }
        if (info.insertionMarkerHorizontal.isNaN()) markerX = Float.NaN
        editorBounds = if (Build.VERSION.SDK_INT >= 33) {
            info.editorBoundsInfo?.editorBounds?.let {
                val r = RectF(it)
                info.matrix.mapRect(r)
                if (r.width() > 0f && r.height() > 0f) Box(r.left, r.top, r.right, r.bottom) else null
            }
        } else {
            null
        }
        textSizeScreen = if (Build.VERSION.SDK_INT >= 33) {
            val size = info.textAppearanceInfo?.textSize ?: 0f
            if (size > 0f) size * info.matrix.mapRadius(1f) else 0f
        } else {
            0f
        }
    }

    /** The usable height sources, for the log and for [unitHeight]. */
    private fun unitSources(): List<Pair<String, Float>> {
        val chars = charBoxes.values
        val lines = lineBoxes
        return listOf(
            "char" to if (chars.isNotEmpty()) (chars.sumOf { it.height.toDouble() } / chars.size).toFloat() else 0f,
            "line" to if (lines.isNotEmpty()) (lines.sumOf { it.height.toDouble() } / lines.size).toFloat() else 0f,
            "marker" to markerHeight,
            "text" to textSizeScreen,
        )
    }

    /** About one character's height in px: the median of the character boxes, line boxes, cursor and text size. */
    private fun unitHeight(): Float = InkGestures.medianUnit(unitSources().map { it.second })

    private fun describeSources(unit: Float): String =
        unitSources().joinToString(" ") { "${it.first}=${if (it.second > 0f) it.second.toInt().toString() else "-"}" } +
            " → 用 ${unit.toInt()}"

    private fun toLocal(boxes: Collection<Box>, o: IntArray): List<Box> =
        boxes.map { Box(it.left - o[0], it.top - o[1], it.right - o[0], it.bottom - o[1]) }

    /** The characters around the cursor laid out from the cursor's position and the text, in screen coordinates. */
    private fun estimateChars(): List<EstimatedChar> {
        val height = markerBottomScreen - markerTopScreen
        if (markerX.isNaN() || height <= 0f || cursorIndex < 0) return emptyList()
        val (before, after) = host.textAround(ESTIMATE_CHARS)
        measurePaint.textSize = if (textSizeScreen > 0f) textSizeScreen else height * 0.8f
        return TextEstimator.layout(
            markerX, markerTopScreen, markerBottomScreen, cursorIndex, before, after, editorBounds,
        ) { measurePaint.measureText(it) }
    }

    private fun looksLikeGesture(strokes: List<InkStroke>): Boolean =
        InkGestures.shape(strokes, unitHeight()).gesture != null

    /** One record for the gesture log; the pieces are filled in as the decision goes. */
    private class Entry(val support: String) {
        val parts = ArrayList<String>()
        fun add(part: String) { parts.add(part) }
    }

    private var entry: Entry? = null

    private fun writeLog(e: Entry?) {
        val log = gestureLog ?: return
        if (e == null || !log.recording) return
        val time = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        log.add(time + " | " + e.parts.joinToString(" | "))
    }

    /**
     * Decides at commit time whether the pen strokes are a gesture; answers null for writing.
     * Looks at the shape first; only a scribble-like stroke asks the editor for the character boxes
     * under it, so ordinary writing is never held up.
     */
    private fun judge(strokes: List<InkStroke>, done: (InkGesture?) -> Unit) {
        val unit = unitHeight()
        val shape = InkGestures.shape(strokes, unit)
        val gestures = host.editorGestures()
        val e = if (strokes.size == 1 && gestureLog?.recording == true) Entry(if (gestures.isEmpty()) "手勢：無" else "手勢：" + gestures.joinToString(",")) else null
        e?.add("字高來源 ${describeSources(unit)}")
        e?.add(
            "外框 %.1fx%.1f 字高 | rev %d | turn %.1fπ | dens %.1f | asp %.1f".format(
                shape.widthUnits, shape.heightUnits,
                shape.metrics?.rev ?: 0, shape.metrics?.turn ?: 0f, shape.metrics?.dens ?: 0f, shape.metrics?.asp ?: 0f,
            ) + " | axial %.2f | curl %.2f".format(shape.metrics?.axial ?: 0f, shape.metrics?.curl ?: 0f),
        )
        if (e != null && unit > 0f) e.add("筆跡 " + InkGestures.inkTrace(strokes[0], unit))
        val scribble = shape.gesture as? InkGesture.Scribble
        if (scribble == null) {
            // Scribble first; only when it is not one, a circle or an underline is considered.
            val kind = SelectGestures.shape(strokes, unit)
            if (kind == null && InsertGestures.shape(strokes, unit)) {
                judgeInsert(strokes[0], unit, e, done)
                return
            }
            if (kind == null && NewlineGestures.shape(strokes, unit)) {
                judgeNewline(strokes[0], unit, e, done)
                return
            }
            if (kind == null && (JoinSplitGestures.splitShape(strokes, unit) || JoinSplitGestures.joinShape(strokes, unit))) {
                judgeJoinSplit(strokes[0], unit, e, done)
                return
            }
            if (kind == null) {
                e?.add("判定：寫字 | ${shape.reason}")
                writeLog(e)
                done(null)
                return
            }
            judgeSelect(strokes[0], kind, unit, e, gestures, done)
            return
        }
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val b = scribble.bounds
        resolveBoxes(b, o, unit / 2f, e) { boxes, ok, bounds, positioned, estimate ->
            conclude(e, scribble, b, o, boxes, ok, bounds, positioned, gestures, estimate, done)
        }
    }

    /**
     * Finds the characters near the stroke, in this order: the editor API, the cursor info, a
     * composing probe, an estimate from the text. Shared by every gesture. [boxes] are in the ink
     * window's coordinates, [positioned] holds boxes by text offset in screen coordinates, [estimate]
     * is non-empty only when the boxes had to be guessed. Not called when the session moved on.
     */
    private fun resolveBoxes(
        b: Box,
        o: IntArray,
        pad: Float,
        e: Entry?,
        found: (boxes: List<Box>, ok: Boolean, bounds: TextBounds, positioned: Map<Int, Box>, estimate: List<EstimatedChar>) -> Unit,
    ) {
        val area = Box(b.left + o[0] - pad, b.top + o[1] - pad, b.right + o[0] + pad, b.bottom + o[1] + pad)
        val mine = ticket
        fetchTextBounds(area) { bounds ->
            // No done() here on purpose: InkFlow keeps no "waiting" state. It drops the answer itself
            // when its own ticket changed (stop/start/new commit), so nothing can get stuck, and a
            // finished session must not send text anyway.
            if (mine != ticket || !active) return@fetchTextBounds
            e?.add("字元框API ${TextBounds.name(bounds.code)} ${bounds.boxes.size}個 | CursorAnchorInfo ${charBoxes.size}個 | 行框 ${lineBoxes.size}")
            val ok = bounds.code == TextBounds.SUCCESS
            val boxes: List<Box> = if (ok) toLocal(bounds.boxes, o) else toLocal(charBoxes.values, o)
            if (boxes.isNotEmpty()) {
                e?.add("字框來源：${if (ok && bounds.boxes.isNotEmpty()) "編輯器API" else "CursorAnchorInfo"} | 推估 0 字")
                val apiBoxes = ok && bounds.boxes.isNotEmpty()
                found(boxes, ok, bounds, if (apiBoxes) bounds.positioned() else charBoxes, emptyList())
                return@fetchTextBounds
            }
            // No boxes from the editor or the cursor info (including an API that says success but
            // gives none): probe the real boxes by briefly composing the cursor's line, and only
            // guess from the text when that gives nothing too.
            CharBoxProbe.resolve(host, cursorIndex, { mine == ticket && active }, ::estimateChars) { outcome ->
                if (mine != ticket || !active) return@resolve
                if (outcome.source == CharBoxProbe.SOURCE_PROBE) {
                    val probed = outcome.chars.associate { it.start to it.box }
                    e?.add("字框來源：試探 | ${probed.size} 字")
                    found(toLocal(probed.values, o), false, bounds, probed, emptyList())
                } else {
                    val estimate = outcome.chars
                    val source = when {
                        estimate.isEmpty() -> "無"
                        ok -> "推估（API 成功但沒有字框）"
                        else -> "推估"
                    }
                    e?.add("字框來源：$source | 推估 ${estimate.size} 字")
                    found(emptyList(), ok, bounds, emptyMap(), estimate)
                }
            }
        }
    }

    /**
     * ∧ between two characters: decides against the resolved character boxes, which all carry their
     * text offset, and moves the cursor there.
     */
    private fun judgeInsert(stroke: InkStroke, unit: Float, e: Entry?, done: (InkGesture?) -> Unit) {
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val b = InkGestures.boxOf(stroke) ?: return done(null)
        e?.add("形狀：∧")
        resolveBoxes(b, o, unit * 1.5f, e) { boxes, ok, bounds, positioned, estimate ->
            // Every box source knows its text offset now (editor API, cursor info, probe, estimate).
            val chars: List<EstimatedChar> = if (estimate.isNotEmpty()) estimate
            else positioned.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
            val local = toLocal(chars.map { it.box }, o)
            val d = InsertGestures.decide(stroke, unit, local)
            e?.add("判定：${if (d.isInsert) "∧ 插入" else "寫字"} | ${d.reason}")
            if (!d.isInsert) {
                writeLog(e)
                done(null)
                return@resolveBoxes
            }
            entry = e
            done(InkGesture.Insert(b, chars[d.after].end))
        }
    }

    /** ┘ between two characters: same box sources as ∧ (all carry their text offset); breaks the line there. */
    private fun judgeNewline(stroke: InkStroke, unit: Float, e: Entry?, done: (InkGesture?) -> Unit) {
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val b = InkGestures.boxOf(stroke) ?: return done(null)
        e?.add("形狀：┘ | " + NewlineGestures.describe(stroke, unit))
        resolveBoxes(b, o, unit * 1.5f, e) { _, _, _, positioned, estimate ->
            val chars: List<EstimatedChar> = if (estimate.isNotEmpty()) estimate
            else positioned.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
            val local = toLocal(chars.map { it.box }, o)
            val d = NewlineGestures.decide(stroke, unit, local)
            e?.add("判定：${if (d.isNewline) "┘ 換行" else "寫字"} | ${d.reason}")
            if (!d.isNewline) {
                writeLog(e)
                done(null)
                return@resolveBoxes
            }
            entry = e
            done(InkGesture.Newline(b, chars[d.after].end))
        }
    }

    /**
     * A short vertical line between two characters (add a space) or a ∪ over a space (remove it).
     * Same box sources as ∧; every box carries its text offset, and the text around the cursor says
     * which characters are spaces.
     */
    private fun judgeJoinSplit(stroke: InkStroke, unit: Float, e: Entry?, done: (InkGesture?) -> Unit) {
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val b = InkGestures.boxOf(stroke) ?: return done(null)
        val split = JoinSplitGestures.splitShapeOf(stroke, unit)
        e?.add("形狀：${if (split) "分開線" else "合併弧"} | " + JoinSplitGestures.describe(stroke, unit))
        resolveBoxes(b, o, unit * 1.5f, e) { _, _, _, positioned, estimate ->
            val chars: List<EstimatedChar> = if (estimate.isNotEmpty()) estimate
            else positioned.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
            val local = toLocal(chars.map { it.box }, o)
            val (before, after) = host.textAround(ESTIMATE_CHARS)
            val texts = chars.map { c ->
                val at = c.start - cursorIndex
                if (at < 0) before.getOrNull(before.length + at) else after.getOrNull(at)
            }
            val spaces = texts.map { it == ' ' || it == '\u3000' }
            val latin = texts.map { JoinSplitGestures.isLatinLetterOrDigit(it) }
            val d = if (split) JoinSplitGestures.decideSplit(stroke, unit, local, spaces, latin)
            else JoinSplitGestures.decideJoin(stroke, unit, local, spaces)
            e?.add("判定：${if (d.isGesture) (if (split) "分開" else "合併") else "寫字"} | ${d.reason}")
            if (!d.isGesture) {
                writeLog(e)
                done(null)
                return@resolveBoxes
            }
            entry = e
            done(
                if (split) InkGesture.Split(b, chars[d.index].end)
                else InkGesture.Join(b, chars[d.index].start, chars[d.index].end),
            )
        }
    }

    /** Circle or underline: decides against the resolved character boxes. */
    private fun judgeSelect(
        stroke: InkStroke,
        kind: SelectKind,
        unit: Float,
        e: Entry?,
        gestures: List<String>,
        done: (InkGesture?) -> Unit,
    ) {
        val o = inkView?.screenOrigin() ?: intArrayOf(0, 0)
        val b = InkGestures.boxOf(stroke) ?: return done(null)
        e?.add("形狀：${kind.label}")
        // An underline sits below its characters, so ask for a taller area.
        resolveBoxes(b, o, unit * 1.5f, e) { boxes, ok, bounds, positioned, estimate ->
            val viaApi = ok && bounds.boxes.isNotEmpty() && estimate.isEmpty()
            // By offset when the boxes know theirs (cursor info, probe, estimate); the editor API's do not.
            val chars: List<EstimatedChar>? = when {
                estimate.isNotEmpty() -> estimate
                viaApi -> null
                else -> positioned.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
            }
            val local = if (chars != null) toLocal(chars.map { it.box }, o) else boxes
            val cursorBox = if (markerX.isNaN() || markerBottomScreen <= markerTopScreen) null
            else Box(markerX - o[0], markerTopScreen - o[1], markerX - o[0], markerBottomScreen - o[1])
            // A flat line is also the underline's shape: through the middle of characters it strikes them out.
            if (kind == SelectKind.UNDERLINE && StrikeGestures.shapeOf(stroke, unit)) {
                e?.add(StrikeGestures.describe(stroke, unit))
                val s = StrikeGestures.decide(stroke, unit, local)
                e?.add("判定：${if (s.isStrike) "橫線刪除" else "不是橫線刪除"} | ${s.reason}")
                if (s.isStrike) {
                    entry = e
                    if (chars != null) {
                        val hit = s.indices.map { chars[it] }
                        val start = hit.minOf { it.start }
                        val end = hit.maxOf { it.end }
                        val area = InkGestures.union(hit.map { it.box })
                        done(
                            InkGesture.Scribble(
                                b,
                                estimated = EstimatedDelete(TextEstimator.planDelete(cursorIndex, start, end), area, end - start),
                            ),
                        )
                    } else if (gestures.contains(DELETE_GESTURE_NAME)) {
                        val u = InkGestures.union(s.indices.map { InkGestures.core(boxes[it]) })
                        done(InkGesture.Scribble(b, deleteArea = Box(u.left + o[0], u.top + o[1], u.right + o[0], u.bottom + o[1])))
                    } else {
                        e?.add("輸入框不支援 DeleteGesture，只淡出墨跡")
                        done(InkGesture.Select(b, kind))
                    }
                    return@resolveBoxes
                }
            }
            val d = SelectGestures.decide(stroke, kind, unit, local, cursorBox)
            e?.add("判定：${if (d.isSelect) kind.label else "寫字"} | ${d.reason}")
            if (!d.isSelect) {
                writeLog(e)
                done(null)
                return@resolveBoxes
            }
            entry = e
            if (chars != null) {
                val hit = d.indices.map { chars[it] }
                done(InkGesture.Select(b, kind, start = hit.minOf { it.start }, end = hit.maxOf { it.end }))
            } else if (gestures.contains(SELECT_GESTURE_NAME)) {
                val u = InkGestures.union(d.indices.map { InkGestures.core(boxes[it]) })
                done(InkGesture.Select(b, kind, area = Box(u.left + o[0], u.top + o[1], u.right + o[0], u.bottom + o[1])))
            } else {
                done(InkGesture.Select(b, kind)) // nothing to select with: just clear the ink
            }
        }
    }

    /**
     * The decision once the character boxes (or an estimate) are known. [boxes] are in the ink
     * window's coordinates; [positioned] holds the same kind of boxes by text offset, in screen
     * coordinates, for deleting by position.
     */
    private fun conclude(
        e: Entry?,
        scribble: InkGesture.Scribble,
        b: Box,
        o: IntArray,
        boxes: List<Box>,
        ok: Boolean,
        bounds: TextBounds,
        positioned: Map<Int, Box>,
        gestures: List<String>,
        estimate: List<EstimatedChar>,
        done: (InkGesture?) -> Unit,
    ) {
        run {
            if (estimate.isNotEmpty()) {
                val covered = TextEstimator.covered(
                    estimate,
                    Box(b.left + o[0], b.top + o[1], b.right + o[0], b.bottom + o[1]),
                    cursorIndex,
                )
                if (covered == null) {
                    e?.add("判定：寫字 | ${InkGestures.Verdict.WRITING_NO_TEXT.reason}")
                    writeLog(e)
                    done(null)
                } else {
                    e?.add("判定：塗鴉 | ${InkGestures.Verdict.SCRIBBLE_ESTIMATED.reason}")
                    entry = e
                    done(scribble.copy(estimated = covered))
                }
                return@run
            }
            val verdict = InkGestures.decide(b, boxes, ok, toLocal(lineBoxes, o), gestures.contains(DELETE_GESTURE_NAME))
            e?.add("判定：${if (verdict.isScribble) "塗鴉" else "寫字"} | ${verdict.reason}")
            if (!verdict.isScribble) {
                writeLog(e)
                done(null)
                return@run
            }
            if (verdict == InkGestures.Verdict.SCRIBBLE_VIA_EDITOR) {
                entry = e
                done(scribble.copy(viaEditor = true))
                return@run
            }
            e?.add("重疊(水平/垂直) " + boxes.mapIndexed { i, c ->
                val (h, v) = InkGestures.overlapRatios(b, c)
                "#$i %.2f/%.2f".format(h, v)
            }.filterIndexed { i, _ -> InkGestures.overlapRatios(b, boxes[i]).second > 0f }.joinToString(" "))
            if (ok && bounds.boxes.isNotEmpty()) {
                // The editor's own boxes: hand it a range that selects just the chosen characters.
                val picked = InkGestures.selectCovered(b, boxes)
                if (picked.isEmpty()) {
                    writeLog(e)
                    done(null)
                    return@run
                }
                val local = InkGestures.union(picked.map { InkGestures.core(boxes[it]) })
                val screen = Box(local.left + o[0], local.top + o[1], local.right + o[0], local.bottom + o[1])
                e?.add("選中字框 ${picked.joinToString(",")}")
                entry = e
                done(scribble.copy(deleteArea = screen))
            } else {
                // Character boxes from the cursor info know their offsets: delete by position.
                val chars = positioned.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
                val covered = TextEstimator.covered(
                    chars,
                    Box(b.left + o[0], b.top + o[1], b.right + o[0], b.bottom + o[1]),
                    cursorIndex,
                )
                if (covered == null) {
                    writeLog(e)
                    done(null)
                } else {
                    entry = e
                    done(scribble.copy(estimated = covered))
                }
            }
        }
    }

    /** Asks the editor for text boxes, giving up after [BOUNDS_WAIT_MILLIS]. [result] runs once. */
    private fun fetchTextBounds(area: Box, result: (TextBounds) -> Unit) {
        var answered = false
        val timeout = Runnable {
            if (answered) return@Runnable
            answered = true
            result(TextBounds(TextBounds.TIMEOUT, emptyList()))
        }
        handler.postDelayed(timeout, BOUNDS_WAIT_MILLIS)
        host.requestTextBounds(area) { r ->
            if (answered) return@requestTextBounds
            answered = true
            handler.removeCallbacks(timeout)
            result(r)
        }
    }

    private fun onGesture(gesture: InkGesture, sent: List<InkStroke>) {
        when (gesture) {
            is InkGesture.Select -> {
                inkView?.fadeOut(sent)
                val e = entry
                entry = null
                if (gesture.area != null) {
                    // The editor's own boxes: let the editor select, never touch the text ourselves.
                    host.selectGesture(gesture.area) { code ->
                        e?.add(if (code == DELETE_GESTURE_SUCCESS) "動作：輸入框選取成功" else "動作：輸入框選取失敗($code)，只淡出墨跡")
                        writeLog(e)
                    }
                    return
                }
                if (gesture.start >= 0 && ticketIsLive()) {
                    host.selectRange(gesture.start, gesture.end)
                    e?.add("動作：位移選取 ${gesture.start}..${gesture.end}")
                } else {
                    e?.add("動作：沒有可用的選取方式，只淡出墨跡")
                }
                writeLog(e)
            }
            is InkGesture.Insert -> {
                inkView?.fadeOut(sent)
                val e = entry
                entry = null
                if (gesture.position >= 0 && ticketIsLive()) {
                    host.selectRange(gesture.position, gesture.position)
                    e?.add("動作：游標移到 ${gesture.position}")
                } else {
                    e?.add("動作：字框沒有位置資料，只淡出墨跡")
                }
                writeLog(e)
            }
            is InkGesture.Newline -> {
                inkView?.fadeOut(sent)
                val e = entry
                entry = null
                if (gesture.position < 0 || !ticketIsLive()) {
                    e?.add("動作：字框沒有位置資料，只淡出墨跡")
                } else if (!host.isMultiLine()) {
                    e?.add("動作：單行輸入框不換行，只淡出墨跡")
                } else {
                    host.newlineAt(gesture.position)
                    e?.add("動作：在 ${gesture.position} 換行")
                }
                writeLog(e)
            }
            is InkGesture.Split -> {
                inkView?.fadeOut(sent)
                val e = entry
                entry = null
                if (gesture.position < 0 || !ticketIsLive()) {
                    e?.add("動作：字框沒有位置資料，只淡出墨跡")
                } else {
                    host.insertSpaceAt(gesture.position)
                    e?.add("動作：在 ${gesture.position} 加空白")
                }
                writeLog(e)
            }
            is InkGesture.Join -> {
                inkView?.fadeOut(sent)
                val e = entry
                entry = null
                if (gesture.start < 0 || !ticketIsLive()) {
                    e?.add("動作：字框沒有位置資料，只淡出墨跡")
                } else {
                    host.removeRange(gesture.start, gesture.end)
                    e?.add("動作：刪除 ${gesture.start}..${gesture.end} 的空白")
                }
                writeLog(e)
            }
            is InkGesture.Scribble -> {
                inkView?.fadeOut(sent)
                val o =inkView?.screenOrigin() ?: intArrayOf(0, 0)
                val b = gesture.bounds
                val area = Box(b.left + o[0], b.top + o[1], b.right + o[0], b.bottom + o[1])
                val mine = ticket
                val e = entry
                entry = null
                val estimated = gesture.estimated
                if (estimated != null) {
                    // Estimated or cursor-info boxes: delete by offsets, no DeleteGesture.
                    if (mine == ticket && active) {
                        host.applyDelete(estimated.plan)
                        val p = estimated.plan
                        val range = when (p) {
                            is DeletePlan.Surrounding -> "游標前 ${p.before} 後 ${p.after}"
                            is DeletePlan.Select -> "${p.start}..${p.end}"
                        }
                        e?.add("動作：位移刪 ${estimated.length} 字 ($range)")
                    }
                    writeLog(e)
                    return
                }
                host.deleteGesture(gesture.deleteArea ?: area) { code ->
                    if (code == DELETE_GESTURE_SUCCESS) {
                        e?.add("動作：輸入框刪除成功")
                    } else if (gesture.viaEditor) {
                        e?.add("動作：輸入框刪除失敗($code)，只淡出墨跡")
                    } else if (mine == ticket && active) {
                        val n = deleteCoveredBeforeCursor(area)
                        e?.add("動作：輸入框結果 $code，退路刪了 $n 字")
                    }
                    writeLog(e)
                }
            }
        }
    }

    private fun ticketIsLive(): Boolean = active

    /** Fallback: deletes the run of characters right before the cursor that [area] covers. */
    private fun deleteCoveredBeforeCursor(area: Box): Int {
        var i = cursorIndex - 1
        var count = 0
        while (i >= 0) {
            val box = charBoxes[i] ?: break
            if (!InkGestures.overlapsText(area, box)) break
            count++
            i--
        }
        if (count > 0) host.deleteBeforeCursor(count)
        return count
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
        const val BOUNDS_WAIT_MILLIS = 300L
        const val DELETE_GESTURE_NAME = "DeleteGesture"
        const val SELECT_GESTURE_NAME = "SelectGesture"
        const val ESTIMATE_CHARS = 64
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

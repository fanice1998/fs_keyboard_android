package com.fskeyboard.ime.handwriting

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.ink.InkLanguage
import com.fskeyboard.ime.ink.InkModels
import com.fskeyboard.ime.ink.InkRequest
import com.fskeyboard.ime.ink.MixedScriptRecognizer
import com.fskeyboard.ime.ink.MlKitInkRecognizer

/** What the system handwriting session needs from the service. All calls are on the main thread. */
internal interface SystemHandwritingHost {
    fun commit(text: String)
    fun deleteBackward()
    fun sendEnter()
    fun textBefore(): String
    /** Ends the system session; [toKeyboard] also brings the zhuyin keyboard back. */
    fun finish(toKeyboard: Boolean)
}

/**
 * One system stylus handwriting session: draws ink in the system's ink window, runs the shared
 * recognizers once the pen pauses, and commits the first candidate. Models that are not yet
 * downloaded are not fetched here; [start] refuses so the system does not enter handwriting
 * (the panel downloads them).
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

    private val idle = Runnable { recognizeNow() }

    /**
     * Called from onStartStylusHandwriting, which must answer synchronously. Returns false when the
     * Chinese model is not known to be downloaded, so the system does not start handwriting.
     */
    fun start(window: Window?): Boolean {
        if (!InkModels.chineseReady) return false
        active = true
        source.reset()
        ticket++
        if (window != null) {
            val surface = InkSurface(context)
            val root = FrameLayout(context)
            root.addView(surface, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            root.addView(
                toolbar(),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.END or Gravity.TOP,
                ),
            )
            window.setContentView(root)
            inkView = surface
        }
        loadRecognizer()
        return true
    }

    private fun toolbar(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(0xCC222222.toInt())
        fun button(label: String, action: () -> Unit) = Button(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setOnClickListener { action() }
        }
        addView(button("刪除") { host.deleteBackward() })
        addView(button("換行") { host.sendEnter() })
        addView(button("鍵盤") { host.finish(toKeyboard = true) })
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

    fun onMotionEvent(event: MotionEvent) {
        if (!active || !source.onMotionEvent(event)) return
        inkView?.setStrokes(source)
        handler.removeCallbacks(idle)
        if (!source.collector.isDrawing) handler.postDelayed(idle, IDLE_MILLIS)
    }

    private fun recognizeNow() {
        val mixed = recognizer ?: return
        val strokes = source.collector.strokes
        if (strokes.isEmpty()) return
        val mine = ++ticket
        val sent = strokes.size
        val view = inkView
        val request = InkRequest(
            strokes,
            InkRequest.trimContext(host.textBefore()),
            (view?.width ?: 0).toFloat().coerceAtLeast(1f),
            (view?.height ?: 0).toFloat().coerceAtLeast(1f),
        )
        mixed.recognize(request) { result ->
            if (mine != ticket || !active) return@recognize
            val text = result.getOrNull()?.merged?.firstOrNull()
            if (!text.isNullOrEmpty()) host.commit(text)
            // Strokes written while recognizing stay; only the ones that were sent are removed.
            source.collector.removeFirst(sent)
            inkView?.setStrokes(source)
            if (!source.collector.isEmpty && !source.collector.isDrawing) {
                handler.removeCallbacks(idle)
                handler.postDelayed(idle, IDLE_MILLIS)
            }
        }
    }

    /** Ends the session. Pending recognition is dropped. */
    fun stop() {
        active = false
        ticket++
        handler.removeCallbacks(idle)
        source.reset()
        inkView = null
    }

    fun close() {
        stop()
        recognizer?.close()
        recognizer = null
    }

    private class InkSurface(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var path = Path()

        init {
            setBackgroundColor(0x33FFFFFF)
        }

        fun setStrokes(source: SystemHandwritingSource) {
            val next = Path()
            for (stroke in source.collector.strokes) {
                stroke.points.forEachIndexed { i, p -> if (i == 0) next.moveTo(p.x, p.y) else next.lineTo(p.x, p.y) }
            }
            path = next
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val IDLE_MILLIS = 700L
    }
}

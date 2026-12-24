package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.R
import com.fskeyboard.ime.ink.InkLanguage
import com.fskeyboard.ime.ink.InkModels
import com.fskeyboard.ime.ink.InkRequest
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.ink.MixedResult
import com.fskeyboard.ime.ink.MixedScriptRecognizer
import com.fskeyboard.ime.ink.MlKitInkRecognizer
import com.fskeyboard.ime.settings.KeyboardPreferences

/**
 * Connects [HandwritingView] to the recognizers. The keyboard never blocks typing: while a model
 * downloads, or when it cannot, the page says so and the globe key stays one tap away.
 * Every call is on the main thread.
 */
internal class HandwritingSession(
    private val view: HandwritingView,
    private val preferences: () -> KeyboardPreferences,
    private val preContext: () -> String,
    private val showCandidates: (List<String>) -> Unit,
) {
    private var recognizer: MixedScriptRecognizer? = null
    private var generation = 0
    private var loading = false

    /** The candidates on screen were made from all the ink on the page. */
    private var fresh = false

    /** What waits for the strokes to be read, in order. */
    private val waiting = ArrayDeque<() -> Unit>()

    private fun say(id: Int, vararg args: Any): String = view.context.getString(id, *args)

    init {
        view.onIdle = ::recognize
        view.onStroke = { fresh = false }
        view.onRetryDownload = { enter() }
    }

    /** The panel became visible. Loads the models, downloading what is missing. */
    fun enter() {
        val prefs = preferences()
        view.showDebug(null)
        if (recognizer != null || loading) return
        loading = true
        val ticket = ++generation
        InkModels.isDownloaded(InkLanguage.CHINESE) { have ->
            if (ticket != generation) return@isDownloaded
            if (have) {
                loadEnglish(prefs, ticket, chineseReady = true)
                return@isDownloaded
            }
            view.showNotice(say(R.string.handwriting_downloading, InkLanguage.CHINESE.approxMegabytes), canRetry = false)
            InkModels.download(InkLanguage.CHINESE) { result ->
                if (ticket != generation) return@download
                if (result.isSuccess) {
                    loadEnglish(prefs, ticket, chineseReady = true)
                } else {
                    loading = false
                    view.showNotice(say(R.string.handwriting_download_failed), canRetry = true)
                }
            }
        }
    }

    private fun loadEnglish(prefs: KeyboardPreferences, ticket: Int, chineseReady: Boolean) {
        if (!prefs.handwritingEnglishEnabled()) {
            finishLoading(ticket, chineseReady, englishReady = false)
            return
        }
        InkModels.isDownloaded(InkLanguage.ENGLISH) { have ->
            if (ticket != generation) return@isDownloaded
            if (have) {
                finishLoading(ticket, chineseReady, englishReady = true)
                return@isDownloaded
            }
            InkModels.download(InkLanguage.ENGLISH) { result ->
                if (ticket != generation) return@download
                finishLoading(ticket, chineseReady, englishReady = result.isSuccess)
            }
        }
    }

    private fun finishLoading(ticket: Int, chineseReady: Boolean, englishReady: Boolean) {
        if (ticket != generation) return
        loading = false
        view.showNotice(null)
        recognizer?.close()
        recognizer = MixedScriptRecognizer(
            chinese = if (chineseReady) MlKitInkRecognizer(InkLanguage.CHINESE) else null,
            english = if (englishReady) MlKitInkRecognizer(InkLanguage.ENGLISH) else null,
        )
    }

    val hasInk: Boolean get() = view.hasInk

    /**
     * Runs [then] once the ink has its candidates: at once when it has them or when there is no
     * ink, and otherwise after reading the strokes without waiting for the pause. Without a model
     * nothing can be read, so [then] runs at once too.
     */
    fun settle(then: () -> Unit) {
        if (waiting.isEmpty() && (fresh || !view.hasInk || recognizer == null)) {
            then()
            return
        }
        waiting.addLast(then)
        if (waiting.size == 1) view.flush()
    }

    private fun recognize(strokes: List<InkStroke>, width: Float, height: Float) {
        val mixed = recognizer
        if (mixed == null) {
            if (!loading) enter()
            return
        }
        val ticket = ++generation
        val request = InkRequest(strokes, InkRequest.trimContext(preContext()), width, height)
        mixed.recognize(request) { result ->
            if (ticket != generation) return@recognize
            result.onSuccess(::show).onFailure {
                waiting.clear()
                view.showNotice(say(R.string.handwriting_not_read), canRetry = false)
            }
        }
    }

    private fun show(result: MixedResult) {
        view.showNotice(null)
        fresh = true
        showCandidates(result.merged)
        view.showDebug(
            if (preferences().handwritingDebugEnabled()) {
                "zh: ${result.chinese.joinToString(" ")}\nen: ${result.english.joinToString(" ")}"
            } else {
                null
            },
        )
        // Taken out first: picking a candidate resets this session.
        val ready = waiting.toList()
        waiting.clear()
        ready.forEach { it() }
    }

    /** The field was opened again under the same ink. Its candidates are gone, so read it once more. */
    fun recheck() {
        fresh = false
        view.recheck()
    }

    /** A candidate was committed or the page was wiped: drop pending results, and keys that waited for them. */
    fun reset() {
        generation += 1
        fresh = false
        waiting.clear()
        view.clearInk()
    }

    /** The panel is hidden. The models stay loaded for the next visit. */
    fun leave() {
        generation += 1
        loading = false
        fresh = false
        waiting.clear()
        view.clearInk()
        view.showNotice(null)
    }

    fun close() {
        generation += 1
        recognizer?.close()
        recognizer = null
    }
}

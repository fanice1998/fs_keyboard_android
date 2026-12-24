package com.fskeyboard.ime.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * The system speech recognizer, one fresh instance per start so a late callback from an
 * older run can never reach the new one. It only reports; [VoiceSession] decides.
 * Call from the main thread.
 */
internal class SystemSpeech(private val context: Context) {

    interface Listener {
        fun onReady()
        fun onPartial(text: String)
        fun onEnd()
        fun onResults(text: String)
        fun onError(kind: VoiceError)
    }

    private var recognizer: SpeechRecognizer? = null

    /** False when the recognizer could not be created or started. */
    fun start(language: String, preferOffline: Boolean, listener: Listener): Boolean {
        destroy()
        val created = create() ?: return false
        recognizer = created
        created.setRecognitionListener(Bridge(created, listener))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
        }
        return try {
            created.startListening(intent)
            true
        } catch (_: Exception) {
            destroy()
            false
        }
    }

    /** Asks for the final result. It arrives through [Listener.onResults]. */
    fun stop() {
        try {
            recognizer?.stopListening()
        } catch (_: Exception) {
        }
    }

    /** Drops whatever was heard. */
    fun cancel() = destroy()

    fun destroy() {
        val active = recognizer ?: return
        recognizer = null
        try {
            active.cancel()
        } catch (_: Exception) {
        }
        try {
            active.destroy()
        } catch (_: Exception) {
        }
    }

    private fun create(): SpeechRecognizer? {
        if (!available(context)) return null
        return try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (_: Exception) {
            null
        }
    }

    private inner class Bridge(
        private val owner: SpeechRecognizer,
        private val out: Listener,
    ) : RecognitionListener {
        private fun current() = recognizer === owner

        private fun heard(bundle: Bundle?): String {
            return bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (current()) out.onReady()
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onEndOfSpeech() {
            if (current()) out.onEnd()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current()) return
            val text = heard(partialResults)
            if (text.isNotEmpty()) out.onPartial(text)
        }

        override fun onResults(results: Bundle?) {
            if (current()) out.onResults(heard(results))
        }

        override fun onError(error: Int) {
            if (current()) out.onError(classify(error))
        }
    }

    companion object {
        /** These three codes arrived in API 31. The fields are absent on older devices. */
        private const val ERROR_SERVER_DISCONNECTED = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13

        fun classify(error: Int): VoiceError = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceError.NO_MATCH
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            ERROR_SERVER_DISCONNECTED,
            ERROR_LANGUAGE_NOT_SUPPORTED,
            ERROR_LANGUAGE_UNAVAILABLE,
            -> VoiceError.RETRY
            else -> VoiceError.FAIL
        }

        fun available(context: Context): Boolean {
            return try {
                SpeechRecognizer.isRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
        }
    }
}

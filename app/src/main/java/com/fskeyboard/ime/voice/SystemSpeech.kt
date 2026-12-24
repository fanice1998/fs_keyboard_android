package com.fskeyboard.ime.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionService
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

        /** [code] is the recognizer's own number. */
        fun onError(code: Int)
    }

    private var recognizer: SpeechRecognizer? = null

    /** False when the recognizer could not be created or started. */
    fun start(language: String, plan: VoicePlan, listener: Listener): Boolean {
        destroy()
        val created = create(plan.service) ?: return false
        recognizer = created
        created.setRecognitionListener(Bridge(created, listener))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, plan.offline)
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

    /** The ways to start for [language], the one that worked last time first. */
    fun plans(language: String): List<VoicePlan> {
        val installed = try {
            context.packageManager
                .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                .mapNotNull { it.serviceInfo }
                .map { ComponentName(it.packageName, it.name).flattenToString() }
        } catch (_: Exception) {
            emptyList()
        }
        val default = try {
            // Not a public key, so a phone may refuse to tell.
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")?.ifBlank { null }
        } catch (_: Exception) {
            null
        }
        val all = VoicePlan.all(installed, default)
        val last = VoicePlan.decode(store().getString(language, null))
            ?.takeIf { it.service == null || it.service in installed }
        return listOfNotNull(last) + all
    }

    /** [plan] really heard something in [language]. */
    fun remember(language: String, plan: VoicePlan) {
        val raw = plan.encode()
        if (store().getString(language, null) != raw) store().edit().putString(language, raw).apply()
    }

    private fun store() = context.getSharedPreferences("voice_plans", Context.MODE_PRIVATE)

    private fun create(service: String?): SpeechRecognizer? {
        return try {
            if (service == null) {
                if (available(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
            } else {
                SpeechRecognizer.createSpeechRecognizer(context, ComponentName.unflattenFromString(service))
            }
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

        /** Some services skip the ready call. */
        override fun onBeginningOfSpeech() {
            if (current()) out.onReady()
        }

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
            if (current()) out.onError(error)
        }
    }

    companion object {
        fun available(context: Context): Boolean {
            return try {
                SpeechRecognizer.isRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
        }
    }
}

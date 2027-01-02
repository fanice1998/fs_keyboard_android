package com.fskeyboard.ime.voice

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Hears one person once. Everything is called on one thread. */
internal interface Ear {
    /** How likely there is a voice in the first [size] samples, from 0 to 100, or a number below zero. */
    fun hear(sound: ShortArray, size: Int): Int

    /** What was said so far. */
    fun text(): String

    /** The sound is over. False when it went wrong. */
    fun finish(): Boolean

    fun close()
}

/**
 * Voice typing without any service: the microphone, and the model on this phone. One thread takes the sound and
 * another works on it, so nothing that was said is lost while the model is still being read or falls behind.
 */
internal class OwnSpeech(
    /** Opens the model when it has to, which takes a moment. Null when that fails. */
    private val listen: (language: String) -> Ear?,
    private val microphone: () -> Microphone = { PhoneMicrophone() },
    private val post: (() -> Unit) -> Unit = Handler(Looper.getMainLooper()).let { main -> { main.post(it) } },
) : Speech {
    private var run: Run? = null

    override fun start(language: String, plan: VoicePlan, listener: Speech.Listener): Boolean {
        cancel()
        val next = Run(language, listener)
        run = next
        next.start()
        return true
    }

    override fun stop() {
        run?.stopped = true
    }

    override fun cancel() {
        run?.let {
            it.dropped = true
            it.stopped = true
        }
        run = null
    }

    override fun destroy() = cancel()

    private inner class Run(private val language: String, private val listener: Speech.Listener) {
        /** No more sound is wanted. */
        @Volatile
        var stopped = false

        /** And nobody wants to know what was said either. */
        @Volatile
        var dropped = false

        /** An error was told, so there is nothing more to say. */
        @Volatile
        private var failed = false

        private val sounds = LinkedBlockingQueue<ShortArray>()

        /** Set after the last sound went into [sounds]. */
        @Volatile
        private var silent = false

        fun start() {
            Thread(::record, "fs-voice-mic").apply { isDaemon = true }.start()
            Thread(::work, "fs-voice-ear").apply { isDaemon = true }.start()
        }

        private fun tell(what: Speech.Listener.() -> Unit) = post { if (run === this && !dropped) listener.what() }

        private fun record() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val microphone = microphone()
            try {
                if (!microphone.open()) {
                    failed = true
                    stopped = true
                    tell { onError(VoiceCode.AUDIO) }
                    return
                }
                tell { onReady() }
                while (!stopped) {
                    val sound = ShortArray(PIECE)
                    val size = microphone.read(sound)
                    if (size < 0) break
                    if (size > 0) sounds += if (size == PIECE) sound else sound.copyOf(size)
                }
            } finally {
                microphone.close()
                silent = true
            }
        }

        private fun work() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            val ear = try {
                listen(language)
            } catch (error: RuntimeException) {
                Log.w(TAG, "offline voice did not open", error)
                null
            }
            try {
                if (ear == null) fail() else listenWith(ear)
            } finally {
                ear?.close()
            }
        }

        private fun fail() {
            stopped = true
            if (failed) return
            failed = true
            tell { onError(VoiceCode.MODEL) }
        }

        private fun listenWith(ear: Ear) {
            val end = SpeechEnd()
            var shown = ""
            var ended = false
            while (!dropped && !failed) {
                val sound = sounds.poll(WAIT_MS, TimeUnit.MILLISECONDS)
                if (sound == null) {
                    // The flag first: a last sound may have come in between.
                    if (silent && sounds.isEmpty()) break
                    continue
                }
                val chance = ear.hear(sound, sound.size)
                if (chance < 0) return fail()
                // What comes in after the end is only the room.
                if (ended) break
                when (end.hear(chance, sound.size * 1000 / Microphone.RATE)) {
                    SpeechEnd.Says.GO_ON -> Unit
                    SpeechEnd.Says.STOPPED -> if (!stopped) {
                        ended = true
                        stopped = true
                        tell { onEnd() }
                    }
                    SpeechEnd.Says.NOBODY -> if (!stopped) {
                        stopped = true
                        tell { onError(VoiceCode.SPEECH_TIMEOUT) }
                        return
                    }
                }
                val text = VoiceWords.tidy(ear.text())
                if (text != shown && text.isNotEmpty()) {
                    shown = text
                    tell { onPartial(text) }
                }
            }
            if (dropped || failed) return
            if (!ear.finish()) return fail()
            val text = VoiceWords.tidy(ear.text())
            tell { onResults(text) }
        }
    }

    private companion object {
        const val TAG = "FsKeyboard"

        /** Samples of one piece, 100 ms. */
        const val PIECE = Microphone.RATE / 10
        const val WAIT_MS = 50L
    }
}

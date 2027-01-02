package com.fskeyboard.ime.voice

import java.io.File

/**
 * Keeps the model in memory for a while after it was used, as the next sentence often comes soon. It takes about
 * 110 MB, so it does not stay. Safe on any thread.
 */
internal class VoiceEars(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val lock = Any()
    private var voice = 0L
    private var paths = emptyList<String>()
    private var ears = 0
    private var usedAt = 0L

    /** Starts to listen with the model in the files [from], or answers null when they are not a model. */
    fun listen(from: List<String>, language: String, hints: String): Ear? = synchronized(lock) {
        if (from != paths) release()
        if (voice == 0L) {
            voice = VoiceNet.open(from[0], from[1])
            if (voice == 0L) return null
            paths = from
        }
        val ear = VoiceNet.begin(voice, language, hints)
        if (ear == 0L) return null
        ears++
        NetEar(ear)
    }

    /** Gives the memory back. One who is listening keeps the model until the end. */
    fun release() = synchronized(lock) {
        if (voice != 0L) VoiceNet.close(voice)
        voice = 0L
        paths = emptyList()
    }

    /** Gives it back when nobody has listened for [IDLE_MS]. */
    fun releaseIdle() = synchronized(lock) {
        if (ears == 0 && now() - usedAt >= IDLE_MS) release()
    }

    private inner class NetEar(private var ear: Long) : Ear {
        override fun hear(sound: ShortArray, size: Int): Int = VoiceNet.hear(ear, sound, size)

        override fun text(): String = VoiceNet.text(ear).orEmpty()

        override fun finish(): Boolean = VoiceNet.finish(ear)

        override fun close() {
            if (ear == 0L) return
            VoiceNet.end(ear)
            ear = 0L
            synchronized(lock) {
                ears--
                usedAt = now()
            }
        }
    }

    companion object {
        const val IDLE_MS = 60_000L

        /** One for the process, like the model's files. */
        val shared = VoiceEars()

        /** TinyASR's name for the Chinese written here. */
        const val CHINESE = "zh-Hant"

        fun speech(model: VoiceModel, filesDir: File): OwnSpeech =
            OwnSpeech({ shared.listen(model.paths, CHINESE, VoiceWords.hints(filesDir)) })
    }
}

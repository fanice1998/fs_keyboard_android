package com.fskeyboard.ime.voice

/** Something that listens and answers with text. It only reports; [VoiceSession] decides. Call from the main thread. */
internal interface Speech {
    interface Listener {
        fun onReady()
        fun onPartial(text: String)
        fun onEnd()
        fun onResults(text: String)

        /** [code] is the recognizer's own number, or one of [VoiceCode]. */
        fun onError(code: Int)
    }

    /** False when it could not be created or started. */
    fun start(language: String, plan: VoicePlan, listener: Listener): Boolean

    /** Asks for the final result. It arrives through [Listener.onResults]. */
    fun stop()

    /** Drops whatever was heard. */
    fun cancel()

    fun destroy()
}

/** Who turns speech into text. */
internal enum class VoiceEngine(val id: String) {
    /** 飛雪 itself, on the phone, with the model of [VoiceModel]. */
    OWN("own"),

    /** The speech service of the phone. */
    PHONE("phone"),
    ;

    companion object {
        /** New users, and everyone who never chose, get the offline one. */
        fun of(id: String?): VoiceEngine = entries.firstOrNull { it.id == id } ?: OWN
    }
}

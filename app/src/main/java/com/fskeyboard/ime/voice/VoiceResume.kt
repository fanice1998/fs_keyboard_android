package com.fskeyboard.ime.voice

/** The field a voice request was made in. */
internal data class VoiceField(val packageName: String?, val fieldId: Int, val inputType: Int)

/**
 * Remembers that the microphone permission was asked for, so the first grant can go straight
 * into listening in the same field. Valid for [WINDOW_MS], used once.
 */
internal class VoiceResume {
    private var wanted: VoiceField? = null
    private var askedAt = 0L
    private var granted = false

    fun ask(field: VoiceField, now: Long) {
        wanted = field
        askedAt = now
        granted = false
    }

    fun grant() {
        if (wanted != null) granted = true
    }

    fun clear() {
        wanted = null
        granted = false
    }

    /**
     * True once, when the permission came through and [current] is still the field that asked.
     * A different field, a password field or an old request drops the request for good.
     * Before the answer arrives it only waits.
     */
    fun take(current: VoiceField?, now: Long, password: Boolean): Boolean {
        val field = wanted ?: return false
        if (now - askedAt > WINDOW_MS || password || (current != null && current != field)) {
            clear()
            return false
        }
        if (!granted || current == null) return false
        clear()
        return true
    }

    companion object {
        const val WINDOW_MS = 60_000L
    }
}

/** The permission page reports here. The keyboard lives in the same process. */
internal object VoiceGrantHub {
    val resume = VoiceResume()

    /** Set by the running keyboard. Called on the main thread after a grant. */
    var onGranted: (() -> Unit)? = null
}

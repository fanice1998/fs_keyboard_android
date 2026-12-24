package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.selection.DelayedJob

/** The setting for "until the user types", as the chip was before it had a time limit. */
internal const val CLIP_SHOW_ALWAYS = 0

internal const val CLIP_SHOW_DEFAULT_SECONDS = 60

/** What the settings page offers, in seconds. */
internal val CLIP_SHOW_CHOICES = listOf(30, CLIP_SHOW_DEFAULT_SECONDS, 5 * 60, CLIP_SHOW_ALWAYS)

/**
 * How long the plain clipboard chip is offered after a copy, and whether a clip that was already
 * pasted from the chip is offered again. The one-time passcode chip has its own limit.
 * What it remembers of a clip stays in memory, is never written down and never logged.
 */
internal class ClipChipTime(
    /** How long after the copy. Null has no limit, and then a pasted clip is offered again too. */
    private val showMillis: () -> Long?,
    private val timer: DelayedJob?,
    private val now: () -> Long,
    private val onExpired: () -> Unit,
) {
    private data class Clip(val content: String, val copiedAt: Long)

    private var seen: Clip? = null
    private var pasted: Clip? = null

    /**
     * A field opened with [offer] on the clipboard. True when the chip may show; it then ends by
     * itself. [stillUp] is true when the same field only started again and the chip was in view.
     */
    fun open(offer: ClipOffer, stillUp: Boolean): Boolean {
        timer?.cancel()
        val limit = showMillis() ?: return true
        val clip = clipOf(offer)
        if (clip == pasted && !stillUp) return false
        val left = limit - (now() - clip.copiedAt)
        if (left <= 0L) return false
        timer?.arm(left) { onExpired() }
        return true
    }

    fun notePasted(offer: ClipOffer) {
        pasted = clipOf(offer)
    }

    fun cancel() {
        timer?.cancel()
    }

    /** A clip with no copy time, or one from the future after a clock change, counts from when it was first seen. */
    private fun clipOf(offer: ClipOffer): Clip {
        val content = offer.text ?: offer.imageUri.orEmpty()
        val time = now()
        offer.copiedAt?.takeIf { it <= time }?.let { return Clip(content, it) }
        seen?.takeIf { it.content == content && it.copiedAt <= time }?.let { return it }
        return Clip(content, time).also { seen = it }
    }
}

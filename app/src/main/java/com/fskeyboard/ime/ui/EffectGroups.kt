package com.fskeyboard.ime.ui

/**
 * The key effects that are still on their way, one group for each pressed key, oldest first. Fast
 * typing starts more than anyone can follow, so past [KeyEffects.MAX_GROUPS] the oldest has to go:
 * at once, or in [LEAVE_MS] for the effects that would be seen vanishing. No Android types, and
 * nothing is allocated after the start.
 */
internal class EffectGroups {
    private val faces = Array(SLOTS) { FloatArray(4) }
    private val starts = LongArray(SLOTS)

    /** When a group was told to go. [STAYS] for the others. */
    private val leaves = LongArray(SLOTS)

    var count = 0
        private set

    fun clear() {
        count = 0
    }

    /** Adds a group at [now]. [leaveMs] is how long the one that makes room takes to fade. */
    fun add(left: Float, top: Float, right: Float, bottom: Float, now: Long, durationMs: Int, leaveMs: Int) {
        dropFinished(now, durationMs)
        var staying = 0
        var oldest = 0
        for (i in count - 1 downTo 0) {
            if (leaves[i] != STAYS) continue
            staying++
            oldest = i
        }
        if (staying >= KeyEffects.MAX_GROUPS) {
            if (leaveMs > 0) leaves[oldest] = now + leaveMs else remove(oldest)
        }
        if (count == SLOTS) remove(0)
        val face = faces[count]
        face[0] = left
        face[1] = top
        face[2] = right
        face[3] = bottom
        starts[count] = now
        leaves[count] = STAYS
        count++
    }

    fun dropFinished(now: Long, durationMs: Int) {
        var i = 0
        while (i < count) if (now - starts[i] >= durationMs || now >= leaves[i]) remove(i) else i++
    }

    fun left(i: Int): Float = faces[i][0]
    fun top(i: Int): Float = faces[i][1]
    fun right(i: Int): Float = faces[i][2]
    fun bottom(i: Int): Float = faces[i][3]

    fun progress(i: Int, now: Long, durationMs: Int): Float = KeyEffects.progress(starts[i], now, durationMs)

    /** 1, or less while the group makes room for a newer one. */
    fun strength(i: Int, now: Long): Float =
        if (leaves[i] == STAYS) 1f else ((leaves[i] - now).toFloat() / LEAVE_MS).coerceIn(0f, 1f)

    /** The arrays change places and are used again. */
    private fun remove(at: Int) {
        val face = faces[at]
        for (i in at + 1 until count) {
            faces[i - 1] = faces[i]
            starts[i - 1] = starts[i]
            leaves[i - 1] = leaves[i]
        }
        faces[count - 1] = face
        count--
    }

    companion object {
        const val LEAVE_MS = 140

        /** The groups on their way out take a slot too. */
        const val SLOTS = KeyEffects.MAX_GROUPS + 3
        private const val STAYS = Long.MAX_VALUE
    }
}

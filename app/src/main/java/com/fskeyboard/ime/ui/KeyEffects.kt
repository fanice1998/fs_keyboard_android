package com.fskeyboard.ime.ui

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Key sounds. [NONE] loads nothing. */
internal enum class KeySound {
    NONE, WOOD, DROP, TYPEWRITER;

    /** Length of the generated wave, in ms. 0 for [NONE]. */
    val lengthMs: Int
        get() = when (this) {
            NONE -> 0
            WOOD -> 50
            DROP -> 120
            TYPEWRITER -> 30
        }

    fun stored(): String = name.lowercase()

    companion object {
        fun of(stored: String?): KeySound = values().firstOrNull { it.stored() == stored?.trim() } ?: NONE
    }
}

/** Timing and shape of the snow and glow effects. No Android types. */
internal object KeyEffects {
    const val SPEED_MIN = 50
    const val SPEED_MAX = 200
    const val SPEED_DEFAULT = 100
    const val VOLUME_MIN = 10
    const val VOLUME_MAX = 100
    const val VOLUME_DEFAULT = 60

    /** Most snow groups alive at once. A newer one past this retires the oldest. */
    const val MAX_GROUPS = 3
    const val FLAKES = 8
    const val SNOW_MS = 800
    const val GLOW_MS = 480

    fun speed(percent: Int): Int = percent.coerceIn(SPEED_MIN, SPEED_MAX)

    fun volume(percent: Int): Int = percent.coerceIn(VOLUME_MIN, VOLUME_MAX)

    /** Duration of [kind] at [speedPercent]. Every animation divides its time by the speed. */
    fun durationMs(kind: KeyAnimation, speedPercent: Int): Int {
        val base = kind.durationMs
        if (base <= 0) return 0
        return (base * 100 / speed(speedPercent)).coerceAtLeast(1)
    }

    /** True for the effects drawn above every key, which may overlap each other. */
    fun overlay(kind: KeyAnimation): Boolean = kind == KeyAnimation.SNOW || kind == KeyAnimation.GLOW

    /**
     * Start times of the groups still alive, oldest first. [now] is added and the oldest are
     * dropped until at most [MAX_GROUPS] remain. Finished ones ([durationMs] passed) go first.
     */
    fun admit(starts: List<Long>, now: Long, durationMs: Int): List<Long> {
        val alive = starts.filter { now - it < durationMs }.toMutableList()
        alive += now
        while (alive.size > MAX_GROUPS) alive.removeAt(0)
        return alive
    }

    /** Progress 0..1 of a group started at [start]. */
    fun progress(start: Long, now: Long, durationMs: Int): Float {
        if (durationMs <= 0) return 1f
        return ((now - start).toFloat() / durationMs).coerceIn(0f, 1f)
    }

    /**
     * Fixed table for one flake: direction of the first burst (unit vector), how far the burst
     * goes in key heights, how far it drifts down, and its size in dp. Built once.
     */
    class Flake(val dx: Float, val dy: Float, val drift: Float, val sizeDp: Float)

    val SNOW: List<Flake> = listOf(
        Flake(-0.95f, -0.30f, 0.9f, 5.7f),
        Flake(-0.60f, -0.80f, 1.2f, 4.2f),
        Flake(-0.20f, -1.00f, 0.8f, 6.5f),
        Flake(0.25f, -0.95f, 1.3f, 4.6f),
        Flake(0.65f, -0.75f, 1.0f, 5.7f),
        Flake(0.95f, -0.25f, 1.4f, 3.8f),
        Flake(0.55f, 0.35f, 1.1f, 4.9f),
        Flake(-0.50f, 0.30f, 1.5f, 5.3f),
    )

    /** Offset in key heights of a flake at [t]. The burst eases out, then it falls. */
    fun flakeX(flake: Flake, t: Float): Float = flake.dx * 0.9f * easeOut(t.coerceIn(0f, 1f) * 1.4f)

    fun flakeY(flake: Flake, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return flake.dy * 0.9f * easeOut(x * 1.4f) + flake.drift * x * x
    }

    fun snowAlpha(t: Float): Float = 1f - smoothstep(t.coerceIn(0f, 1f))

    /** Two glow rings: radius as a fraction of the key's longer side, and alpha 0..1. */
    fun glowRadius(layer: Int, t: Float): Float {
        val x = smoothstep(t.coerceIn(0f, 1f))
        return if (layer == 0) 0.35f + 0.55f * x else 0.2f + 0.95f * x
    }

    fun glowAlpha(layer: Int, t: Float): Float {
        val fade = 1f - smoothstep(t.coerceIn(0f, 1f))
        return fade * if (layer == 0) 0.55f else 0.3f
    }

    private fun easeOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 1f - (1f - x) * (1f - x)
    }

    // ---- Sound ----

    const val SAMPLE_RATE = 22050
    private const val EDGE_MS = 3

    fun sampleCount(sound: KeySound): Int = SAMPLE_RATE * sound.lengthMs / 1000

    /** A short 16-bit mono wave. Empty for [KeySound.NONE]. The first and last samples are near 0. */
    fun wave(sound: KeySound): ShortArray {
        val n = sampleCount(sound)
        if (n <= 0) return ShortArray(0)
        val out = ShortArray(n)
        var seed = 12345
        val edge = (SAMPLE_RATE * EDGE_MS / 1000).coerceAtLeast(1)
        for (i in 0 until n) {
            val t = i.toFloat() / SAMPLE_RATE
            val raw = when (sound) {
                KeySound.WOOD -> {
                    // A dull knock: a low tone that dies fast, plus a little body.
                    // Phone speakers carry little below 400 Hz, so the body sits above that.
                    0.75 * sin(2.0 * PI * 430.0 * t) * exp(-t * 80.0) +
                        0.45 * sin(2.0 * PI * 1080.0 * t) * exp(-t * 130.0)
                }
                KeySound.DROP -> {
                    // A pitch that rises from 500 to 1700 Hz, like a drop landing in water.
                    sin(2.0 * PI * (500.0 * t + 5000.0 * t * t)) * exp(-t * 28.0)
                }
                KeySound.TYPEWRITER -> {
                    seed = seed * 1103515245 + 12345
                    val noise = ((seed ushr 16) and 0x7FFF) / 16384.0 - 1.0
                    (noise * 0.7 + 0.5 * sin(2.0 * PI * 2400.0 * t)) * exp(-t * 160.0)
                }
                KeySound.NONE -> 0.0
            }
            // Fade the first and last few ms so it never clicks.
            val fadeIn = if (i < edge) i.toDouble() / edge else 1.0
            val fadeOut = if (n - 1 - i < edge) (n - 1 - i).toDouble() / edge else 1.0
            val v = raw * fadeIn * fadeOut * 0.8
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    /** Playback volume 0..1 from the 10..100 setting. */
    fun gain(volumePercent: Int): Float = volume(volumePercent) / 100f

    /**
     * Whether a sound may play. A silent or vibrate-only ringer stays quiet, so is a sound set
     * to none. [ringerMode] uses the AudioManager constants: 0 silent, 1 vibrate, 2 normal.
     */
    fun audible(sound: KeySound, ringerMode: Int): Boolean = sound != KeySound.NONE && ringerMode == RINGER_NORMAL

    const val RINGER_SILENT = 0
    const val RINGER_VIBRATE = 1
    const val RINGER_NORMAL = 2
}

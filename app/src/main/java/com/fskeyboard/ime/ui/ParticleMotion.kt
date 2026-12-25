package com.fskeyboard.ime.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** What one piece looks like. [KeyParticles] draws each. */
internal enum class ParticleForm { PETAL, LEAF, SEED, BUBBLE, BURST, DROP, RING, STAR, STREAK, PAPER }

/** One piece at one moment. The same object is filled again and again, so drawing allocates nothing. */
internal class Particle {
    var form = ParticleForm.PETAL

    /** From the middle of the key, in key heights. */
    var x = 0f
    var y = 0f

    /** The other end of a [ParticleForm.STREAK], in key heights. */
    var x2 = 0f
    var y2 = 0f

    /** In degrees. */
    var turn = 0f

    /** Half size in dp. For a [ParticleForm.RING] in key heights. A negative one is a mirror image. */
    var width = 0f
    var height = 0f

    /** Line width in dp, for the forms that are lines. */
    var line = 0f
    var alpha = 0f
    var tint = ParticleTint.MAIN

    /** 0..1 through a [ParticleForm.BURST]. */
    var burst = 0f
}

/** Which shade of the animation color a piece has. */
internal enum class ParticleTint { MAIN, SOFT, DEEP, SECOND, THIRD }

/**
 * Where the pieces of the falling, rising and bursting key animations are at a moment. Everything
 * follows from the time alone, like the snow in [KeyEffects]. No Android types.
 */
internal object ParticleMotion {
    /** Pieces in one group of [kind]. 0 for an animation that is not drawn from here. */
    fun count(kind: KeyAnimation): Int = when (kind) {
        KeyAnimation.PETAL -> PETALS.size
        KeyAnimation.LEAF -> LEAVES.size
        KeyAnimation.DANDELION -> SEEDS.size
        KeyAnimation.BUBBLE -> BUBBLES.size
        KeyAnimation.SPLASH -> RINGS + DROPS.size
        KeyAnimation.STAR -> STARS.size
        KeyAnimation.FIREWORK -> OUTER + INNER
        KeyAnimation.CONFETTI -> PAPERS.size
        else -> 0
    }

    /** Puts piece [index] of [kind] at [time] (0..1) into [out]. False when it is not seen then. */
    fun place(kind: KeyAnimation, index: Int, time: Float, out: Particle): Boolean {
        val t = time.coerceIn(0f, 1f)
        val seen = when (kind) {
            KeyAnimation.PETAL -> petal(index, t, out)
            KeyAnimation.LEAF -> leaf(index, t, out)
            KeyAnimation.DANDELION -> seed(index, t, out)
            KeyAnimation.BUBBLE -> bubble(index, t, out)
            KeyAnimation.SPLASH -> if (index < RINGS) ring(index, t, out) else drop(index - RINGS, t, out)
            KeyAnimation.STAR -> star(index, t, out)
            KeyAnimation.FIREWORK -> streak(index, t, out)
            KeyAnimation.CONFETTI -> paper(index, t, out)
            else -> false
        }
        return seen && out.alpha > 0.004f
    }

    /**
     * The color an animation has before the user picks one, or null for the theme's own. Petals and
     * leaves are only recognized in a color they can have. In blue both look like water drops.
     */
    fun ownColor(kind: KeyAnimation): Int? = when (kind) {
        KeyAnimation.PETAL -> 0xFFE8799B.toInt()
        KeyAnimation.LEAF -> 0xFFDD8F2A.toInt()
        else -> null
    }

    // Each row is one piece. The first two are the direction of the first burst, in key heights.

    /** dx, dy, fall, size in dp, phase. */
    private val PETALS = arrayOf(
        floatArrayOf(-1f, -0.35f, 1.2f, 5.6f, 0.3f),
        floatArrayOf(-0.62f, -0.9f, 1.35f, 4.6f, 2.1f),
        floatArrayOf(-0.12f, -1.1f, 1.05f, 6f, 4f),
        floatArrayOf(0.4f, -0.95f, 1.5f, 4.8f, 1.2f),
        floatArrayOf(0.9f, -0.6f, 1.15f, 5.8f, 5.1f),
        floatArrayOf(1.05f, 0.05f, 1.3f, 4.4f, 3.3f),
        floatArrayOf(-0.55f, 0.2f, 1.4f, 5f, 0.9f),
    )

    /** They sway from side to side and turn over while they fall. */
    private fun petal(i: Int, t: Float, out: Particle): Boolean {
        val p = PETALS[i]
        val phase = p[4]
        out.form = ParticleForm.PETAL
        out.x = p[0] * 0.9f * easeOut(t * 1.5f) + (sin(t * 6.4f + phase) - sin(phase)) * 0.17f * t
        out.y = p[1] * 0.85f * easeOut(t * 1.6f) + p[2] * t * t
        out.turn = degrees(phase + t * 2.2f * (if (p[0] < 0) -1f else 1f))
        out.width = p[3] * (0.35f + 0.65f * abs(cos(t * 5f + phase)))
        out.height = p[3]
        out.alpha = fade(t, 0.4f)
        out.tint = if (i % 3 == 1) ParticleTint.SOFT else ParticleTint.MAIN
        return true
    }

    /** dx, dy, fall, size in dp, phase. */
    private val LEAVES = arrayOf(
        floatArrayOf(-0.8f, -0.75f, 1.75f, 7.6f, 0f),
        floatArrayOf(-0.05f, -1.05f, 1.5f, 6.4f, 2.2f),
        floatArrayOf(0.75f, -0.8f, 1.9f, 8.2f, 4.1f),
        floatArrayOf(0.35f, -0.1f, 1.7f, 5.8f, 5.4f),
    )

    /** Few and large. They swing down like a pendulum. */
    private fun leaf(i: Int, t: Float, out: Particle): Boolean {
        val p = LEAVES[i]
        val phase = p[4]
        val swing = sin(t * 7f + phase)
        val open = easeOut(t * 1.8f)
        out.form = ParticleForm.LEAF
        out.x = p[0] * 0.75f * open + (swing - sin(phase)) * 0.26f * open
        out.y = p[1] * 0.7f * open + p[2] * t * t - 0.1f * abs(swing) * open
        out.turn = degrees(swing * 0.95f + if (p[0] < 0) -0.5f else 0.5f)
        out.width = p[3]
        out.height = p[3]
        out.alpha = fade(t, 0.55f)
        out.tint = if (i % 2 == 1) ParticleTint.DEEP else ParticleTint.MAIN
        return true
    }

    /** dx, dy, how far the wind takes it, size in dp, phase. */
    private val SEEDS = arrayOf(
        floatArrayOf(-0.45f, -0.35f, 1.15f, 7.6f, 0.2f),
        floatArrayOf(-0.15f, -0.8f, 1.5f, 8.8f, 1.6f),
        floatArrayOf(0.2f, -0.45f, 1.3f, 7f, 3f),
        floatArrayOf(0.45f, -0.95f, 1.75f, 8f, 4.4f),
        floatArrayOf(0.6f, -0.15f, 1.55f, 6.6f, 5.6f),
    )

    /** The wind takes them up and to the right. */
    private fun seed(i: Int, t: Float, out: Particle): Boolean {
        val p = SEEDS[i]
        val open = easeOut(t * 1.7f)
        val sway = sin(t * 5f + p[4])
        out.form = ParticleForm.SEED
        out.x = p[0] * 0.6f * open + p[2] * t.pow(1.6f)
        out.y = p[1] * 0.75f * open - 0.75f * p[2] * t.pow(1.4f) + sway * 0.09f * t
        out.turn = degrees(0.25f + 0.5f * t + sway * 0.16f)
        out.width = p[3]
        out.height = p[3]
        out.line = p[3] * 0.1f
        out.alpha = (t * 9f).coerceAtMost(1f) * fade(t, 0.5f)
        out.tint = ParticleTint.MAIN
        return true
    }

    /** dx, how high it gets, radius in dp, when it leaves and when it is gone. */
    private val BUBBLES = arrayOf(
        floatArrayOf(-0.62f, 1.35f, 4.6f, 0f, 0.86f),
        floatArrayOf(0.1f, 1.75f, 7f, 0.04f, 1f),
        floatArrayOf(0.66f, 1.2f, 5.4f, 0.1f, 0.8f),
        floatArrayOf(-0.25f, 1.1f, 3.4f, 0.18f, 0.74f),
        floatArrayOf(0.4f, 1.6f, 3.8f, 0.22f, 0.95f),
        floatArrayOf(-0.9f, 0.9f, 3f, 0.12f, 0.7f),
    )

    /** They rise, and the last part of each is the pop. */
    private fun bubble(i: Int, t: Float, out: Particle): Boolean {
        val p = BUBBLES[i]
        val own = (t - p[3]) / (p[4] - p[3])
        if (own <= 0f || own >= 1f) return false
        out.x = p[0] * easeOut(own * 1.6f) + sin(own * 6f + p[0] * 5f) * 0.07f
        out.y = 0.15f - p[1] * (0.35f * own + 0.65f * own * own) * 1.05f
        out.turn = 0f
        out.width = p[2] * (0.35f + 0.65f * easeOut(own * 2.2f))
        out.height = out.width
        out.tint = ParticleTint.MAIN
        if (own < POP_FROM) {
            out.form = ParticleForm.BUBBLE
            out.line = 1.3f
            out.alpha = 1f
        } else {
            out.form = ParticleForm.BURST
            out.line = 1.4f
            out.burst = (own - POP_FROM) / (1f - POP_FROM)
            out.alpha = 1f - out.burst
        }
        return true
    }

    private const val POP_FROM = 0.84f

    /** The rings on the water come first, under the drops. */
    private const val RINGS = 2

    private fun ring(i: Int, t: Float, out: Particle): Boolean {
        val from = i * 0.2f
        val own = (t - from) / (1f - from)
        if (own <= 0f) return false
        out.form = ParticleForm.RING
        out.x = 0f
        out.y = 0.3f
        out.turn = 0f
        out.width = 0.25f + 0.95f * easeOut(own)
        out.height = 0.1f + 0.34f * easeOut(own)
        out.line = 2.2f - 1.4f * own
        out.alpha = 0.8f * (1f - smooth(own))
        out.tint = ParticleTint.MAIN
        return true
    }

    /** Speed to the side, speed up, size in dp. */
    private val DROPS = arrayOf(
        floatArrayOf(-1.2f, 1.25f, 2.4f),
        floatArrayOf(-0.86f, 2.3f, 3.2f),
        floatArrayOf(-0.38f, 2.05f, 2f),
        floatArrayOf(-0.14f, 3f, 3.5f),
        floatArrayOf(0.3f, 2.5f, 2.4f),
        floatArrayOf(0.62f, 1.75f, 2.9f),
        floatArrayOf(0.95f, 2.55f, 2.1f),
        floatArrayOf(1.28f, 1.6f, 3.1f),
    )

    /** Thrown up, then falling, with the tail behind. */
    private fun drop(i: Int, t: Float, out: Particle): Boolean {
        val p = DROPS[i]
        val speed = -p[1] + 2f * 2.95f * t
        out.form = ParticleForm.DROP
        out.x = p[0] * t
        out.y = -p[1] * t + 2.95f * t * t
        out.turn = degrees(atan2(speed, p[0]) + (PI / 2).toFloat())
        out.width = p[2]
        out.height = p[2] * (1f + 0.45f * (abs(speed) / 2f).coerceAtMost(1f))
        out.alpha = fade(t, 0.62f)
        out.tint = if (i % 2 == 1) ParticleTint.SOFT else ParticleTint.MAIN
        return true
    }

    /** x, y, size in dp, when it lights up. */
    private val STARS = arrayOf(
        floatArrayOf(-0.85f, -0.55f, 8f, 0f),
        floatArrayOf(0.8f, -0.75f, 10.5f, 0.06f),
        floatArrayOf(-0.15f, -1.1f, 6f, 0.2f),
        floatArrayOf(1f, 0.25f, 6.6f, 0.28f),
        floatArrayOf(-1.05f, 0.35f, 9f, 0.14f),
        floatArrayOf(0.25f, 0.8f, 7.4f, 0.36f),
        floatArrayOf(-0.5f, 0.95f, 5.4f, 0f),
        floatArrayOf(0.5f, -0.2f, 5f, 0.45f),
    )

    /** They light up in turn around the key and hardly move. */
    private fun star(i: Int, t: Float, out: Particle): Boolean {
        val p = STARS[i]
        val own = (t - p[3]) / 0.55f
        if (own <= 0f || own >= 1f) return false
        val away = 0.82f + 0.24f * own
        out.form = ParticleForm.STAR
        out.x = p[0] * away
        out.y = p[1] * away
        out.turn = degrees(0.5f * (own - 0.5f))
        out.width = p[2] * sin(own * PI.toFloat()).coerceAtLeast(0f).pow(0.8f)
        out.height = out.width
        out.alpha = 1f
        out.tint = if (i % 3 == 2) ParticleTint.SOFT else ParticleTint.MAIN
        return true
    }

    private const val OUTER = 12
    private const val INNER = 8

    /** Two rounds of sparks. Each is a short line from where it was a moment ago. */
    private fun streak(i: Int, t: Float, out: Particle): Boolean {
        val outer = i < OUTER
        val n = if (outer) i else i - OUTER
        val from = if (outer) 0f else 0.08f
        val own = (t - from) / (1f - from)
        if (own <= 0f) return false
        val angle = if (outer) n * TURN / OUTER else n * TURN / INNER + 0.39f
        val reach = (if (outer) 1.5f else 0.85f) * if (n % 2 == 1) 0.86f else 1f
        val before = (own - 0.17f * (1f - own * 0.4f)).coerceAtLeast(0f)
        out.form = ParticleForm.STREAK
        out.x = sparkX(angle, reach, own)
        out.y = sparkY(angle, reach, own)
        out.x2 = sparkX(angle, reach, before)
        out.y2 = sparkY(angle, reach, before)
        out.turn = 0f
        out.line = (if (outer) 2.3f else 1.9f) * (1f - 0.45f * own)
        // They flicker while they go out.
        val flicker = if (own > 0.6f && (n + (own * 22f).toInt()) % 2 == 1) 0.45f else 1f
        out.alpha = fade(own, 0.42f) * flicker
        out.tint = if (outer) ParticleTint.MAIN else ParticleTint.THIRD
        return true
    }

    private fun sparkX(angle: Float, reach: Float, own: Float): Float = cos(angle) * reach * burst(own)

    private fun sparkY(angle: Float, reach: Float, own: Float): Float =
        sin(angle) * reach * burst(own) + 0.45f * own * own - 0.12f

    private fun burst(own: Float): Float = 1f - (1f - own.coerceIn(0f, 1f)).pow(3)

    /** Speed to the side, speed up, color, spin. */
    private val PAPERS = arrayOf(
        floatArrayOf(-1f, 1.6f, 0f, 2.4f),
        floatArrayOf(-0.7f, 2.4f, 1f, -3f),
        floatArrayOf(-0.4f, 2f, 2f, 2f),
        floatArrayOf(-0.15f, 2.9f, 0f, -2.6f),
        floatArrayOf(0.12f, 2.3f, 1f, 3.2f),
        floatArrayOf(0.4f, 2.8f, 2f, -2.2f),
        floatArrayOf(0.68f, 2f, 0f, 2.8f),
        floatArrayOf(0.98f, 2.3f, 1f, -2.4f),
        floatArrayOf(0.85f, 1.3f, 2f, 3f),
        floatArrayOf(-0.85f, 1.1f, 1f, -2f),
    )

    private val PAPER_TINTS = arrayOf(ParticleTint.MAIN, ParticleTint.SECOND, ParticleTint.THIRD)

    private fun paper(i: Int, t: Float, out: Particle): Boolean {
        val p = PAPERS[i]
        out.form = ParticleForm.PAPER
        out.x = p[0] * 1.25f * easeOut(t * 1.3f)
        out.y = -p[1] * t * 0.95f + 3f * t * t
        out.turn = degrees(p[3] * t * 1.6f + p[0])
        out.width = 3f
        out.height = 4.6f * cos(t * 8.8f * (if (p[3] < 0) -1f else 1f) + p[0] * 4f)
        out.alpha = fade(t, 0.6f)
        out.tint = PAPER_TINTS[p[2].toInt()]
        return true
    }

    private const val TURN = (2 * PI).toFloat()

    private fun degrees(radians: Float): Float = radians * 180f / PI.toFloat()

    private fun fade(t: Float, from: Float): Float = 1f - smooth((t - from) / (1f - from))

    private fun easeOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 1f - (1f - x) * (1f - x)
    }

    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}

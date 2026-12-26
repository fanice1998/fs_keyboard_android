package com.fskeyboard.ime.pet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/**
 * Where a pet is on its key and what it is doing. It holds no view and reads no clock: every time is
 * handed to it, in milliseconds. Lengths are in dp of the key it was drawn for.
 */
internal class PetMotion(private val pet: KeyboardPet) {
    /** False when the phone is set to no animations. The pet then stands still, and still eats and grows. */
    var moves = true

    var stage = 0
        private set
    private var stageBefore = 0
    private var grownAt = LONG_AGO
    private var bitAt = LONG_AGO
    private var hoppedAt = LONG_AGO
    private var awakeUntil = LONG_AGO

    /** Runs only while the pet is awake, so it wakes up in the pose it fell asleep in. */
    private var seconds = 0f

    /** Where on the way from the left end to the right end it wants to be. */
    private var wish = 0.3f
    private var x = Float.NaN
    private var going = 0f

    /** Where it wants to look, 0 to the right and 1 to the left. */
    private var side = 0f

    /** The turn itself. The head goes after it, the body after the head and the tail after the body. */
    private var turn = 0f
    private var head = 0f
    private var body = 0f
    private var tail = 0f

    /** How fast the body turns, as a share of its walk: its feet have to move for that too. */
    private var shuffle = 0f
    private var asleep = 1f

    /** What one picture shows. */
    data class Shot(
        val stage: Int,
        val pose: PetPose,
        /** The middle of its lower edge on the key. */
        val x: Float,
        val y: Float,
        /** How much bigger than itself it is just now, and how much wider and lower. */
        val swell: Float,
        val stretch: Float,
        /** 0 as it is, 1 all white, while it turns into the next stage. */
        val white: Float,
        /** How far the sparks around it have come, from 0 to 1. 1 is none. */
        val sparks: Float,
    )

    /** It is [stage] now, without any fuss. */
    fun startAt(stage: Int) {
        this.stage = stage
        stageBefore = stage
        grownAt = LONG_AGO
    }

    fun stir(now: Long, ms: Long = AWAKE_MS) {
        awakeUntil = maxOf(awakeUntil, now + ms)
    }

    fun lookTo(place: Float) {
        wish = place.coerceIn(0f, 1f)
    }

    fun hop(now: Long) {
        hoppedAt = now
        stir(now)
    }

    /** It ate, and is [stage] now. */
    fun bite(now: Long, stage: Int) {
        bitAt = now
        stir(now)
        if (stage == this.stage) return
        if (stage > this.stage) {
            stageBefore = this.stage
            grownAt = now
            hoppedAt = now + GROW_MS
            stir(now, GROWN_AWAKE_MS)
        }
        this.stage = stage
    }

    fun awake(now: Long): Boolean = now < awakeUntil

    /** Moves on by [dt] seconds to [now]. True while something is not at rest yet. */
    fun step(now: Long, dt: Float, keyWidth: Float): Boolean {
        val awake = awake(now)
        asleep = when {
            !moves -> if (awake) 0f else 1f
            awake -> max(0f, asleep - dt * WAKE)
            else -> min(1f, asleep + dt * DOZE)
        }
        if ((awake || asleep < 1f) && moves) seconds += dt
        val home = homeX(keyWidth)
        if (x.isNaN() || !moves) x = home
        val way = home - x
        var pull = 0f
        if (abs(way) < 0.4f) {
            x = home
        } else if (abs(way) > 5f && abs(side(way) - body) > 0.6f) {
            // It turns around before it goes.
            pull = sign(way) * 0.13f
        } else {
            x += way * (1f - exp(-dt * WALK))
            pull = sign(way) * min(1f, abs(way) / 16f)
        }
        if (abs(pull) > 0.12f) side = side(pull)
        going = if (moves) going + (abs(pull) - going) * (1f - exp(-dt * 8f)) else 0f
        if (going < 0.01f) going = 0f
        val turning = turnAround(dt)
        return awake || asleep < 1f || pull != 0f || turning || now - grownAt in 0 until GROW_MS || now - hoppedAt in 0 until HOP_MS
    }

    private fun side(way: Float) = if (way < 0f) 1f else 0f

    /** True until everything looks where it should. */
    private fun turnAround(dt: Float): Boolean {
        val left = maxOf(abs(side - head), abs(side - body), abs(side - tail), abs(side - turn))
        if (left < 0.004f || !moves) {
            turn = side
            head = side
            body = side
            tail = side
            shuffle = 0f
            return false
        }
        turn += (side - turn).coerceIn(-dt * TURN, dt * TURN)
        head += (turn - head) * (1f - exp(-dt * HEAD))
        val before = body
        body += (head - body) * (1f - exp(-dt * BODY))
        tail += (body - tail) * (1f - exp(-dt * TAIL))
        shuffle = min(1f, abs(body - before) / dt * 0.4f)
        return true
    }

    fun shot(now: Long, keyWidth: Float, night: Boolean, coat: Int, look: Int = 0): Shot {
        val grow = if (moves) ((now - grownAt).toFloat() / GROW_MS).coerceIn(0f, 1f) else 1f
        val growing = grow < 1f
        val eating = (1f - abs(now - bitAt - BITE_MS) / BITE_MS.toFloat()).coerceIn(0f, 1f)
        val hop = ((now - hoppedAt).toFloat() / HOP_MS).coerceIn(0f, 1f)
        val up = if (moves && hop > 0f && hop < 1f) sin(hop * PI.toFloat()) * (if (pet.swims) 2f else 7f) else 0f
        val step = if (pet.swims) 0f else abs(sin(seconds * 9f)) * 3.4f * going
        val shown = if (growing && grow < 0.5f) stageBefore else stage
        val y = if (pet.swims) KeyboardPet.KEY_HEIGHT / 2f + pet.heights[shown] / 2f else KeyboardPet.KEY_HEIGHT - FLOOR
        val awake = awake(now)
        return Shot(
            stage = shown,
            pose = PetPose(
                seconds = seconds,
                night = night,
                coat = coat,
                going = min(1f, going + shuffle),
                eating = eating,
                eyesShut = asleep > 0.45f || moves && now % BLINK_EVERY_MS < BLINK_MS,
                glad = awake && now - hoppedAt in 0 until GLAD_MS,
                look = if (shown >= PetGrowth.LOOK_STAGE) look else 0,
                headTurn = head,
                bodyTurn = body,
                tailTurn = tail,
                asleep = asleep,
            ),
            x = if (x.isNaN()) homeX(keyWidth) else x,
            y = y - step - up,
            swell = if (growing) 1f + sin(grow * PI.toFloat()) * 0.22f else 1f,
            stretch = 1f + eating * 0.07f,
            white = if (growing) 1f - abs(grow - 0.5f) * 2f else 0f,
            sparks = grow,
        )
    }

    /** It has the whole key, but for a little room at both ends. */
    private fun homeX(keyWidth: Float): Float {
        val half = pet.halfWidths[stage]
        val from = half + EDGE
        val to = keyWidth - half - EDGE
        return if (to < from) keyWidth / 2f else from + (to - from) * wish
    }

    companion object {
        const val AWAKE_MS = 5_200L
        const val GROW_MS = 1_100L

        /** Between the lower edge of the key and its feet. */
        const val FLOOR = 2.6f

        /** What stays free between the pet and either end of the key. */
        const val EDGE = 4f
        private const val GROWN_AWAKE_MS = 6_000L
        private const val HOP_MS = 420L
        private const val GLAD_MS = 900L
        private const val BITE_MS = 130L
        private const val BLINK_EVERY_MS = 3_900L
        private const val BLINK_MS = 130L
        private const val WALK = 4.6f

        /** What the turn, the head, the body and the tail do in a second. */
        private const val TURN = 4.6f
        private const val HEAD = 17f
        private const val BODY = 9.5f
        private const val TAIL = 7f
        private const val DOZE = 1.3f
        private const val WAKE = 4f
        private const val LONG_AGO = -1_000_000_000L
    }
}

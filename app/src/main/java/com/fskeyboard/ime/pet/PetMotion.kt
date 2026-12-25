package com.fskeyboard.ime.pet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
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

    /** 1 looking right, -1 looking left, and what is between while it turns. */
    private var side = 1f
    private var facing = 1f

    /** What one picture shows. */
    data class Shot(
        val stage: Int,
        val pose: PetPose,
        /** The middle of its lower edge on the key. */
        val x: Float,
        val y: Float,
        val facing: Float,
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
        if (awake && moves) seconds += dt
        val home = homeX(keyWidth)
        if (x.isNaN() || !moves) x = home
        val way = home - x
        var pull = 0f
        if (abs(way) < 0.4f) {
            x = home
        } else {
            x += way * (1f - exp(-dt * WALK))
            pull = sign(way) * min(1f, abs(way) / 16f)
        }
        if (abs(pull) > 0.12f) side = sign(pull)
        going = if (moves) going + (abs(pull) - going) * (1f - exp(-dt * 8f)) else 0f
        if (going < 0.01f) going = 0f
        val turn = side - facing
        facing = if (abs(turn) < 0.02f || !moves) side else facing + sign(turn) * min(abs(turn), dt * TURN)
        return awake || pull != 0f || facing != side || now - grownAt in 0 until GROW_MS || now - hoppedAt in 0 until HOP_MS
    }

    fun shot(now: Long, keyWidth: Float, night: Boolean, coat: Int): Shot {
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
                going = going,
                eating = eating,
                eyesShut = !awake || moves && now % BLINK_EVERY_MS < BLINK_MS,
                glad = awake && now - hoppedAt in 0 until GLAD_MS,
            ),
            x = if (x.isNaN()) homeX(keyWidth) else x,
            y = y - step - up,
            facing = facing,
            swell = if (growing) 1f + sin(grow * PI.toFloat()) * 0.22f else 1f,
            stretch = 1f + eating * 0.07f,
            white = if (growing) 1f - abs(grow - 0.5f) * 2f else 0f,
            sparks = grow,
        )
    }

    /** It keeps clear of the sign for space at the right end. */
    private fun homeX(keyWidth: Float): Float {
        val half = pet.halfWidths[stage]
        val from = half + 4f
        val to = keyWidth - SIGN_ROOM - half
        return if (to < from) (keyWidth - SIGN_ROOM + 3f) / 2f else from + (to - from) * wish
    }

    companion object {
        const val AWAKE_MS = 5_200L
        const val GROW_MS = 1_100L

        /** Between the lower edge of the key and its feet. */
        const val FLOOR = 2.6f

        /** What the sign for space takes at the right end of the key. */
        const val SIGN_ROOM = 31f
        private const val GROWN_AWAKE_MS = 6_000L
        private const val HOP_MS = 420L
        private const val GLAD_MS = 900L
        private const val BITE_MS = 130L
        private const val BLINK_EVERY_MS = 3_900L
        private const val BLINK_MS = 130L
        private const val WALK = 4.6f
        private const val TURN = 5.5f
        private const val LONG_AGO = -1_000_000_000L
    }
}

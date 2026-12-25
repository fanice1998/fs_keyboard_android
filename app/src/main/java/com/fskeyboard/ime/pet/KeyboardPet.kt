package com.fskeyboard.ime.pet

import android.graphics.Canvas

/**
 * A pet that lives on the space key, over any theme, and grows with the characters typed while it is
 * out. The project itself has none, see docs/pets.md. Every length is in dp.
 */
internal interface KeyboardPet {
    /** Kept with what was typed for it, so it never changes. */
    val id: String

    /** Its name in the settings. */
    val title: Int

    /** The name of each stage, [PetGrowth.STAGES] of them. */
    val stages: List<Int>

    /** The name of each coat, [PetGrowth.COATS] of them. */
    val coats: List<Int>

    /** Half its width and its height at each stage, when the space key is [KEY_HEIGHT] high. */
    val halfWidths: FloatArray
    val heights: FloatArray

    /** A pet that swims keeps to the middle of the key and never leaves it. The others stand on its lower edge. */
    val swims: Boolean

    /** The color of the characters that fly to it. White lies under them. */
    val accent: Int

    fun painter(): PetPainter

    companion object {
        /** The height of the space key that pets are drawn for. On a lower key everything is made smaller. */
        const val KEY_HEIGHT = 41f
    }
}

/**
 * Draws one pet. It is made on the main thread and then used by one other thread at a time, so it
 * keeps what it likes but touches nothing outside itself.
 */
internal abstract class PetPainter {
    /** The pet, looking right, with the middle of its lower edge at 0, 0. */
    abstract fun draw(canvas: Canvas, stage: Int, pose: PetPose)

    /** Where it lives, [width] by [height] from 0, 0. It is clipped to the key already. */
    abstract fun drawHome(canvas: Canvas, width: Float, height: Float, night: Boolean, seconds: Float)

    open fun release() = Unit
}

/** What a pet is doing. */
internal data class PetPose(
    /** Runs while the pet is awake and stands still while it sleeps. */
    val seconds: Float = 0f,
    val night: Boolean = false,
    val coat: Int = 0,
    /** 0 standing still, 1 going as fast as it does. */
    val going: Float = 0f,
    /** 0 mouth closed, 1 wide open. */
    val eating: Float = 0f,
    val eyesShut: Boolean = false,
    val glad: Boolean = false,
)

/** Pets from outside this project. A build that has them has an object of the name in [Pets]. */
internal interface PetShelf {
    val pets: List<KeyboardPet>
}

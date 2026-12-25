package com.fskeyboard.ime.decoder

/** Gives each question of an input a score, higher is better. [ModelRunner] owns one and is the only one to call it. */
internal interface SentenceModel<in Input> : AutoCloseable {
    fun score(input: Input): FloatArray

    /** Makes a [score] that is running stop early and throw. From any thread; without one running it does nothing. */
    fun interrupt()
}

package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The library from `engine/feixue_net`, which works the networks out. Its `jni.rs` says what each call does. */
internal object FeixueNet {
    init {
        System.loadLibrary("feixue_net")
    }

    external fun open(file: ByteBuffer): Long

    external fun score(network: Long, input: ByteBuffer, size: Int, output: ByteBuffer): Int

    external fun stop(network: Long, stop: Boolean)

    external fun close(network: Long)
}

/**
 * A network in [file], on the thread that calls [score]. [numbers] writes an input as the network reads it, and
 * [read] turns the score of each row into those of the questions.
 */
internal class FeixueNetwork<Input>(
    /** Mapped. The network reads its weights there as long as it is open. */
    private val file: ByteBuffer,
    private val numbers: (Input) -> IntArray,
    private val read: (Input, FloatArray) -> FloatArray = { _, scores -> scores },
) : SentenceModel<Input> {
    /** 0 once closed. */
    private var network = FeixueNet.open(file).also { check(it != 0L) { "not a network this version reads" } }
    private var input = direct(1024)
    private val output = direct(MOST_ROWS)

    /** Whether a run is going on. Read and changed under [lock], so a stop never hits the next run or a closed network. */
    private var running = false
    private val lock = Any()

    override fun score(input: Input): FloatArray {
        val numbers = numbers(input)
        if (this.input.capacity() < numbers.size * Int.SIZE_BYTES) this.input = direct(numbers.size)
        this.input.asIntBuffer().put(numbers)
        synchronized(lock) {
            check(network != 0L) { "closed" }
            FeixueNet.stop(network, false)
            running = true
        }
        val rows = try {
            FeixueNet.score(network, this.input, numbers.size, output)
        } finally {
            synchronized(lock) { running = false }
        }
        check(rows >= 0) { "no scores: $rows" }
        return read(input, FloatArray(rows).also { output.asFloatBuffer().get(it) })
    }

    override fun interrupt() {
        synchronized(lock) { if (running) FeixueNet.stop(network, true) }
    }

    override fun close() {
        synchronized(lock) {
            FeixueNet.close(network)
            network = 0
        }
    }

    private companion object {
        /** The networks take no more in one run. */
        const val MOST_ROWS = 1024

        fun direct(numbers: Int): ByteBuffer = ByteBuffer.allocateDirect(numbers * Int.SIZE_BYTES).order(ByteOrder.nativeOrder())
    }
}

/** One after the other, the way the networks read their input. */
internal fun numbers(vararg parts: IntArray): IntArray = IntArray(parts.sumOf { it.size }).also { all ->
    parts.fold(0) { at, part -> part.copyInto(all, at); at + part.size }
}

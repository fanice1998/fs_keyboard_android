package com.fskeyboard.ime.decoder

/**
 * A network over a few inputs, one run each, with all scores in a row. All sentences of a run have the same
 * number of characters, so those of another length go into an input of their own.
 */
internal class SeveralInputs<Input>(private val network: SentenceModel<Input>) : SentenceModel<List<Input>> {
    @Volatile
    private var stopped = false

    override fun score(input: List<Input>): FloatArray {
        stopped = false
        return input.map { one ->
            check(!stopped) { "stopped" }
            network.score(one)
        }.fold(FloatArray(0), FloatArray::plus)
    }

    override fun interrupt() {
        stopped = true
        network.interrupt()
    }

    override fun close() = network.close()
}

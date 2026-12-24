package com.fskeyboard.ime.decoder

/**
 * A network over a few inputs, one run each, with all scores in a row. All sentences of a run have the same
 * number of characters. 會意 is quantized while it runs, so what else is in a run changes a score a little as well:
 * sentences whose order must not depend on others go into an input of their own.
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

package com.fskeyboard.ime.decoder

import org.json.JSONObject

/**
 * What 會意 knows characters by. 會意 (SJ-SR-10-31M from BopoMola) is a small language model of characters: it says how
 * well a sentence goes on from the text before it, and never sees the reading.
 */
internal class TextVocabulary(
    characters: String,
    private val beginning: Long,
    private val unknown: Long,
    private val gap: Long,
    /** Tokens of the text before and a sentence together. */
    private val longest: Int,
    /** Characters of the text before that are read. */
    private val before: Int,
    /** With fewer 漢字 than this in front, only those right at the caret count. */
    private val fewCharacters: Int,
) {
    private val ids = HashMap<Int, Long>(characters.length * 2).also { ids ->
        characters.codePoints().toArray().forEachIndexed { at, character -> ids[character] = at + FIRST_CHARACTER }
    }

    /** [sentences] have the same number of characters. [context] must not end in the open reading. */
    fun input(context: String, sentences: List<String>): TextInput {
        val answers = sentences.map { sentence -> sentence.codePoints().toArray().map(::id).toLongArray() }
        val room = longest - answers.maxOf { it.size } - 1
        return TextInput(longArrayOf(beginning) + tokens(context, room), answers)
    }

    private fun tokens(context: String, room: Int): LongArray {
        val points = context.codePoints().toArray().takeLast(before)
        val tokens = ArrayList<Long>(points.size)
        for (point in points) {
            val token = if (Character.isIdeographic(point)) id(point) else gap
            // Marks, letters and digits in a row are one gap.
            if (token != gap || tokens.isNotEmpty() && tokens.last() != gap) tokens += token
        }
        val kept = tokens.takeLast(maxOf(0, room)).dropWhile { it == gap }
        if (kept.count { it != gap } >= fewCharacters) return kept.toLongArray()
        return kept.takeLastWhile { it != gap }.takeLast(CHARACTERS_AT_CARET).toLongArray()
    }

    private fun id(character: Int): Long = ids[character] ?: unknown

    companion object {
        private const val FIRST_CHARACTER = 3L
        private const val CHARACTERS_AT_CARET = 2
        private const val FORMAT = 2

        /** [characters] is the character table, [settings] the JSON file beside it. */
        fun parse(characters: String, settings: String): TextVocabulary {
            val values = JSONObject(settings)
            require(values.getInt("format") == FORMAT) { "tinylm format ${values.getInt("format")}, expected $FORMAT" }
            return TextVocabulary(
                characters,
                beginning = values.getLong("bos"),
                unknown = values.getLong("unk"),
                gap = values.getLong("sep_id"),
                longest = values.getInt("ctx"),
                before = values.getInt("left_len"),
                fewCharacters = values.getInt("boundary_k"),
            )
        }
    }
}

/** [before] is read once for all [sentences]. */
internal class TextInput(val before: LongArray, val sentences: List<LongArray>) {
    fun fill(tensors: OnnxNetwork.Tensors) {
        tensors.longs("pre", before, 1, before.size)
        tensors.rows("cand", sentences)
    }
}

/**
 * 會意 over a few inputs, one run each, with all scores in a row. The network is quantized while it runs, so what
 * else is in a run changes a score a little. Sentences whose order must not depend on others go
 * into an input of their own.
 */
internal class TextModel(private val network: SentenceModel<TextInput>) : SentenceModel<List<TextInput>> {
    @Volatile
    private var stopped = false

    override fun score(input: List<TextInput>): FloatArray {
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

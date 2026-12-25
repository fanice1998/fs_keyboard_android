package com.fskeyboard.ime.decoder

import org.json.JSONObject

/**
 * What 會意 knows characters by. 會意 (SJ-SR-10-31M from BopoMola) is a small language model of characters: it says how
 * well a sentence goes on from the text before it, and never sees the reading.
 */
internal class TextVocabulary(
    characters: String,
    private val beginning: Int,
    private val unknown: Int,
    private val gap: Int,
    /** Tokens of the text before and a sentence together. */
    private val longest: Int,
    /** Characters of the text before that are read. */
    private val before: Int,
    /** With fewer 漢字 than this in front, only those right at the caret count. */
    private val fewCharacters: Int,
) {
    private val ids = HashMap<Int, Int>(characters.length * 2).also { ids ->
        characters.codePoints().toArray().forEachIndexed { at, character -> ids[character] = at + FIRST_CHARACTER }
    }

    /** [sentences] have the same number of characters. [context] must not end in the open reading. */
    fun input(context: String, sentences: List<String>): TextInput {
        val answers = sentences.map { sentence -> sentence.codePoints().toArray().map(::id).toIntArray() }
        val room = longest - answers.maxOf { it.size } - 1
        return TextInput(intArrayOf(beginning) + tokens(context, room), answers)
    }

    /** What `text.rs` reads to go on after [context] for [ways] ways of at most [steps] characters. */
    fun continuation(context: String, ways: Int, steps: Int): IntArray {
        val before = intArrayOf(beginning) + tokens(context, longest - steps - 1)
        return numbers(intArrayOf(before.size, ways, steps, gap, FIRST_CHARACTER), before)
    }

    /** The characters of [ids] as text. Ids that are no character are left out. */
    fun text(ids: IntArray): String = buildString {
        for (id in ids) characterOf.getOrNull(id - FIRST_CHARACTER)?.let(::appendCodePoint)
    }

    /** Whether every character of [text] is one 會意 knows. */
    fun knows(text: String): Boolean = text.codePoints().allMatch { it in ids }

    private val characterOf = characters.codePoints().toArray()

    private fun tokens(context: String, room: Int): IntArray {
        val points = context.codePoints().toArray().takeLast(before)
        val tokens = ArrayList<Int>(points.size)
        for (point in points) {
            val token = if (Character.isIdeographic(point)) id(point) else gap
            // Marks, letters and digits in a row are one gap.
            if (token != gap || tokens.isNotEmpty() && tokens.last() != gap) tokens += token
        }
        val kept = tokens.takeLast(maxOf(0, room)).dropWhile { it == gap }
        if (kept.count { it != gap } >= fewCharacters) return kept.toIntArray()
        return kept.takeLastWhile { it != gap }.takeLast(CHARACTERS_AT_CARET).toIntArray()
    }

    private fun id(character: Int): Int = ids[character] ?: unknown

    companion object {
        private const val FIRST_CHARACTER = 3
        private const val CHARACTERS_AT_CARET = 2
        private const val FORMAT = 2

        /** [characters] is the character table, [settings] the JSON file beside it. */
        fun parse(characters: String, settings: String): TextVocabulary {
            val values = JSONObject(settings)
            require(values.getInt("format") == FORMAT) { "tinylm format ${values.getInt("format")}, expected $FORMAT" }
            return TextVocabulary(
                characters,
                beginning = values.getInt("bos"),
                unknown = values.getInt("unk"),
                gap = values.getInt("sep_id"),
                longest = values.getInt("ctx"),
                before = values.getInt("left_len"),
                fewCharacters = values.getInt("boundary_k"),
            )
        }
    }
}

/** [before] is read once for all [sentences]. */
internal class TextInput(val before: IntArray, val sentences: List<IntArray>) {
    /** This as the network reads it, see `engine/feixue_net/src/text.rs`. */
    fun numbers(): IntArray =
        numbers(intArrayOf(before.size, sentences.size, sentences[0].size), before, *sentences.toTypedArray())
}

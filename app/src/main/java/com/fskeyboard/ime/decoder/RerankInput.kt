package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone

/** One thing to ask the model: how well [text] answers [reading]. A null reading leaves it out. */
internal class RerankQuestion(val reading: List<SyllableReading>?, val text: String)

/**
 * The model's input for a few questions behind the same text.
 *
 * Every question is a path of tokens: the text before, the reading, then the answer. The paths are laid
 * into one tree, in which a token sees itself and the tokens it hangs from. So whatever two questions have
 * in common at the start is worked out once, and all of them are scored in one run.
 */
internal class RerankInput private constructor(
    private val tokens: TokenTree,
    /** Places in the sequence where the next character is asked for, rising. */
    val asked: LongArray,
    /** Per row, the index in [asked] for each character of the answer. */
    val askedAt: Array<LongArray>,
    /** Per row, the characters of the answer as output numbers. */
    val answers: Array<LongArray>,
    /** Which question each row asks. One may be asked twice, with another tone at the end. */
    private val questionOf: IntArray,
    private val questions: Int,
) {
    val length: Int get() = tokens.size
    val ids: LongArray get() = tokens.column { it.id }
    val bases: LongArray get() = tokens.column { it.base }
    val tones: LongArray get() = tokens.column { it.tone }
    val types: LongArray get() = tokens.column { it.type }
    val positions: LongArray get() = tokens.positions()

    /** Writes this into the model's inputs. */
    fun fill(tensors: OnnxNetwork.Tensors) {
        tensors.longs("ids", ids, 1, length)
        tensors.longs("bases", bases, 1, length)
        tensors.longs("tones", tones, 1, length)
        tensors.longs("types", types, 1, length)
        tensors.longs("positions", positions, 1, length)
        tensors.flags("mask", mask(), 1, 1, length, length)
        tensors.longs("proj_pos", asked, asked.size)
        tensors.rows("target_node", askedAt.asList())
        tensors.rows("target_ids", answers.asList())
    }

    /** Row after row: 1 where token `row` sees token `column`. */
    fun mask(): ByteArray = tokens.mask()

    /** The score of each question from the score of each row: the better of its ways to read it. */
    fun perQuestion(rows: FloatArray): FloatArray {
        val best = FloatArray(questions) { Float.NEGATIVE_INFINITY }
        rows.forEachIndexed { row, score -> best[questionOf[row]] = maxOf(best[questionOf[row]], score) }
        return best
    }

    companion object {
        /** Characters of the text before that the model reads. */
        private const val CONTEXT_CHARACTERS = 64

        /** Syllables that end a sentence as a particle in the neutral tone, whatever tone was typed. */
        private val PARTICLES = setOf("ㄅㄚ", "ㄇㄚ", "ㄋㄜ", "ㄌㄚ", "ㄌㄨㄛ", "ㄓㄜ", "ㄚ", "ㄛ", "ㄧㄚ", "ㄧㄝ")

        /** A question about nothing, of an ordinary size. */
        val WARM_UP: RerankInput by lazy {
            val characters = List(8) { ('一' + it).toString() }
            of(RerankVocabulary(characters, emptyList()), "", listOf(RerankQuestion(null, characters.joinToString(""))))
        }

        /** Whether the model has a word for every character of [text], one per syllable. */
        fun canAsk(vocabulary: RerankVocabulary, text: String, syllables: Int): Boolean {
            val points = text.codePoints().toArray()
            return points.size == syllables && points.all { vocabulary.character(it) != null }
        }

        /** Every question must pass [canAsk] with the same number of syllables. */
        fun of(vocabulary: RerankVocabulary, context: String, questions: List<RerankQuestion>): RerankInput {
            val tokens = TokenTree()
            var stem = tokens.child(TokenTree.NO_PARENT, Token(id = RerankVocabulary.BOS))
            for (point in context.codePoints().toArray().takeLast(CONTEXT_CHARACTERS)) {
                stem = tokens.child(stem, Token(id = vocabulary.character(point) ?: RerankVocabulary.UNKNOWN))
            }
            stem = tokens.child(stem, Token(id = RerankVocabulary.SEP))

            // Token of each character asked for, and its place among them. New tokens only go to the end.
            val asked = LinkedHashMap<Int, Long>()
            val askedAt = ArrayList<LongArray>()
            val answers = ArrayList<LongArray>()
            val questionOf = ArrayList<Int>()
            questions.forEachIndexed { index, question ->
                val answer = question.text.codePoints().toArray().map { checkNotNull(vocabulary.character(it)) }
                for (reading in waysToRead(question.reading, vocabulary)) {
                    var at = tokens.child(reading.fold(stem, tokens::child), Token(id = RerankVocabulary.OUT))
                    askedAt += LongArray(answer.size) { character ->
                        if (character > 0) at = tokens.child(at, Token(id = answer[character - 1], type = Token.ANSWER))
                        asked.getOrPut(at) { asked.size.toLong() }
                    }
                    answers += LongArray(answer.size) { answer[it] - RerankVocabulary.FIRST_TARGET }
                    questionOf += index
                }
            }
            return RerankInput(
                tokens,
                asked.keys.map { it.toLong() }.toLongArray(),
                askedAt.toTypedArray(),
                answers.toTypedArray(),
                questionOf.toIntArray(),
                questions.size,
            )
        }

        private fun waysToRead(reading: List<SyllableReading>?, vocabulary: RerankVocabulary): List<List<Token>> {
            if (reading == null) return listOf(emptyList())
            val typed = reading.map { token(it.body, it.tone, vocabulary) }
            val last = reading.last()
            if (last.body !in PARTICLES || last.tone == ZhuyinTone.NEUTRAL) return listOf(typed)
            return listOf(typed, typed.dropLast(1) + token(last.body, ZhuyinTone.NEUTRAL, vocabulary))
        }

        private fun token(body: String, tone: ZhuyinTone, vocabulary: RerankVocabulary) =
            Token(base = vocabulary.base(body), tone = RerankVocabulary.tone(tone), type = Token.READING)
    }
}

/** What the model reads at one place: a character or mark by its [id], or a syllable by [base] and [tone]. */
internal data class Token(val id: Long = 0, val base: Long = 0, val tone: Long = 0, val type: Long = TEXT) {
    companion object {
        const val TEXT = 0L
        const val READING = 1L
        const val ANSWER = 2L
    }
}

/** Tokens in the order they are fed to the model. Each hangs from an earlier one, and no two siblings are equal. */
internal class TokenTree {
    private val tokens = ArrayList<Token>()
    private val parents = ArrayList<Int>()
    private val positions = ArrayList<Long>()
    private val children = HashMap<Pair<Int, Token>, Int>()

    val size: Int get() = tokens.size

    /** The number of [token] under [parent], added when it is new. */
    fun child(parent: Int, token: Token): Int = children.getOrPut(parent to token) {
        tokens += token
        parents += parent
        positions += if (parent == NO_PARENT) 0 else positions[parent] + 1
        tokens.lastIndex
    }

    inline fun column(value: (Token) -> Long): LongArray = LongArray(size) { value(at(it)) }

    fun at(index: Int): Token = tokens[index]

    /** Distance from the first token. Alternatives stand at the same place. */
    fun positions(): LongArray = positions.toLongArray()

    fun mask(): ByteArray {
        val seen = ByteArray(size * size)
        for (token in 0 until size) {
            val above = parents[token]
            if (above != NO_PARENT) seen.copyInto(seen, token * size, above * size, above * size + size)
            seen[token * size + token] = 1
        }
        return seen
    }

    companion object {
        const val NO_PARENT = -1
    }
}

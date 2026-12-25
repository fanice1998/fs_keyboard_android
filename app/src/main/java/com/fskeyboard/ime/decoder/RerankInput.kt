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
    val asked: IntArray,
    /** Per row, the index in [asked] for each character of the answer. */
    val askedAt: Array<IntArray>,
    /** Per row, the characters of the answer. */
    val answers: Array<IntArray>,
    /** Which question each row asks. One may be asked twice, with another tone at the end. */
    private val questionOf: IntArray,
    private val questions: Int,
) {
    val length: Int get() = tokens.size
    val ids: IntArray get() = tokens.column { it.id }
    val bases: IntArray get() = tokens.column { it.base }
    val tones: IntArray get() = tokens.column { it.tone }
    val types: IntArray get() = tokens.column { it.type }

    /** The token each one hangs from, [TokenTree.NO_PARENT] for the first. */
    val parents: IntArray get() = tokens.parents()

    /** This as the network reads it, see `engine/feixue_net/src/reading.rs`. */
    fun numbers(): IntArray = numbers(
        intArrayOf(length, asked.size, answers.size, answers[0].size),
        ids, bases, tones, types, parents, asked, *askedAt, *answers,
    )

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
            val asked = LinkedHashMap<Int, Int>()
            val askedAt = ArrayList<IntArray>()
            val answers = ArrayList<IntArray>()
            val questionOf = ArrayList<Int>()
            questions.forEachIndexed { index, question ->
                val answer = question.text.codePoints().toArray().map { checkNotNull(vocabulary.character(it)) }
                for (reading in waysToRead(question.reading, vocabulary)) {
                    var at = tokens.child(reading.fold(stem, tokens::child), Token(id = RerankVocabulary.OUT))
                    askedAt += IntArray(answer.size) { character ->
                        if (character > 0) at = tokens.child(at, Token(id = answer[character - 1], type = Token.ANSWER))
                        asked.getOrPut(at) { asked.size }
                    }
                    answers += answer.toIntArray()
                    questionOf += index
                }
            }
            return RerankInput(
                tokens,
                asked.keys.toIntArray(),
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
internal data class Token(val id: Int = 0, val base: Int = 0, val tone: Int = 0, val type: Int = TEXT) {
    companion object {
        const val TEXT = 0
        const val READING = 1
        const val ANSWER = 2
    }
}

/** Tokens in the order they are fed to the model. Each hangs from an earlier one, and no two siblings are equal. */
internal class TokenTree {
    private val tokens = ArrayList<Token>()
    private val parents = ArrayList<Int>()
    private val children = HashMap<Pair<Int, Token>, Int>()

    val size: Int get() = tokens.size

    /** The number of [token] under [parent], added when it is new. */
    fun child(parent: Int, token: Token): Int = children.getOrPut(parent to token) {
        tokens += token
        parents += parent
        tokens.lastIndex
    }

    inline fun column(value: (Token) -> Int): IntArray = IntArray(size) { value(at(it)) }

    fun at(index: Int): Token = tokens[index]

    fun parents(): IntArray = parents.toIntArray()

    companion object {
        const val NO_PARENT = -1
    }
}

package com.fskeyboard.ime.decoder

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** 會意 as [NextWords] asks it: how sentences follow a text, and how the text itself would go on. */
internal interface ContinuingModel : AutoCloseable {
    /** The base 10 logarithm of each sentence's chance after the text, see [TextInput]. */
    fun score(input: TextInput): FloatArray

    /** The likeliest ways on, best first: their character ids and scores. [numbers] from [TextVocabulary.continuation]. */
    fun goOn(numbers: IntArray, steps: Int): List<Pair<IntArray, Float>>

    /** Makes a run that is going on stop early and throw. From any thread. */
    fun interrupt()
}

/** 會意 from its file. */
internal class FeixueContinuing(private val network: FeixueNetwork<TextInput>) : ContinuingModel {
    override fun score(input: TextInput) = network.score(input)

    override fun goOn(numbers: IntArray, steps: Int) = network.goOn(numbers, steps)

    override fun interrupt() = network.interrupt()

    override fun close() = network.close()
}

/**
 * The words to offer once a text is typed, before the next one starts. The tables know which words often come
 * after the last word; 會意 reads the whole text in front and writes a few ways on, whose first words join them.
 * All are then put in the order of 會意's chance for each right after the text.
 *
 * Measured on the words people typed next (docs/perf/next-words.md), this finds the next word in the first
 * three about two and a half times as often as the tables alone.
 *
 * It opens 會意 a second time, the first time it is asked: the weights stay mapped, so that costs little memory.
 * It runs on a thread of its own at low priority. [ask] and [cancel] are for the editor's thread; an answer
 * comes there too, or never when something newer was asked or [cancel] came first.
 */
internal class NextWords(
    private val characters: TextVocabulary,
    /** Tells a word from a part of one, for the first word of a way on. */
    private val words: WordTable,
    private val open: () -> ContinuingModel,
    /** Runs a job later on the editor's thread. */
    private val post: (Runnable) -> Unit,
    private val guard: OpeningGuard = OpeningGuard(null),
) {
    private val thread: ExecutorService = Executors.newSingleThreadExecutor { job ->
        Thread(job, "fs-next").apply {
            isDaemon = true
            priority = TextJudge.PRIORITY
        }
    }

    /** Touched on [thread] only. Null until the first ask, and for good once opening failed. */
    private var model: ContinuingModel? = null
    private var failed = false

    @Volatile
    private var running: ContinuingModel? = null

    private class Ask {
        @Volatile
        var stale = false
    }

    private var current: Ask? = null

    /** The best of [tables] and 會意's own words after [context], at most [LIMIT], best first. */
    fun ask(context: String, tables: List<String>, answer: (List<String>) -> Unit) {
        cancel()
        val ask = Ask()
        current = ask
        try {
            thread.execute {
                if (ask.stale) return@execute
                val ranked = try {
                    ranked(context, tables, ask)
                } catch (_: Throwable) {
                    // Stopped, broken or out of memory: the tables' words stay.
                    null
                }
                if (ranked != null && !ask.stale) {
                    post(
                        Runnable {
                            if (current === ask) {
                                current = null
                                answer(ranked)
                            }
                        },
                    )
                }
            }
        } catch (_: RejectedExecutionException) {
            current = null
        }
    }

    /** The last answer does not come any more. */
    fun cancel() {
        val ask = current ?: return
        current = null
        ask.stale = true
        running?.interrupt()
    }

    fun close() {
        cancel()
        try {
            thread.execute {
                model?.close()
                model = null
                failed = true
            }
        } catch (_: RejectedExecutionException) {
            // Closed before.
        }
        thread.shutdown()
    }

    private fun model(): ContinuingModel? {
        if (model == null && !failed) {
            model = try {
                guard.watch { open().also { it.goOn(characters.continuation("", WAYS, STEPS), STEPS) } }
            } catch (_: Throwable) {
                failed = true
                null
            }
        }
        return model
    }

    private fun ranked(context: String, tables: List<String>, ask: Ask): List<String>? {
        val model = model() ?: return null
        running = model
        try {
            val known = LinkedHashSet<String>()
            val strange = ArrayList<String>()
            for (word in tables) if (fits(word)) known += word else strange += word
            for ((ids, _) in model.goOn(characters.continuation(context, WAYS, STEPS), STEPS)) {
                firstWord(characters.text(ids))?.let(known::add)
            }
            if (ask.stale) return null
            val scored = known.groupBy { it.codePointCount(0, it.length) }.values.flatMap { some ->
                if (ask.stale) return null
                some.zip(model.score(characters.input(context, some)).asList())
            }
            return rank(scored, strange)
        } finally {
            running = null
        }
    }

    private fun fits(word: String): Boolean {
        val length = word.codePointCount(0, word.length)
        return length in 1..LONGEST && word.codePoints().allMatch(Character::isIdeographic) && characters.knows(word)
    }

    /** The longest start of [text] that is a word, of [LONGEST] characters at most, or else its first character. */
    private fun firstWord(text: String): String? {
        val points = text.codePoints().toArray()
        if (points.isEmpty() || !Character.isIdeographic(points[0])) return null
        for (length in minOf(LONGEST, points.size) downTo 2) {
            val start = String(points, 0, length)
            if (start.codePoints().allMatch(Character::isIdeographic) && words.find(start) >= 0) return start
        }
        return String(points, 0, 1)
    }

    companion object {
        /** Words in a row of chips. */
        const val LIMIT = 8

        /** Words the tables give to choose from. */
        const val FROM_TABLES = 20

        /** Ways 會意 goes on, and how far. Its first words are all that is used, so four characters are enough. */
        const val WAYS = 8
        const val STEPS = 4

        /** Characters of a word at most. */
        const val LONGEST = 4

        /** Best first; equal scores keep the order they came in. Words 會意 cannot read stay behind, as they came. */
        fun rank(scored: List<Pair<String, Float>>, strange: List<String>): List<String> =
            (scored.sortedByDescending { it.second }.map { it.first } + strange).distinct().take(LIMIT)
    }
}

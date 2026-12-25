package com.fskeyboard.ime.glide

import com.fskeyboard.ime.candidate.EnglishSuggest
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ShiftMode
import com.fskeyboard.ime.selection.GlideWords
import com.fskeyboard.ime.selection.KeyReadings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What [GlideTyping] asks for and gives back. Everything runs on the editor's thread but what says otherwise. */
internal interface GlideHost {
    /** True while the keyboard is zhuyin, false for English. */
    fun isZhuyin(): Boolean

    /** The syllables open in front of the caret, and the text before them. */
    fun open(): List<SyllableReading>
    fun context(): String

    /** Something to find words with on another thread. Null while there are no words. */
    fun glideWords(): GlideWords?

    /** Every syllable there is, without tones. */
    fun syllables(): Collection<String>

    /** The English words with their counts. Not on the editor's thread. */
    fun englishWords(): List<Pair<String, Int>>

    /** English words the user taught the keyboard. */
    fun ownWords(): List<String>

    /** The finger still moves. Nothing is typed yet. */
    fun showGuesses(texts: List<String>)

    fun typeZhuyin(syllables: List<SyllableReading>, ways: KeyReadings)
    fun typeEnglish(words: List<String>)

    /** No word came out of the glide. The row goes back to what is open. */
    fun typedNothing()
}

/**
 * Turns glides into what is typed. The work is done [inBackground], one piece after the other, because a long
 * glide takes longer than a frame. While the finger moves only the newest guess is worked on. When it lifts
 * the result arrives by [post], and whoever is about to type something else calls [settle] first, so the
 * order of keys and glides is kept.
 */
internal class GlideTyping(
    private val host: GlideHost,
    private val inBackground: (Runnable) -> Unit,
    private val post: (Runnable) -> Unit,
) {
    /** The guess for a finger that still moves. */
    private var guessing: Job? = null

    /** The glide that ended and is not typed yet. */
    private var ended: Job? = null

    /** What was open when the finger went down. It does not change while it glides. */
    private var start: Start? = null

    private class Start(val zhuyin: Boolean, val open: List<SyllableReading>, val context: String, val own: List<String>)

    /** What a glide says. */
    private sealed interface Said {
        class Zhuyin(val texts: List<String>, val syllables: List<SyllableReading>, val ways: KeyReadings) : Said
        class English(val words: List<String>) : Said
    }

    private class Job(val stroke: GlideStroke, val start: Start) {
        /** Written in the background before [done]. */
        @Volatile
        var said: Said? = null
        val done = CountDownLatch(1)
    }

    /** The finger is on its way. A guess that is still being worked on is not interrupted, so this may be called often. */
    fun moving(stroke: GlideStroke) {
        settle()
        val start = start()
        if (guessing != null) return
        val job = Job(stroke, start)
        guessing = job
        work(job) {
            if (guessing !== job) return@work
            guessing = null
            when (val said = job.said) {
                is Said.Zhuyin -> host.showGuesses(said.texts)
                is Said.English -> host.showGuesses(said.words)
                null -> Unit
            }
        }
    }

    /** The glide, or a word of it, is over. */
    fun ended(stroke: GlideStroke) {
        settle()
        val job = Job(stroke, start())
        start = null
        guessing = null
        ended = job
        work(job) { finish(job) }
    }

    /** The finger glided and means nothing by it. */
    fun dropped() {
        settle()
        val glided = start != null
        start = null
        guessing = null
        if (glided) host.typedNothing()
    }

    /** Types the glide that ended, if it is not typed yet. */
    fun settle() {
        val job = ended ?: return
        if (job.done.await(LONGEST_WAIT_MS, TimeUnit.MILLISECONDS)) {
            finish(job)
        } else {
            ended = null
            host.typedNothing()
        }
    }

    /** Forgets everything under way, because the field is another one. */
    fun forget() {
        ended = null
        guessing = null
        start = null
    }

    private fun start(): Start = start ?: run {
        val zhuyin = host.isZhuyin()
        if (zhuyin && words == null) words = host.glideWords()
        Start(
            zhuyin,
            if (zhuyin) host.open() else emptyList(),
            if (zhuyin) host.context() else "",
            if (zhuyin) emptyList() else host.ownWords(),
        )
    }.also { start = it }

    private fun work(job: Job, then: () -> Unit) = inBackground {
        try {
            job.said = if (job.start.zhuyin) readZhuyin(job) else readEnglish(job)
        } catch (_: Exception) {
            // A glide that cannot be read types nothing.
        } finally {
            job.done.countDown()
        }
        post(then)
    }

    private fun finish(job: Job) {
        if (ended !== job) return
        ended = null
        when (val said = job.said) {
            is Said.Zhuyin -> host.typeZhuyin(said.syllables, said.ways)
            is Said.English -> host.typeEnglish(said.words)
            null -> host.typedNothing()
        }
    }

    // What follows belongs to the background. Only [words] is set from outside, before a glide needs it.

    @Volatile
    private var words: GlideWords? = null
    private var zhuyin: Pair<Map<Char, Spot>, ZhuyinGlide>? = null
    private var english: Pair<Map<Char, Spot>, EnglishGlide>? = null
    private val counted by lazy(LazyThreadSafetyMode.NONE) { host.englishWords() }

    private fun readZhuyin(job: Job): Said? {
        val path = job.stroke.path
        if (path.comesBack(NEXT_KEY)) return null
        val keys = job.stroke.keys
        val reader = zhuyin?.takeIf { it.first == keys }?.second
            ?: ZhuyinGlide(host.syllables(), keys).also { zhuyin = keys to it }
        val ways = reader.read(path) ?: return null
        val sentences = (words ?: return null).read(job.start.open, ways, job.start.context)
        for (sentence in sentences) {
            val cut = ways.keepFor(sentences.map { it.syllables }, LIKELY).cutInto(sentence.syllables) ?: continue
            return Said.Zhuyin(sentences.map { it.text }, sentence.syllables, cut)
        }
        return null
    }

    private fun readEnglish(job: Job): Said? {
        val stroke = job.stroke
        if (!stroke.fromSpace && !stroke.toSpace && stroke.path.comesBack(SAME_KEY)) return null
        val reader = english?.takeIf { it.first == stroke.keys }?.second
            ?: EnglishGlide(counted, stroke.keys).also { english = stroke.keys to it }
        val words = reader.read(stroke.path, stroke.fromSpace, stroke.toSpace, own = job.start.own)
        if (words.isEmpty()) return null
        val shown = when (stroke.shift) {
            ShiftMode.OFF -> words
            ShiftMode.ONCE -> words.map { EnglishSuggest.applyCase("Aa", it) }
            ShiftMode.LOCKED -> words.map { it.uppercase() }
        }
        return Said.English(shown.distinct())
    }

    private companion object {
        /** How long a key waits for the glide before it. */
        const val LONGEST_WAIT_MS = 1_500L

        /** How much worse (ln) than the best way a syllable may be to stay among the choices of the row. */
        const val LIKELY = 3.0

        /**
         * A glide back to its first key that stayed within this distance (in keys) lets go of a key pressed by mistake.
         * English has words like "lol" that go to the next key and back.
         */
        const val NEXT_KEY = 1.3f
        const val SAME_KEY = 0.85f
    }
}

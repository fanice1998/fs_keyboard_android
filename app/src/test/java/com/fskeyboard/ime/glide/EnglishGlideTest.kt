package com.fskeyboard.ime.glide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishGlideTest {
    private val glide = EnglishGlide(
        listOf("the" to 9000, "you" to 5000, "see" to 3000, "station" to 900, "pot" to 100, "pit" to 80, "put" to 700, "don't" to 600, "a" to 4000, "oo" to 9),
        ENGLISH_KEYS,
    )
    private val finger = GlideFinger(ENGLISH_KEYS)
    private val space = Spot(5.5f, 4.6f)

    @Test
    fun aWordIsReadFromItsWholeWay() {
        for (word in listOf("the", "you", "station", "put")) assertEquals(word, glide.read(finger.over(word), false, false).first())
        // Double letters add nothing to the way.
        assertEquals("see", glide.read(finger.over("se"), false, false).first())
        assertEquals("don't", glide.read(finger.over("dont"), false, false).first())
    }

    @Test
    fun neighboursAreOfferedToo() {
        val words = glide.read(finger.over("pot"), false, false)
        assertTrue("$words", words.containsAll(listOf("pot", "pit", "put")))
        assertEquals(2, glide.read(finger.over("pot"), false, false, limit = 2).size)
    }

    @Test
    fun theWayFromAndToTheSpaceBarBelongsToNoLetter() {
        val keys = "you".map(ENGLISH_KEYS::getValue)
        assertEquals("you", glide.read(finger.through(listOf(listOf(space) + keys)), fromSpace = true, toSpace = false).first())
        assertEquals("you", glide.read(finger.through(listOf(keys + space)), fromSpace = false, toSpace = true).first())
        assertEquals("a", glide.read(finger.through(listOf(listOf(space, ENGLISH_KEYS.getValue('a'), space))), fromSpace = true, toSpace = true).first())
    }

    @Test
    fun wordsOfTheUserAreFoundAndNothingElseIsMadeUp() {
        assertTrue("fanice" !in glide.read(finger.over("fanice"), false, false))
        assertEquals("fanice", glide.read(finger.over("fanice"), false, false, own = listOf("fanice")).first())
        assertEquals(emptyList<String>(), glide.read(finger.over("qzpm"), false, false))
        assertEquals(emptyList<String>(), glide.read(GlidePath.of(listOf(Spot(1f, 1f), Spot(1.2f, 1f))), false, false))
    }
}

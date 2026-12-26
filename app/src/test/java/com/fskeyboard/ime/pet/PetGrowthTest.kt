package com.fskeyboard.ime.pet

import android.content.Context
import com.fskeyboard.ime.R
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.shop.FakeShelf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment.getApplication
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PetGrowthTest {
    private val fish = PlainPet("fish")
    private val bird = PlainPet("bird", swims = false)

    private var shelf: FakeShelf? = null

    /** A test build with things to sell has every coat, look and pet at once. A buyer has to type for them. */
    private fun likeABuyer() {
        shelf = FakeShelf()
    }

    @Before
    fun setUp() {
        Pets.forTests = listOf(fish, bird)
    }

    @After
    fun tearDown() {
        shelf?.close()
        Pets.forTests = null
    }

    @Test
    fun aCharacterIsOneBiteHoweverItIsMade() {
        assertEquals(listOf("今", "天", "好", "冷", "！"), PetGrowth.bites("今天 好冷！\n"))
        assertEquals(listOf("h", "i"), PetGrowth.bites("hi "))
        assertEquals("a family of three", 1, PetGrowth.bites("👨‍👩‍👧").size)
        assertEquals("a wave with a skin tone", 1, PetGrowth.bites("👋🏽").size)
        assertEquals("a heart with its color sign", 1, PetGrowth.bites("❤️").size)
        assertEquals("an accent of its own", listOf("e\u0301", "a"), PetGrowth.bites("e\u0301a"))
        assertEquals(emptyList<String>(), PetGrowth.bites(" \n\t\u3000"))
        assertEquals(emptyList<String>(), PetGrowth.bites(""))
    }

    @Test
    fun itGrowsAtTheseNumbers() {
        val stages = listOf(0, 49, 50, 999, 1_000, 4_999, 5_000, 19_999, 20_000, 900_000).map { PetGrowth.stageOf(it) }
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4), stages)
        assertEquals(0f, PetGrowth.progress(50), 0f)
        assertEquals(0.5f, PetGrowth.progress(3_000), 0f)
        assertEquals(1f, PetGrowth.progress(20_000), 0f)
        assertEquals(listOf(true, true, false, false), (0 until PetGrowth.COATS).map { PetGrowth.hasCoat(it, 5_000) })
    }

    @Test
    fun eachPetKeepsWhatWasTypedForIt() {
        val keeper = PetKeeper(getApplication())
        assertNull(keeper.pet)
        keeper.choose(fish)
        assertSame(fish, keeper.pet)
        assertEquals(3, keeper.feed(fish, 3))
        assertEquals(7, keeper.feed(bird, 7))
        assertEquals(5, keeper.feed(fish, 2))
        keeper.save()
        val later = PetKeeper(getApplication())
        assertEquals(5, later.count(fish))
        assertEquals(7, later.count(bird))
        later.choose(null)
        assertNull(PetKeeper(getApplication()).pet)
        assertEquals("it is still there when it comes back", 5, PetKeeper(getApplication()).count(fish))
    }

    @Test
    fun onlyNumbersAreKept() {
        val keeper = PetKeeper(getApplication())
        keeper.choose(fish)
        keeper.feed(fish, 12)
        keeper.save()
        val kept = getApplication().getSharedPreferences(KeyboardPreferences.NAME, Context.MODE_PRIVATE).all
        assertEquals(mapOf("pet" to "fish", "pet_count_fish" to 12), kept)
    }

    @Test
    fun aCoatHasToBeGrownInto() {
        likeABuyer()
        val keeper = PetKeeper(getApplication())
        keeper.wear(fish, 1)
        assertEquals(0, keeper.coat(fish))
        keeper.feed(fish, 5_000)
        assertEquals(1, keeper.coat(fish))
    }

    @Test
    fun aPetThatThisBuildDoesNotHaveIsNone() {
        PetKeeper(getApplication()).choose(fish)
        Pets.forTests = emptyList()
        assertNull(PetKeeper(getApplication()).pet)
    }

    @Test
    fun itFallsAsleepAndWakesUpWhereItWas() {
        val motion = PetMotion(fish)
        motion.startAt(2)
        motion.stir(0)
        motion.lookTo(1f)
        var now = 0L
        fun run(ms: Int): Boolean {
            var busy = true
            repeat(ms / 33) { now += 33; busy = motion.step(now, 0.033f, 147f) }
            return busy
        }
        assertTrue(run(1_000))
        val there = motion.shot(now, 147f, false, 0)
        assertTrue("it went to the right", there.x > 80f)
        assertTrue("and stays on the key", there.x + fish.halfWidths[2] <= 147f - PetMotion.EDGE + 0.01f)
        assertFalse("nothing is drawn while it sleeps", run(6_000))
        val asleep = motion.shot(now, 147f, false, 0)
        assertTrue(asleep.pose.eyesShut)
        run(60_000)
        assertEquals(asleep, motion.shot(now, 147f, false, 0))
        motion.stir(now)
        run(500)
        assertFalse("awake again", motion.shot(now, 147f, false, 0).pose.eyesShut && motion.shot(now + 500, 147f, false, 0).pose.eyesShut)
    }

    @Test
    fun itTurnsAroundOnePartAfterTheOther() {
        val motion = PetMotion(fish)
        motion.startAt(2)
        motion.stir(0)
        motion.lookTo(1f)
        var now = 0L
        fun frame(): PetMotion.Shot { now += 16; motion.step(now, 0.016f, 147f); return motion.shot(now, 147f, false, 0) }
        repeat(100) { frame() }
        val before = motion.shot(now, 147f, false, 0)
        assertEquals("it looks to the right", 0f, before.pose.tailTurn, 0f)
        motion.stir(now)
        motion.lookTo(0f)
        val turning = List(90) { frame() }
        assertTrue("the head first, the tail last", turning.all { it.pose.headTurn >= it.pose.bodyTurn && it.pose.bodyTurn >= it.pose.tailTurn })
        assertTrue("it is seen from the front on the way", turning.any { it.pose.bodyTurn in 0.4f..0.6f })
        val half = turning.first { it.pose.bodyTurn > 0.4f }
        assertTrue("and does not walk before it has turned", before.x - half.x < 1f)
        val steps = turning.zipWithNext { a, b -> b.pose.bodyTurn - a.pose.bodyTurn }
        assertTrue("without a jump", steps.all { it < 0.12f })
        assertEquals("then it looks to the left", 1f, turning.last().pose.tailTurn, 0.01f)
        assertTrue("and has gone there", turning.last().x < before.x - 20f)
    }

    @Test
    fun itFallsAsleepSlowly() {
        val motion = PetMotion(fish)
        motion.startAt(2)
        motion.stir(0)
        motion.step(33, 0.033f, 147f)
        motion.step(66, 0.4f, 147f)
        assertEquals(0f, motion.shot(66, 147f, false, 0).pose.asleep, 0f)
        motion.step(9_000, 0.4f, 147f)
        assertEquals(0.52f, motion.shot(9_000, 147f, false, 0).pose.asleep, 0.01f)
        motion.step(9_400, 0.4f, 147f)
        assertEquals(1f, motion.shot(9_400, 147f, false, 0).pose.asleep, 0f)
    }

    @Test
    fun aLookIsForAPetThatIsBigEnough() {
        likeABuyer()
        val dressed = PlainPet("cat", looks = List(3) { R.string.pet_looks })
        Pets.forTests = listOf(dressed)
        val keeper = PetKeeper(getApplication())
        keeper.dress(dressed, 2)
        assertEquals("not enough typed yet", 0, keeper.look(dressed))
        keeper.feed(dressed, 25_000)
        assertEquals(2, keeper.look(dressed))
        assertEquals("a pet without looks wears none", 0, keeper.look(fish))
        val motion = PetMotion(dressed)
        motion.startAt(1)
        assertEquals(0, motion.shot(0, 147f, false, 0, 2).pose.look)
        motion.startAt(2)
        assertEquals(2, motion.shot(0, 147f, false, 0, 2).pose.look)
    }

    @Test
    fun aRarePetComesWhenEnoughWasTypedForAll() {
        likeABuyer()
        val rare = PlainPet("rare", comesAt = 100)
        Pets.forTests = listOf(fish, bird, rare)
        val keeper = PetKeeper(getApplication())
        assertTrue(keeper.hasCome(fish))
        keeper.feed(fish, 60)
        assertFalse(keeper.hasCome(rare))
        keeper.feed(bird, 40)
        assertTrue(keeper.hasCome(rare))
        assertEquals(100, keeper.total())
    }

    @Test
    fun growingShowsTheOldStageFirst() {
        val motion = PetMotion(fish)
        motion.startAt(1)
        motion.bite(1_000, 2)
        assertEquals(1, motion.shot(1_100, 147f, false, 0).stage)
        assertEquals(2, motion.shot(1_000 + PetMotion.GROW_MS - 50, 147f, false, 0).stage)
        val done = motion.shot(1_000 + PetMotion.GROW_MS, 147f, false, 0)
        assertEquals(0f, done.white, 0f)
        assertEquals(1f, done.sparks, 0f)
        assertEquals(1f, done.swell, 0f)
    }

    @Test
    fun withoutAnimationsItStandsStill() {
        val motion = PetMotion(bird)
        motion.moves = false
        motion.startAt(1)
        motion.stir(0)
        motion.lookTo(0.9f)
        motion.step(33, 0.033f, 147f)
        val first = motion.shot(33, 147f, false, 0)
        motion.bite(40, 2)
        motion.step(66, 0.033f, 147f)
        val second = motion.shot(66, 147f, false, 0)
        assertEquals(0f, second.pose.seconds, 0f)
        assertEquals(0f, second.white, 0f)
        assertEquals(first.y, second.y, 0f)
        assertEquals("it has grown all the same", 2, second.stage)
    }
}

/** The project has no pet of its own, so a plain one stands in for them: a red box in front of a blue one. */
internal class PlainPet(
    override val id: String,
    override val swims: Boolean = true,
    override val looks: List<Int> = emptyList(),
    override val comesAt: Int = 0,
) : KeyboardPet {
    override val title = R.string.pet_home
    override val stages = List(PetGrowth.STAGES) { R.string.pet_none }
    override val coats = List(PetGrowth.COATS) { R.string.pet_coats }
    override val halfWidths = floatArrayOf(8f, 10f, 14f, 20f, 30f)
    override val heights = floatArrayOf(8f, 12f, 18f, 26f, 34f)
    override val accent = 0xFF204080.toInt()
    val shown = ArrayList<Pair<Int, PetPose>>()

    override fun painter() = object : PetPainter() {
        private val paint = android.graphics.Paint()
        override fun draw(canvas: android.graphics.Canvas, stage: Int, pose: PetPose) {
            shown += stage to pose
            paint.color = PET
            canvas.drawRect(-halfWidths[stage], -heights[stage], halfWidths[stage], 0f, paint)
        }

        override fun drawHome(canvas: android.graphics.Canvas, width: Float, height: Float, pose: PetPose) {
            paint.color = HOME
            canvas.drawRect(0f, 0f, width, height, paint)
        }
    }

    companion object {
        const val PET = 0xFFE02020.toInt()
        const val HOME = 0xFF2040E0.toInt()
    }
}

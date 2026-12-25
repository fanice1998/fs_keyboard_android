package com.fskeyboard.ime.ui

import com.fskeyboard.ime.settings.ThemeEditorRules
import com.fskeyboard.ime.settings.ThemeEdits
import com.fskeyboard.ime.settings.ThemeItem
import com.fskeyboard.ime.settings.ThemeSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class KeyParticlesTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())
    private val flying = KeyAnimation.values().filter { ParticleMotion.count(it) > 0 }

    @Test
    fun everyAnimationIsStoredUnderItsOwnName() {
        assertEquals(8, flying.size)
        assertEquals(KeyAnimation.values().size, KeyAnimation.values().map { it.stored() }.toSet().size)
        for (kind in KeyAnimation.values()) {
            assertEquals(kind, KeyAnimation.of(kind.stored()))
            val spec = ThemeEdits.animation(paper, kind)
            assertEquals(spec, ThemeSpec.decode(spec.encode()))
        }
        for (kind in flying) {
            assertTrue(KeyEffects.overlay(kind))
            assertTrue(kind.durationMs in 500..1200)
        }
    }

    @Test
    fun piecesStayInReachAndEndUnseen() {
        val piece = Particle()
        for (kind in flying) {
            // As much work for a frame as the snow, with room for the plain lines of the fireworks.
            assertTrue("$kind", ParticleMotion.count(kind) <= 20)
            var seen = 0
            for (i in 0 until ParticleMotion.count(kind)) {
                for (step in 0..100) {
                    if (!ParticleMotion.place(kind, i, step / 100f, piece)) continue
                    seen++
                    assertTrue("$kind $i at $step", piece.alpha in 0f..1f)
                    val wide = if (piece.form == ParticleForm.RING) piece.width else 0f
                    assertTrue("$kind $i at $step", abs(piece.x) + wide <= KeyEffects.REACH && abs(piece.y) <= KeyEffects.REACH)
                }
                assertFalse("$kind $i at the end", ParticleMotion.place(kind, i, 1f, piece) && piece.alpha > 0.01f)
            }
            assertTrue("$kind", seen > 0)
            // Something is there right after the press.
            assertTrue("$kind", (0 until ParticleMotion.count(kind)).any { ParticleMotion.place(kind, it, 0.06f, piece) })
        }
        assertFalse(ParticleMotion.place(KeyAnimation.SNOW, 0, 0.5f, piece))
    }

    @Test
    fun fastTypingKeepsThreeGroupsAndFadesTheRest() {
        val groups = EffectGroups()
        for (i in 0 until 4) groups.add(i.toFloat(), 0f, 1f, 1f, 1000L + i * 100, 900, EffectGroups.LEAVE_MS)
        assertEquals(4, groups.count)
        assertEquals(0f, groups.left(0), 0f)
        assertEquals(1f, groups.strength(0, 1300L), 0.001f)
        assertEquals(0.5f, groups.strength(0, 1370L), 0.001f)
        assertEquals(1f, groups.strength(1, 1370L), 0.001f)
        groups.dropFinished(1440L, 900)
        assertEquals(3, groups.count)
        assertEquals(1f, groups.left(0), 0f)
        // However fast the presses come, the work for a frame has an upper end.
        for (i in 0 until 50) groups.add(i.toFloat(), 0f, 1f, 1f, 1500L + i, 900, EffectGroups.LEAVE_MS)
        assertEquals(EffectGroups.SLOTS, groups.count)
        assertEquals(49f, groups.left(groups.count - 1), 0f)
        groups.dropFinished(9000L, 900)
        assertEquals(0, groups.count)
    }

    @Test
    fun snowMakesRoomAtOnce() {
        val groups = EffectGroups()
        for (i in 0 until 6) groups.add(i.toFloat(), 0f, 1f, 1f, 100L + i, 800, 0)
        assertEquals(3, groups.count)
        assertEquals(listOf(3f, 4f, 5f), (0 until 3).map { groups.left(it) })
        groups.add(9f, 0f, 1f, 1f, 5000L, 800, 0)
        assertEquals(1, groups.count)
        groups.clear()
        assertEquals(0, groups.count)
    }

    @Test
    fun petalsBringPinkUntilTheUserPicksAColor() {
        val petals = ThemeEdits.animation(paper, KeyAnimation.PETAL)
        for (side in listOf(petals.light, petals.dark)) {
            assertNotEquals(side.defaultEffect, side.effectColor)
            assertTrue(contrastRatio(side.effectColor, side.key) >= VisibleInk.MIN_CONTRAST)
        }
        // Leaving them leaves nothing behind.
        assertEquals(ThemeEdits.animation(paper, KeyAnimation.SNOW), ThemeEdits.animation(petals, KeyAnimation.SNOW))
        assertEquals(paper, ThemeEdits.animation(ThemeEdits.animation(petals, KeyAnimation.LEAF), KeyAnimation.NONE))
        // A picked color stays, also the one of the theme.
        val teal = ThemeEdits.effectColor(petals, false, 0xFF0F766E.toInt())
        assertEquals(0xFF0F766E.toInt(), ThemeEdits.animation(teal, KeyAnimation.LEAF).light.effectColor)
        val own = ThemeEdits.effectColor(petals, false, petals.light.defaultEffect)
        assertEquals(petals.light.defaultEffect, own.light.effectColor)
        val before = ThemeEdits.effectColor(paper, true, 0xFFFFD54F.toInt())
        assertEquals(0xFFFFD54F.toInt(), ThemeEdits.animation(before, KeyAnimation.PETAL).dark.effectColor)
    }

    @Test
    fun petalsStayClearOnOtherKeys() {
        val petals = ThemeEdits.animation(paper, KeyAnimation.PETAL)
        val pinkKeys = ThemeEdits.withSide(petals, false) { it.copy(key = 0xFFE8799B.toInt()) }
        val side = pinkKeys.light
        assertTrue(contrastRatio(side.effectColor, side.key) >= VisibleInk.MIN_CONTRAST)
    }

    @Test
    fun shadesAreSeenOnTheKeys() {
        for (side in listOf(paper.light, paper.dark)) {
            for (tint in listOf(ParticleTint.SECOND, ParticleTint.THIRD)) {
                val color = ParticleShades.of(side.defaultEffect, side.key, tint)
                assertTrue("$tint", contrastRatio(color, side.key) >= VisibleInk.MIN_CONTRAST)
            }
        }
    }

    @Test
    fun editorOffersColorAndSpeedForEach() {
        for (kind in flying) {
            val items = ThemeEditorRules.items(ThemeSection.FEEL_ANIMATION, ThemeEdits.animation(paper, kind).shape)
            assertTrue("$kind", ThemeItem.EFFECT_COLOR in items && ThemeItem.EFFECT_SPEED in items)
        }
    }
}

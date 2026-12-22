package com.fskeyboard.ime.handwriting

import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PenRouterTest {
    private val keyboard = Box(0f, 1000f, 1080f, 1800f)
    private val router = PenRouter()

    @Test
    fun downInsideKeyboardGoesToKeyboardUntilUp() {
        val down = router.onEvent(ACTION_DOWN, 100f, 1200f, keyboard, false)
        assertEquals(PenRouter.Target.KEYBOARD, down.target)
        assertFalse(down.flushInk)
        assertEquals(PenRouter.Target.KEYBOARD, router.onEvent(ACTION_MOVE, 100f, 500f, keyboard, false).target)
        val up = router.onEvent(ACTION_UP, 100f, 500f, keyboard, false)
        assertEquals(PenRouter.Target.KEYBOARD, up.target)
        assertTrue(up.finish)
    }

    @Test
    fun cancelAlsoFinishes() {
        router.onEvent(ACTION_DOWN, 100f, 1200f, keyboard, false)
        assertTrue(router.onEvent(ACTION_CANCEL, 100f, 1200f, keyboard, false).finish)
    }

    @Test
    fun downOutsideStaysInkEvenWhenMovingOverKeyboard() {
        assertEquals(PenRouter.Target.INK, router.onEvent(ACTION_DOWN, 100f, 500f, keyboard, false).target)
        assertEquals(PenRouter.Target.INK, router.onEvent(ACTION_MOVE, 100f, 1200f, keyboard, false).target)
        val up = router.onEvent(ACTION_UP, 100f, 1200f, keyboard, false)
        assertEquals(PenRouter.Target.INK, up.target)
        assertFalse(up.finish)
    }

    @Test
    fun pendingInkIsFlushedBeforeKeyboardTap() {
        val down = router.onEvent(ACTION_DOWN, 100f, 1200f, keyboard, true)
        assertEquals(PenRouter.Target.KEYBOARD, down.target)
        assertTrue(down.flushInk)
    }

    @Test
    fun nextGestureAfterKeyboardTapIsInkAgain() {
        router.onEvent(ACTION_DOWN, 100f, 1200f, keyboard, false)
        router.onEvent(ACTION_UP, 100f, 1200f, keyboard, false)
        assertEquals(PenRouter.Target.INK, router.onEvent(ACTION_DOWN, 100f, 500f, keyboard, false).target)
    }

    @Test
    fun unknownKeyboardBoundsMeansInk() {
        assertEquals(PenRouter.Target.INK, router.onEvent(ACTION_DOWN, 100f, 1200f, null, false).target)
    }
}

package com.fskeyboard.ime.ui

import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fskeyboard.ime.candidate.CandidatePanelView
import com.fskeyboard.ime.emoji.EmojiKeyboardView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardLayouts
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.voice.VoiceInputView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The letter keys sit under the candidate bar. [KeyStage] must keep their
 * height when the emoji surface, added last by [com.fskeyboard.ime.FsKeyboardService.onCreateInputView],
 * is still [View.GONE].
 */
@RunWith(AndroidJUnit4::class)
class KeyStageHeightTest {
    @Test
    fun letterKeysKeepHeightWhenEmojiSurfaceIsGone() {
        onMain {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val stage = KeyStage(context)
            val keyboard = KeyboardView(context)
            val panel = CandidatePanelView(context).apply { visibility = View.GONE }
            val voice = VoiceInputView(context).apply { visibility = View.GONE }
            val emoji = EmojiKeyboardView(context).apply { visibility = View.GONE }
            val match = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            val wrap = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
            // Same order as FsKeyboardService.onCreateInputView.
            stage.addView(keyboard, wrap)
            stage.addView(panel, match)
            stage.addView(voice, match)
            stage.addView(emoji, match)

            val width = context.resources.displayMetrics.widthPixels.coerceAtLeast(320)
            stage.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )

            val density = context.resources.displayMetrics.density
            val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN).size
            val expected = KeyboardHeight.keyAreaHeightPx(
                rows,
                KeyboardHeight.DEFAULT_ROW_DP,
                density,
            )
            assertTrue(rows > 0)
            assertTrue(expected > 0)
            assertEquals(expected, keyboard.measuredHeight)
            assertEquals(expected, stage.measuredHeight)
            assertTrue(stage.measuredHeight > dp(context, KeyboardHeight.MIN_ROW_DP))
        }
    }

    @Test
    fun invisibleLetterKeysStillSetTheHeight() {
        onMain {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val stage = KeyStage(context)
            val keyboard = KeyboardView(context).apply { visibility = View.INVISIBLE }
            val emoji = EmojiKeyboardView(context).apply { visibility = View.GONE }
            stage.addView(
                keyboard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            stage.addView(
                emoji,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            val width = context.resources.displayMetrics.widthPixels.coerceAtLeast(320)
            stage.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            assertTrue(keyboard.measuredHeight > 0)
            assertEquals(keyboard.measuredHeight, stage.measuredHeight)

            keyboard.visibility = View.GONE
            emoji.visibility = View.VISIBLE
            stage.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            assertTrue(emoji.measuredHeight > 0)
            assertEquals(emoji.measuredHeight, stage.measuredHeight)
        }
    }

    @Test
    fun emptyRowsAndZeroRowHeightDoNotCollapse() {
        onMain {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val keyboard = KeyboardView(context)
            val density = context.resources.displayMetrics.density
            val width = context.resources.displayMetrics.widthPixels.coerceAtLeast(320)
            keyboard.setMode(KeyboardMode.EMOJI)
            keyboard.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val reserved = KeyboardHeight.keyAreaHeightPx(0, keyboard.rowHeightDp, density)
            assertEquals(reserved, keyboard.measuredHeight)
            assertTrue(keyboard.measuredHeight > dp(context, 6))

            keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
            assertFalse(keyboard.isLayoutRequested)
            keyboard.rowHeightDp = KeyboardHeight.DEFAULT_ROW_DP + 4
            assertTrue(keyboard.isLayoutRequested)
            assertEquals(KeyboardHeight.DEFAULT_ROW_DP + 4, keyboard.rowHeightDp)

            keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
            assertFalse(keyboard.isLayoutRequested)
            keyboard.rowHeightDp = 0
            assertEquals(KeyboardHeight.DEFAULT_ROW_DP, keyboard.rowHeightDp)
            assertTrue(keyboard.isLayoutRequested)

            keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
            assertFalse(keyboard.isLayoutRequested)
            keyboard.setMode(KeyboardMode.LATIN)
            assertTrue(keyboard.isLayoutRequested)
        }
    }

    private fun onMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun dp(context: android.content.Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

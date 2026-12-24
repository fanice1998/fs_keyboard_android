package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.R
import com.fskeyboard.ime.emoji.EmojiCatalog
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundPattern
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.CornerKind
import com.fskeyboard.ime.ui.GradientAngle
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeyFonts
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.KeyText
import com.fskeyboard.ime.ui.KeyTextStyle
import com.fskeyboard.ime.ui.LabelAlign
import com.fskeyboard.ime.ui.LabelBacking
import com.fskeyboard.ime.ui.LabelFont
import com.fskeyboard.ime.ui.ThemeShape
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.ZoneMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A theme is for every kind of keyboard. Each option is switched on alone, and each keyboard has to
 * look different for it. What cannot show somewhere is listed here with the reason, so a new option
 * or a new keyboard that nobody thought about fails this test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EveryKeyboardFollowsTheThemeTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    /** Not the stock theme or its colors: what is compared is the option, not the step away from stock. */
    private val base = BuiltinTheme.PAPER.spec().let {
        it.copy(light = it.light.copy(label = 0xFF202040.toInt()), shape = it.shape.copy(keyCornerDp = 10))
    }

    private val keyboards = PreviewPanel.values().toList() - PreviewPanel.CANDIDATES
    private val zhuyin = setOf(PreviewPanel.ZHUYIN)
    private val withSpace = setOf(PreviewPanel.ZHUYIN, PreviewPanel.ENGLISH, PreviewPanel.SYMBOLS, PreviewPanel.SYMBOLS_MORE, PreviewPanel.HANDWRITING, PreviewPanel.EMOJI)
    private val withEnter = withSpace + PreviewPanel.NUMBER

    /** [on] are the keyboards where the option shows. The default is all of them. */
    private class Option(val on: Collection<PreviewPanel>, val change: (ThemeSpec) -> ThemeSpec)

    private fun shape(on: Collection<PreviewPanel> = keyboards, change: (ThemeShape) -> ThemeShape) =
        Option(on) { it.copy(shape = change(it.shape)) }

    /** Fields that another entry already switches on together with their own switch. */
    private val covered = mapOf(
        "keyBorderDp" to "keyBorderStyle", "blur" to "backgroundKind", "dimPercent" to "backgroundKind",
        "gradientAngle" to "backgroundKind", "patternPercent" to "pattern", "patternSizeDp" to "pattern",
        "frameDp" to "frameEnabled", "frameCornerDp" to "frameEnabled", "capDepthDp" to "keyLayout",
    )

    /** Fields this test has no picture for. */
    private val elsewhere = mapOf(
        "animation" to "movement; the panels use the real keys, see everyPanelKeyIsARealKey", "effectSpeedPercent" to "time of the animation",
        "keySound" to "heard; see everyPanelKeyIsARealKey", "keySoundVolume" to "heard; see everyPanelKeyIsARealKey",
        "previewLingerMs" to "time of the floating letter; panel keys float none",
        "dailyImage" to "changes which picture is the background", "bubbleOwn" to "the reading, in its own window",
        "readingPlace" to "the bar, the same view over every keyboard", "idleTools" to "the bar",
        "candidateBarOwn" to "the bar", "candidateStyle" to "the bar", "candidateBarDp" to "the bar",
        "candidateSp" to "the bar", "candidateFirstBig" to "the bar", "candidateCornerDp" to "the bar",
        "candidateThroughPercent" to "the bar",
    )

    private val options: Map<String, Option> = linkedMapOf(
        "backgroundKind" to Option(keyboards) {
            it.copy(
                light = it.light.copy(backgroundEnd = 0xFF205080.toInt()),
                shape = it.shape.copy(backgroundKind = BackgroundKind.GRADIENT, gradientAngle = GradientAngle.values().last()),
            )
        },
        "pattern" to shape { it.copy(pattern = BackgroundPattern.SNOW, patternPercent = 90, patternSizeDp = 24) },
        "windowAlphaPercent" to shape { it.copy(windowAlphaPercent = 40) },
        "frameEnabled" to shape { it.copy(frameEnabled = true, frameDp = 4f, frameCornerDp = 20) },
        "bottomPaddingDp" to shape { it.copy(bottomPaddingDp = 24) },
        // The voice screen is centered and keeps far from both sides already.
        "sidePaddingDp" to shape(keyboards - PreviewPanel.VOICE) { it.copy(sidePaddingDp = 20) },
        "keyThroughPercent" to shape { it.copy(keyThroughPercent = 60) },
        "keyBorderStyle" to shape { it.copy(keyBorderStyle = KeyBorderStyle.FULL, keyBorderDp = 3f) },
        "keyCornerDp" to shape { it.copy(keyCornerDp = 0) },
        "keyLayout" to shape { it.copy(keyLayout = KeyLayout.CAP, capDepthDp = 6) },
        "cornerKind" to shape { it.copy(cornerKind = CornerKind.CUT) },
        "keyGapXDp" to shape { it.copy(keyGapXDp = 12) },
        "keyGapYDp" to shape { it.copy(keyGapYDp = 12) },
        "keyShadowPercent" to shape { it.copy(keyShadowPercent = 100) },
        "keyGlossPercent" to shape { it.copy(keyGlossPercent = 80) },
        "labelFont" to shape { it.copy(labelFont = LabelFont.KAI) },
        "labelWeight" to shape { it.copy(labelFont = LabelFont.SERIF, labelWeight = 700) },
        "labelBacking" to Option(keyboards) {
            it.copy(light = it.light.copy(key = 0xFF3060A0.toInt(), keyAction = 0xFF3060A0.toInt()), shape = it.shape.copy(labelBacking = LabelBacking.OUTLINE))
        },
        "labelSp" to shape { it.copy(labelSp = 14) },
        "labelAlign" to shape { it.copy(labelAlign = LabelAlign.TOP_LEFT) },
        "iconDp" to shape { it.copy(iconDp = 30) },
        // Only keys that are there can carry their own look.
        "tonePill" to shape(zhuyin) { it.copy(tonePill = true) },
        "toneSp" to shape(zhuyin) { it.copy(toneSp = 34) },
        "toneOwn" to Option(zhuyin) { it.copy(light = it.light.copy(toneKey = RED), shape = it.shape.copy(toneOwn = true)) },
        "zoneMode" to shape(zhuyin) { it.copy(zoneMode = ZoneMode.KEY) },
        "cornerHint" to shape(zhuyin) { it.copy(cornerHint = CornerHint.QWERTY) },
        "spaceText" to shape(withSpace) { it.copy(spaceText = "飛雪") },
        "spaceOwn" to Option(withSpace) { it.copy(light = it.light.copy(spaceKey = RED), shape = it.shape.copy(spaceOwn = true)) },
        "enterOwn" to Option(withEnter) { it.copy(light = it.light.copy(enterKey = RED), shape = it.shape.copy(enterOwn = true)) },
        "actionLabelOwn" to Option(keyboards) { it.copy(light = it.light.copy(actionLabel = RED), shape = it.shape.copy(actionLabelOwn = true)) },
        "color key" to Option(keyboards) { it.copy(light = it.light.copy(key = RED)) },
        "color keyAction" to Option(keyboards) { it.copy(light = it.light.copy(keyAction = RED)) },
        "color label" to Option(keyboards) { it.copy(light = it.light.copy(label = RED)) },
        "color background" to Option(keyboards) { it.copy(light = it.light.copy(background = RED)) },
    )

    private fun preview(spec: ThemeSpec, panel: PreviewPanel, landscape: Boolean = false): ThemePreview {
        val width = if (landscape) 1560 else 720
        val preview = ThemePreview(activity)
        preview.setActive(false)
        preview.virtualWidthPx = width
        preview.bind(spec, false, landscape, panel, false, activity.filesDir)
        lay(preview, width)
        return preview
    }

    private fun lay(view: View, width: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun picture(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private fun keyboard(spec: ThemeSpec, panel: PreviewPanel): Bitmap = picture(preview(spec, panel))

    @Test
    fun everyKeyboardHasAPreview() {
        assertEquals(KeyboardMode.values().toSet(), PreviewPanel.values().mapNotNull { it.mode }.toSet())
    }

    @Test
    fun everyOptionIsLookedAt() {
        val fields = ThemeShape::class.java.declaredFields
            .filterNot { it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .map { it.name }
        val known = options.keys + covered.keys + elsewhere.keys
        assertEquals("options nobody checks on every keyboard", emptyList<String>(), fields - known)
    }

    @Test
    fun everyOptionShowsOnEveryKeyboard() {
        val plain = keyboards.associateWith { keyboard(base, it) }
        val wrong = ArrayList<String>()
        for ((name, option) in options) {
            val spec = option.change(base)
            // The outline only shows where the label is hard to read, so it is compared with that color alone.
            val before = if (name == "labelBacking") spec.copy(shape = base.shape) else null
            for (panel in keyboards) {
                val was = if (before == null) plain.getValue(panel) else keyboard(before, panel)
                val shows = !keyboard(spec, panel).sameAs(was)
                if (shows != (panel in option.on)) wrong += "$name on $panel: ${if (shows) "shows" else "missing"}"
            }
        }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }

    private fun placedKeys(view: View): KeyboardView? {
        if (view is KeyboardView && view.placed != null) return view.takeIf { it.visibility == View.VISIBLE }
        if (view is ViewGroup) for (i in 0 until view.childCount) placedKeys(view.getChildAt(i))?.let { return it }
        return null
    }

    /** The keys of the emoji and voice panels are drawn, pressed and heard by the keyboard's own view. */
    @Test
    fun everyPanelKeyIsARealKey() {
        for (panel in listOf(PreviewPanel.EMOJI, PreviewPanel.VOICE)) {
            val keys = checkNotNull(placedKeys(preview(base, panel))) { "$panel" }
            assertTrue("$panel", keys.placed.orEmpty().isNotEmpty())
            for (key in keys.placed.orEmpty()) assertTrue("$panel ${key.spec.label}", keys.hasKeyAt(key.cell.centerX(), key.cell.centerY()))
            // Beside the keys a finger belongs to the panel.
            assertFalse(touch(keys, 1f, 1f))
            val first = keys.placed.orEmpty().first().cell
            assertTrue(touch(keys, first.centerX(), first.centerY()))
            // The voice screen keeps its old buttons while nothing of the theme was changed.
            assertEquals("$panel", panel == PreviewPanel.EMOJI, placedKeys(preview(BuiltinTheme.PAPER.spec(), panel)) != null)
        }
    }

    private fun touch(view: View, x: Float, y: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        return view.onTouchEvent(event).also { event.recycle() }
    }

    /** Under the emoji are the keys everyone needs there, and Enter is where the zhuyin keyboard has it. */
    @Test
    fun theEmojiRowHasTheKeysOfALetterKeyboard() {
        val keys = checkNotNull(placedKeys(preview(base, PreviewPanel.EMOJI)))
        val row = keys.placed.orEmpty()
        assertEquals(
            listOf(KeyAction.SetMode(KeyboardMode.ZHUYIN), KeyAction.Space, KeyAction.Backspace, KeyAction.Enter),
            row.map { it.spec.action },
        )
        for (index in 1 until row.size) assertEquals(row[index - 1].cell.right, row[index].cell.left, 0.5f)
        fun letters(view: View): KeyboardView? = when (view) {
            is KeyboardView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { letters(view.getChildAt(it)) }
            else -> null
        }
        assertEquals(checkNotNull(letters(preview(base, PreviewPanel.ZHUYIN))).height, keys.height)
        assertEquals(keys.height.toFloat(), row.last().cell.bottom, 1f)
        assertEquals(keys.height / 5f, row.last().cell.height(), 1f)
    }

    @Test
    fun theKeyFontsHaveTheWordsOfThePanels() {
        val words = listOf(R.string.voice_cancel, R.string.voice_done, R.string.voice_keyboard, R.string.handwriting_hint)
            .map { activity.getString(it) } + EmojiCatalog.HISTORY_LABEL + EmojiCatalog.load(activity).map { it.label } + listOf("空格", "注音", "清除", "123", "#+=", "ABC")
        for (font in LabelFont.values()) {
            val style = KeyTextStyle(font = font)
            if (font != LabelFont.SANS) assertSame(KeyFonts.system(400), KeyFonts.forText(activity, style, "空龘"))
            for (word in words) assertSame("$font $word", KeyFonts.of(activity, KeyText.pick(font, 400)), KeyFonts.forText(activity, style, word))
        }
    }

    @Test
    fun aPressedPanelKeyAnswers() {
        for (panel in listOf(PreviewPanel.EMOJI, PreviewPanel.VOICE)) {
            val view = preview(base, panel)
            val still = picture(view)
            val keys = checkNotNull(placedKeys(view))
            val first = keys.placed.orEmpty().first().cell
            touch(keys, first.centerX(), first.centerY())
            assertFalse("$panel", picture(view).sameAs(still))
        }
    }

    private companion object {
        const val RED = 0xFFC02020.toInt()
    }
}

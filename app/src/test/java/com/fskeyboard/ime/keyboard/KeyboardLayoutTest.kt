package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutTest {
    @Test
    fun latinHasTheAlphabetAndZhuyinDoesNotSendLetters() {
        val alphabet = ('a'..'z').toSet()
        assertEquals(alphabet, KeyboardLayouts.letterKeys(KeyboardMode.LATIN))
        assertTrue(KeyboardLayouts.letterKeys(KeyboardMode.ZHUYIN).isEmpty())
    }

    @Test
    fun latinShiftUppercasesLettersAndReturnsToZhuyin() {
        val specs = KeyboardLayouts.rows(KeyboardMode.LATIN, shifted = true)
            .flatMap { it.keys }
        assertTrue(specs.map { it.label }.contains("Q"))
        assertTrue(specs.map { it.label }.contains("⇧"))
        val locked = KeyboardLayouts.rows(KeyboardMode.LATIN, capsLock = true).flatMap { it.keys }
        assertTrue(locked.map { it.label }.contains("Q"))
        assertTrue(locked.map { it.label }.contains("⇪"))
        assertTrue(locked.first { it.action == KeyAction.Shift }.highlighted)
        val search = KeyboardLayouts.rows(
            KeyboardMode.LATIN,
            enter = EnterChoice(actionId = 3, runs = true),
        ).flatMap { it.keys }.first { it.action == KeyAction.Enter }
        assertEquals("", search.label)
        assertEquals(KeyIcon.RETURN, search.icon)
        val check = KeyboardLayouts.rows(
            KeyboardMode.LATIN,
            enter = EnterChoice(actionId = 3, runs = true, confirming = true),
        ).flatMap { it.keys }.first { it.action == KeyAction.Enter }
        assertEquals("", check.label)
        assertEquals(KeyIcon.CHECK, check.icon)
        assertTrue(specs.any { it.icon == KeyIcon.GLOBE && it.action == KeyAction.NextKeyboard })
    }

    @Test
    fun latinTopNumberRowAddsDedicatedNumberRowWhenEnabled() {
        val enabled = KeyboardLayouts.rows(KeyboardMode.LATIN, latinTopNumberRow = true)
        assertEquals(5, enabled.size)
        val numberRow = enabled[0].keys
        assertEquals("1234567890", numberRow.joinToString("") { it.label })
        for (i in 0..9) {
            assertEquals(KeyAction.Character("1234567890"[i]), numberRow[i].action)
        }
        val topLetterRow = enabled[1].keys
        assertEquals("qwertyuiop", topLetterRow.joinToString("") { it.label })
        assertTrue(topLetterRow.all { it.secondary == null })

        val disabled = KeyboardLayouts.rows(KeyboardMode.LATIN, latinTopNumberRow = false)
        assertEquals(4, disabled.size)
        val disabledTopRow = disabled[0].keys
        assertEquals("qwertyuiop", disabledTopRow.joinToString("") { it.label })
        assertTrue(disabledTopRow.all { it.secondary == null })
    }

    @Test
    fun zhuyinUsesTheStandardPositions() {
        val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN)
        val letterRows = rows.take(4).map { row ->
            row.keys.filter { it.action is KeyAction.Bopomofo }
        }
        assertEquals(
            ZhuyinLayout.rows.map { row -> row.map { it.label to it.key } },
            letterRows.map { row ->
                row.map { spec ->
                    val action = spec.action as KeyAction.Bopomofo
                    action.label to action.key
                }
            },
        )
        val toneLabels = rows.flatMap { it.keys }
            .filter { it.role == KeyRole.TONE }
            .map { it.label }
            .toSet()
        assertEquals(setOf("ˇ", "ˋ", "ˊ", "˙"), toneLabels)
        val actions = rows.flatMap { it.keys }.map { it.action }
        assertTrue(actions.contains(KeyAction.Bopomofo("ㄝ", ',')))
        assertTrue(actions.contains(KeyAction.Bopomofo("ㄡ", '.')))
        assertTrue(actions.contains(KeyAction.Bopomofo("ㄥ", '/')))
        assertFalse(actions.contains(KeyAction.Punctuation("，")))
        assertFalse(actions.contains(KeyAction.Punctuation("。")))
        assertFalse(actions.contains(KeyAction.Character(',')))
        assertFalse(actions.contains(KeyAction.Character('.')))
        assertTrue(actions.contains(KeyAction.NextKeyboard))
        assertTrue(actions.contains(KeyAction.SetMode(KeyboardMode.SYMBOLS)))
        assertTrue(actions.contains(KeyAction.Space))
        assertTrue(actions.contains(KeyAction.Backspace))
        assertTrue(actions.contains(KeyAction.Enter))
        val specs = rows.flatMap { it.keys }
        assertEquals("space", specs.first { it.action == KeyAction.Space }.label)
        assertEquals(KeyIcon.DELETE, specs.first { it.action == KeyAction.Backspace }.icon)
        assertEquals(KeyIcon.RETURN, specs.first { it.action == KeyAction.Enter }.icon)
        assertEquals(KeyIcon.SYMBOLS, specs.first { it.action == KeyAction.SetMode(KeyboardMode.SYMBOLS) }.icon)
        val globe = specs.first { it.icon == KeyIcon.GLOBE }
        assertEquals(KeyAction.NextKeyboard, globe.action)
        assertEquals(KeyAction.KeyboardList, globe.secondary)
        assertEquals(1f / 3f, rows[1].leading, 0.0001f)
        assertEquals(2f / 3f, rows[1].trailing, 0.0001f)
        assertEquals(2f / 3f, rows[2].leading, 0.0001f)
        assertEquals(1f / 3f, rows[2].trailing, 0.0001f)
        assertEquals(0f, rows[0].leading, 0f)
        assertEquals(0f, rows[3].leading, 0f)
        assertEquals(0f, rows[3].trailing, 0f)
        assertTrue(rows[3].keys.last().action == KeyAction.Backspace)
    }

    @Test
    fun zhuyinComputerLayoutIsTenColumnsAndLeavesLatinAlone() {
        val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = true)
        assertEquals(5, rows.size)
        assertEquals(
            listOf(
                "ㄅㄉˇˋㄓˊ˙ㄚㄞㄢ",
                "ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ",
                "ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ",
                "ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ",
            ),
            rows.take(4).map { row -> row.keys.joinToString("") { it.label } },
        )
        for (row in rows) {
            val width = row.leading + row.trailing + row.keys.sumOf { it.weight.toDouble() }.toFloat()
            assertEquals(10f, width, 0.001f)
            assertEquals(0f, row.leading, 0f)
            assertEquals(0f, row.trailing, 0f)
        }
        val phonetic = rows.take(4).flatMap { it.keys }
        assertTrue(phonetic.none { it.action == KeyAction.Backspace })
        assertTrue(phonetic.all { it.secondary == null && it.holdKey == null && it.swipes.isEmpty() })
        val bottom = rows.last().keys
        assertEquals(listOf("?123", ",", "", "emoji", "space", "ㄦ", "", ""), bottom.map { it.label })
        assertEquals(KeyAction.SetMode(KeyboardMode.SYMBOLS), bottom[0].action)
        assertEquals(null, bottom[0].icon)
        assertEquals(KeyAction.Punctuation(","), bottom[1].action)
        assertEquals(null, bottom[1].secondary)
        assertEquals(KeyIcon.GLOBE, bottom[2].icon)
        assertEquals(KeyAction.NextKeyboard, bottom[2].action)
        assertEquals(KeyAction.KeyboardList, bottom[2].secondary)
        assertTrue(bottom[2].swipes.isEmpty())
        assertEquals(KeyAction.SetMode(KeyboardMode.EMOJI), bottom[3].action)
        assertEquals(KeyAction.Space, bottom[4].action)
        assertEquals(KeyAction.Bopomofo("ㄦ", '-'), bottom[5].action)
        assertEquals(KeyIcon.DELETE, bottom[6].icon)
        assertEquals(KeyAction.Backspace, bottom[6].action)
        assertEquals(KeyIcon.RETURN, bottom[7].icon)
        val bopomofo = rows.flatMap { it.keys }.mapNotNull { it.action as? KeyAction.Bopomofo }
        assertEquals(ZhuyinLayout.keys.size, bopomofo.size)
        assertEquals(
            ZhuyinLayout.keys.map { it.label to it.key }.toSet(),
            bopomofo.map { it.label to it.key }.toSet(),
        )
        assertFalse(rows.flatMap { it.keys }.any { it.action is KeyAction.Character })
        assertEquals(
            KeyboardLayouts.rows(KeyboardMode.LATIN),
            KeyboardLayouts.rows(KeyboardMode.LATIN, zhuyinComputerLayout = true),
        )
        assertEquals(
            KeyboardLayouts.rows(KeyboardMode.ZHUYIN),
            KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = false),
        )
    }

    @Test
    fun landscapeSplitsTheLetterKeyboardsAndKeepsTheNumberPadWhole() {
        val zhuyin = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true)
        assertEquals(5, zhuyin.size)
        assertEquals(6, zhuyin[0].splitAt)
        assertEquals(0f, zhuyin[0].splitX.first(), 0.0001f)
        assertEquals(1f, zhuyin[0].splitX[6], 0.0001f)
        assertEquals(1f, zhuyin[0].splitW.first(), 0.0001f)
        assertEquals("ㄅㄉˇˋㄓˊ", zhuyin[0].keys.take(6).joinToString("") { it.label })
        assertEquals("˙ㄚㄞㄢㄦ", zhuyin[0].keys.drop(6).joinToString("") { it.label })
        assertEquals("ㄆㄊㄍㄐㄔ", zhuyin[1].keys.take(5).joinToString("") { it.label })
        assertEquals("ㄗㄧㄛㄟㄣ", zhuyin[1].keys.drop(5).joinToString("") { it.label })
        assertEquals(0.25f, zhuyin[1].splitX.first(), 0.0001f)
        assertEquals(0.75f, zhuyin[1].splitX[5], 0.0001f)
        assertEquals(0.5f, zhuyin[2].splitX.first(), 0.0001f)
        assertEquals(0.5f, zhuyin[2].splitX[5], 0.0001f)
        assertEquals(KeyAction.SetMode(KeyboardMode.SYMBOLS), zhuyin[3].keys.last().action)
        assertEquals(KeyIcon.SYMBOLS, zhuyin[3].keys.last().icon)
        val bottom = zhuyin.last()
        assertEquals(KeyIcon.SYMBOLS, bottom.keys.first().icon)
        assertEquals(KeyAction.NextKeyboard, bottom.keys[1].action)
        assertEquals(KeyAction.KeyboardList, bottom.keys[1].secondary)
        assertEquals(2, bottom.keys.count { it.action == KeyAction.Space })
        val right = bottom.keys.drop(bottom.splitAt)
        assertEquals(KeyAction.Space, right[0].action)
        assertEquals(KeyAction.Backspace, right[1].action)
        assertEquals(KeyAction.Enter, right.last().action)
        val bopomofo = zhuyin.flatMap { it.keys }.mapNotNull { it.action as? KeyAction.Bopomofo }
        assertEquals(
            ZhuyinLayout.keys.map { it.label to it.key }.toSet(),
            bopomofo.map { it.label to it.key }.toSet(),
        )
        assertTrue(KeyboardLayouts.rows(KeyboardMode.ZHUYIN).all { it.splitGap == 0f })

        val computer = KeyboardLayouts.rows(
            KeyboardMode.ZHUYIN,
            zhuyinComputerLayout = true,
            split = true,
        )
        assertEquals("ㄅㄉˇˋㄓ", computer[0].keys.take(5).joinToString("") { it.label })
        assertEquals("ˊ˙ㄚㄞㄢ", computer[0].keys.drop(5).joinToString("") { it.label })
        val computerRight = computer.last().keys.drop(computer.last().splitAt)
        assertEquals(KeyAction.Bopomofo("ㄦ", '-'), computerRight[1].action)
        assertEquals(KeyAction.Punctuation(","), computer.last().keys[1].action)

        val latin = KeyboardLayouts.rows(KeyboardMode.LATIN, split = true)
        assertEquals("qwert", latin[1].keys.take(5).joinToString("") { it.label })
        assertEquals("yuiop", latin[1].keys.drop(5).joinToString("") { it.label })
        assertEquals("asdfg", latin[2].keys.take(5).joinToString("") { it.label })
        assertEquals("hjkl", latin[2].keys.drop(5).joinToString("") { it.label })
        assertEquals(2, latin.last().keys.count { it.action == KeyAction.Space })
        val letters = latin.flatMap { it.keys }
            .mapNotNull { (it.action as? KeyAction.Character)?.value?.lowercaseChar() }
            .filter { it in 'a'..'z' }
            .toSet()
        assertEquals(('a'..'z').toSet(), letters)
        assertEquals(
            KeyboardLayouts.rows(KeyboardMode.LATIN),
            KeyboardLayouts.rows(KeyboardMode.LATIN, split = false),
        )

        val symbols = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.ZHUYIN, split = true)
        assertEquals("12345", symbols[0].keys.take(5).joinToString("") { it.label })
        assertEquals("67890", symbols[0].keys.drop(5).joinToString("") { it.label })
        assertEquals(0f, symbols[0].splitX.first(), 0.0001f)
        assertEquals(0f, symbols[0].splitX[5], 0.0001f)
        assertEquals(
            KeyboardLayouts.rows(KeyboardMode.NUMBER),
            KeyboardLayouts.rows(KeyboardMode.NUMBER, split = true),
        )
        assertTrue(KeyboardLayouts.rows(KeyboardMode.ZHUYIN).all { it.splitX.isEmpty() })
        assertTrue(KeyboardLayouts.rows(KeyboardMode.LATIN).all { it.splitX.isEmpty() })
        assertSplitStaysInsideTheTemplate(
            zhuyin,
            computer,
            latin,
            KeyboardLayouts.rows(KeyboardMode.LATIN, split = true, computerKeys = true),
            symbols,
            KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.LATIN, split = true),
        )
    }

    private fun assertSplitStaysInsideTheTemplate(vararg layouts: List<KeyRow>) {
        for (width in listOf(640f, 795f, 1200f)) {
            val m = SplitLayout.metrics(width, 384f, 5, 1f)
            for (rows in layouts) {
                for (row in rows) {
                    assertEquals(row.keys.size, row.splitX.size)
                    assertEquals(row.keys.size, row.splitW.size)
                    assertTrue(row.splitAt in 1 until row.keys.size)
                    for (index in 1 until row.keys.size) {
                        if (index == row.splitAt) continue
                        assertEquals(
                            SplitLayout.right(row, index - 1, m),
                            SplitLayout.left(row, index, m),
                            0.01f,
                        )
                    }
                    val leftEnd = SplitLayout.right(row, row.splitAt - 1, m)
                    assertTrue(leftEnd < SplitLayout.left(row, row.splitAt, m))
                    for (index in row.keys.indices) {
                        assertTrue(SplitLayout.left(row, index, m) >= m.edge - 0.01f)
                        assertTrue(SplitLayout.right(row, index, m) <= width - m.edge + 0.01f)
                    }
                }
            }
        }
    }

    @Test
    fun everyLandscapeRowFillsItsGroupsToTheEdge() {
        val symbolPages = listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE).flatMap { mode ->
            listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN).map { base ->
                KeyboardLayouts.rows(mode, base = base, split = true)
            }
        }
        for (row in symbolPages.flatten()) {
            val leftCells = (0 until row.splitAt).sumOf { row.splitW[it].toDouble() }
            val rightCells = (row.splitAt until row.keys.size).sumOf { row.splitW[it].toDouble() }
            assertEquals(5.0, leftCells, 0.0001)
            assertEquals(5.0, rightCells, 0.0001)
        }
        val bottom = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.LATIN, split = true).last()
        assertEquals(listOf(1f, 1f, 3f, 1.5f, 2f, 1.5f), bottom.splitW)
        for (row in symbolPages.map { it[2] }) {
            assertEquals(3, row.keys.size - row.splitAt)
            for (index in row.splitAt until row.keys.size) {
                assertEquals(5f / 3f, row.splitW[index], 0.0001f)
            }
        }
    }

    private fun deleteAndEnter(rows: List<KeyRow>, deleteCells: Float) {
        val last = rows.last()
        assertEquals(KeyAction.Backspace, last.keys[last.keys.size - 2].action)
        assertEquals(KeyAction.Enter, last.keys.last().action)
        assertEquals(deleteCells, last.splitW[last.keys.size - 2], 0.0001f)
        assertEquals(1, rows.sumOf { row -> row.keys.count { it.action == KeyAction.Backspace } })
    }

    @Test
    fun deleteIsBiggerAndSitsOnTheBottomRowBesideEnter() {
        deleteAndEnter(KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true), 2f)
        deleteAndEnter(KeyboardLayouts.rows(KeyboardMode.LATIN, split = true), 2f)
        deleteAndEnter(
            KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = true, split = true),
            1.5f,
        )
        for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) {
            for (base in listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN)) {
                deleteAndEnter(KeyboardLayouts.rows(mode, base = base, split = true), 2f)
            }
        }
    }

    @Test
    fun latinFourthRowEndsWithThePeriodAndKeepsItsSwipes() {
        val plain = KeyboardLayouts.rows(KeyboardMode.LATIN, split = true)
        val period = plain[plain.size - 2].keys.last()
        assertEquals(KeyAction.Character('.'), period.action)
        assertEquals(".", period.label)
        assertTrue(period.extraSwipes.isNotEmpty())
        val computer = KeyboardLayouts.rows(KeyboardMode.LATIN, split = true, computerKeys = true)
        val key = computer[computer.size - 2].keys.last()
        assertEquals(KeyAction.Character('.'), key.action)
        assertEquals(ComputerKeyMap.DEFAULT.swipes('.'), key.swipes)
        val delete = computer.last().keys[computer.last().keys.size - 2]
        assertEquals(KeyAction.Backspace, delete.action)
    }

    @Test
    fun symbolsFromZhuyinUseChinesePunctuationAndReturnToZhuyin() {
        val specs = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.ZHUYIN)
            .flatMap { it.keys }
        val actions = specs.map { it.action }
        assertTrue(actions.contains(KeyAction.Character('，')))
        assertTrue(actions.contains(KeyAction.Character('。')))
        assertTrue(actions.contains(KeyAction.Character('「')))
        assertTrue(actions.contains(KeyAction.SetMode(KeyboardMode.SYMBOLS_MORE)))
        assertEquals("注音", specs.first { it.action == KeyAction.SetMode(KeyboardMode.ZHUYIN) }.label)
        assertEquals(KeyIcon.RETURN, specs.first { it.action == KeyAction.Enter }.icon)

        val rows = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.ZHUYIN)
        assertEquals("-/：；（）$@「」", rows[1].keys.joinToString("") { it.label })
        assertEquals(listOf("#+=", "。", "，", "、", "？", "！", ".", ""), rows[2].keys.map { it.label })
        val more = KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.ZHUYIN)
        assertEquals("_—\\|～«»¥&·", more[1].keys.joinToString("") { it.label })
        assertTrue(more[2].keys.any { it.action == KeyAction.Punctuation("^_^") })
    }

    @Test
    fun halfWidthZhuyinSymbolsMatchLatinButReturnToZhuyin() {
        for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) {
            val half = KeyboardLayouts.rows(mode, base = KeyboardMode.ZHUYIN, fullWidth = false)
            val latin = KeyboardLayouts.rows(mode, base = KeyboardMode.LATIN)
            assertEquals(
                latin.take(3).map { row -> row.keys.map { it.action } },
                half.take(3).map { row -> row.keys.map { it.action } },
            )
            val back = half.flatMap { it.keys }.first { it.label == "注音" }
            assertEquals(KeyAction.SetMode(KeyboardMode.ZHUYIN), back.action)
        }
    }

    @Test
    fun symbolsFromLatinUseAsciiAndReturnToLatin() {
        for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) {
            val specs = KeyboardLayouts.rows(mode, base = KeyboardMode.LATIN).flatMap { it.keys }
            val back = specs.first { it.role == KeyRole.MODIFIER && it.label == "ABC" }
            assertEquals(KeyAction.SetMode(KeyboardMode.LATIN), back.action)
            assertFalse(specs.any { it.action == KeyAction.Character('，') })
        }
        val numbers = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.LATIN)
        assertEquals("1234567890", numbers[0].keys.joinToString("") { it.label })
        assertEquals("-/:;()$&@\"", numbers[1].keys.joinToString("") { it.label })
        val more = KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.LATIN)
        assertEquals("_\\|~`<>€£¥", more[1].keys.joinToString("") { it.label })
        assertTrue(more[2].keys.any { it.label == "•" })
        val fullWidth = KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.ZHUYIN)
        assertFalse(fullWidth.flatMap { it.keys }.any { it.label == "`" })
    }

    @Test
    fun landscapeBottomRowsFollowTheCellSpec() {
        val zhuyin = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true).last()
        assertEquals(listOf(1f, 1f, 1f, 3f, 1.5f, 2f, 1.5f), zhuyin.splitW)
        assertEquals(1f, zhuyin.splitScale, 0f)
        val computer = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = true, split = true).last()
        assertEquals(listOf(1f, 1f, 1f, 2f, 1.5f, 1f, 1.5f, 1f), computer.splitW)
        assertEquals(SplitLayout.LATIN_SCALE, computer.splitScale, 0f)
        val latin = KeyboardLayouts.rows(KeyboardMode.LATIN, split = true).last()
        assertEquals(listOf(1f, 1f, 1f, 2f, 1.5f, 2f, 1.5f), latin.splitW)
    }

    @Test
    fun theTwoSymbolPagesSwitchToEachOther() {
        for (base in listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN)) {
            val numbers = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = base).flatMap { it.keys }
            val more = KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = base).flatMap { it.keys }
            assertEquals("#+=", numbers.first { it.action == KeyAction.SetMode(KeyboardMode.SYMBOLS_MORE) }.label)
            assertEquals("123", more.first { it.action == KeyAction.SetMode(KeyboardMode.SYMBOLS) }.label)
        }
    }

    @Test
    fun everySymbolRowIsAsWideAsTenKeys() {
        for (base in listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN)) {
            for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) {
                for (fullWidth in listOf(true, false)) {
                    val rows = KeyboardLayouts.rows(mode, base = base, fullWidth = fullWidth)
                    for (row in rows.take(3)) {
                        val width = row.keys.sumOf { it.weight.toDouble() }.toFloat()
                        assertEquals("$base $mode $fullWidth", 10f, width, 0.001f)
                    }
                }
            }
        }
    }

    @Test
    fun latinPeriodKeyIsTheDiagonalCommaPeriodKey() {
        for (split in listOf(false, true)) {
            val rows = KeyboardLayouts.rows(KeyboardMode.LATIN, split = split)
            // Landscape has Delete on the bottom row, so the period ends the row above.
            val row = if (split) rows[rows.size - 2] else rows.last()
            val period = row.keys.single { it.diagonal != null }
            assertEquals("," to ".", period.diagonal)
            assertEquals(".", period.label)
            assertEquals(KeyAction.Character('.'), period.action)
            assertEquals(KeyAction.Punctuation(","), period.extraSwipes[SwipeDirection.UP_LEFT])
            assertEquals(KeyAction.Punctuation("."), period.extraSwipes[SwipeDirection.DOWN_RIGHT])
            assertEquals(KeyAction.Punctuation(","), period.swipeAction(SwipeDirection.UP_LEFT))
            assertEquals(KeyAction.Punctuation("."), period.swipeAction(SwipeDirection.DOWN_RIGHT))
            assertEquals(",", period.swipeLabels()[SwipeDirection.UP_LEFT])
        }
    }

    @Test
    fun latinCommaPositionSwitchesToTheEmojiKeyboard() {
        for (split in listOf(false, true)) {
            val bottom = KeyboardLayouts.rows(KeyboardMode.LATIN, split = split).last().keys
            val emoji = bottom.first { it.action == KeyAction.SetMode(KeyboardMode.EMOJI) }
            assertEquals(KeyIcon.SMILE, emoji.icon)
            assertEquals("emoji", emoji.label)
            assertTrue(emoji.swipes.isEmpty())
            assertTrue(emoji.extraSwipes.isEmpty())
            assertFalse(bottom.any { it.action == KeyAction.Character(',') })
        }
    }

    @Test
    fun zhuyinHasTheEmojiKeyRightAfterTheGlobe() {
        for (computer in listOf(false, true)) for (split in listOf(false, true)) {
            val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = computer, split = split)
            val bottom = rows.last().keys
            val globe = bottom.indexOfFirst { it.action == KeyAction.NextKeyboard }
            if (computer && split) {
                // The left space bar would be one cell wide.
                assertTrue(rows.flatMap { it.keys }.none { it.action == KeyAction.SetMode(KeyboardMode.EMOJI) })
                continue
            }
            assertEquals(KeyAction.SetMode(KeyboardMode.EMOJI), bottom[globe + 1].action)
            assertEquals(KeyIcon.SMILE, bottom[globe + 1].icon)
            assertEquals(KeyAction.Space, bottom[globe + 2].action)
        }
        // The space bar gave the room, so Enter stays where the symbol pages have it.
        fun width(mode: KeyboardMode) = KeyboardLayouts.rows(mode).last().keys.sumOf { it.weight.toDouble() }
        assertEquals(width(KeyboardMode.SYMBOLS), width(KeyboardMode.ZHUYIN), 0.001)
    }

    @Test
    fun everySpaceBarShowsTheSameIconAndIsNamed() {
        for (mode in KeyboardMode.values()) for (split in listOf(false, true)) for (computer in listOf(false, true)) {
            val keys = KeyboardLayouts.rows(mode, split = split, zhuyinComputerLayout = computer, computerKeys = computer).flatMap { it.keys }
            for (key in keys.filter { it.action == KeyAction.Space }) {
                assertEquals("$mode", KeyIcon.SPACE, key.icon)
                assertEquals("$mode", "space", key.label)
            }
        }
    }

    @Test
    fun computerModeMovesCommaToTheMFlickAndKeepsGraveMetaOnTheEmojiKey() {
        for (split in listOf(false, true)) {
            val all = KeyboardLayouts.rows(KeyboardMode.LATIN, split = split, computerKeys = true)
                .flatMap { it.keys }
            val emoji = all.first { it.action == KeyAction.SetMode(KeyboardMode.EMOJI) }
            assertEquals(ComputerKey.GRAVE, emoji.swipes[SwipeDirection.UP_LEFT])
            assertEquals(ComputerKey.META, emoji.swipes[SwipeDirection.DOWN_RIGHT])
            assertFalse(all.any { it.action == KeyAction.Character(',') })
            val m = all.first { it.action == KeyAction.Character('m') }
            assertEquals(KeyAction.Punctuation(","), m.extraSwipes[SwipeDirection.DOWN_LEFT])
            assertEquals(KeyAction.Punctuation(","), m.swipeAction(SwipeDirection.DOWN_LEFT))
            assertEquals(",", m.swipeLabels()[SwipeDirection.DOWN_LEFT])
            val n = all.first { it.action == KeyAction.Character('n') }
            assertTrue(n.extraSwipes.isEmpty())
        }
    }
}

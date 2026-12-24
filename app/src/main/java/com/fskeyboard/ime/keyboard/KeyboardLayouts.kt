package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.R

internal object KeyboardLayouts {
    /**
     * [base] is the letter keyboard the symbol pages were opened from.
     * [home] is [KeyboardMode.HANDWRITING] when they were opened from there, and [base] otherwise.
     * [fullWidth] picks the Chinese symbol pages when that keyboard is zhuyin or handwriting.
     */
    fun rows(
        mode: KeyboardMode,
        shifted: Boolean = false,
        base: KeyboardMode = KeyboardMode.ZHUYIN,
        fullWidth: Boolean = true,
        capsLock: Boolean = false,
        enter: EnterChoice = EnterChoice(),
        latinTopNumberRow: Boolean = true,
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
        numberPad: NumberPad = NumberPad.NONE,
        zhuyinComputerLayout: Boolean = false,
        split: Boolean = false,
        home: KeyboardMode = base,
    ): List<KeyRow> = when (mode) {
        KeyboardMode.ZHUYIN -> when {
            !split -> if (zhuyinComputerLayout) zhuyinComputer(enter) else zhuyin(enter)
            zhuyinComputerLayout -> zhuyinComputerSplit(enter)
            else -> zhuyinSplit(enter)
        }
        KeyboardMode.LATIN -> if (split) {
            latinSplit(shifted, capsLock, enter, latinTopNumberRow, computerKeys, computerMap)
        } else {
            latin(shifted, capsLock, enter, latinTopNumberRow, computerKeys, computerMap)
        }
        KeyboardMode.SYMBOLS -> symbols(base, home, more = false, fullWidth, enter, split)
        KeyboardMode.SYMBOLS_MORE -> symbols(base, home, more = true, fullWidth, enter, split)
        KeyboardMode.NUMBER -> number(enter, numberPad)
        KeyboardMode.EMOJI -> emptyList() // emoji grid is rendered by EmojiKeyboardView, not rows
        KeyboardMode.HANDWRITING -> if (split) handwritingSplit(enter) else handwriting(enter)
    }

    fun letterKeys(mode: KeyboardMode, shifted: Boolean = false): Set<Char> {
        return rows(mode, shifted)
            .flatMap { it.keys }
            .mapNotNull { (it.action as? KeyAction.Character)?.value }
            .map { it.lowercaseChar() }
            .filter { it in 'a'..'z' }
            .toSet()
    }

    private fun zhuyin(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.mapIndexed { index, row ->
            // Ten keys share the eleven-key pitch. iOS splits the spare key
            // one-to-two, then mirrors that split on the next row.
            val (leading, trailing) = when (index) {
                1 -> (1f / 3f) to (2f / 3f)
                2 -> (2f / 3f) to (1f / 3f)
                else -> 0f to 0f
            }
            KeyRow(
                keys = row.map { key ->
                    KeySpec(
                        label = key.label,
                        action = KeyAction.Bopomofo(key.label, key.key),
                        role = if (key.tone) KeyRole.TONE else KeyRole.NORMAL,
                    )
                },
                leading = leading,
                trailing = trailing,
            )
        }
        val last = phonetic.last()
        val withDelete = phonetic.dropLast(1) +
            KeyRow(last.keys + deleteKey(), leading = last.leading, trailing = last.trailing)
        return withDelete + KeyRow(
            listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1.45f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.NextKeyboard,
                    weight = 1.15f,
                    secondary = KeyAction.KeyboardList,
                ),
                emojiKey().copy(weight = 1.15f),
                // While composing it marks 平聲.
                spaceKey(3.45f),
                enterKey(enter, 1.85f),
            ),
        )
    }

    /**
     * Daiqian zhuyin in four rows of ten, the arrangement on a computer keyboard.
     * ㄦ sits on the bottom row.
     * Corner hints and long-press symbols are not keys yet.
     */
    private fun zhuyinComputer(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.mapIndexed { index, row ->
            val keys = if (index == 0) row.dropLast(1) else row
            KeyRow(keys.map { bopomofoKey(it) })
        }
        val er = ZhuyinLayout.rows.first().last()
        return phonetic + KeyRow(
            listOf(
                modeKey("?123", KeyboardMode.SYMBOLS, 1.5f),
                KeySpec(",", KeyAction.Punctuation(","), weight = 0.9f, role = KeyRole.ACTION),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.NextKeyboard,
                    weight = 1.05f,
                    secondary = KeyAction.KeyboardList,
                ),
                emojiKey().copy(weight = 1.05f),
                spaceKey(2.15f),
                bopomofoKey(er, 0.95f),
                deleteKey().copy(weight = 1f),
                enterKey(enter, 1.4f),
            ),
        )
    }

    private fun bopomofoKey(key: ZhuyinLayout.Key, weight: Float = 1f) = KeySpec(
        label = key.label,
        action = KeyAction.Bopomofo(key.label, key.key),
        weight = weight,
        role = if (key.tone) KeyRole.TONE else KeyRole.NORMAL,
    )

    /**
     * Landscape zhuyin in cells of one zhuyin key. Eleven-key rows keep six keys
     * on the left. Ten-key rows keep five and step inward the way the portrait
     * rows stagger, by a quarter and a half cell. The right half ends at the edge.
     */
    private fun zhuyinSplit(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.mapIndexed { index, row ->
            val keys = row.map { bopomofoKey(it) }
            val shift = when (index) {
                1 -> 0.25f
                2 -> 0.5f
                else -> 0f
            }
            when (index) {
                0 -> splitRow(keys.take(6), keys.drop(6), wide = false)
                ZhuyinLayout.rows.lastIndex -> splitRow(
                    keys.take(6),
                    keys.drop(6) + iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
                    wide = false,
                )
                else -> splitRow(keys.take(5), keys.drop(5), wide = false, inset = shift)
            }
        }
        val left = listOf(
            iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
            iconKey(
                icon = KeyIcon.GLOBE,
                action = KeyAction.NextKeyboard,
                weight = 1f,
                secondary = KeyAction.KeyboardList,
            ),
            emojiKey(),
            spaceKey(),
        )
        val right = listOf(
            spaceKey(),
            deleteKey(),
            enterKey(enter, 1f),
        )
        return phonetic + splitRow(
            left,
            right,
            wide = false,
            leftWidths = listOf(1f, 1f, 1f, 3f),
            rightWidths = listOf(1.5f, 2f, 1.5f),
        )
    }

    /**
     * Landscape ten-column zhuyin. Five keys a side, and ㄦ stays on the right. No emoji key: it
     * would leave the left space bar only one cell.
     */
    private fun zhuyinComputerSplit(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.map { row ->
            val keys = if (row.last().label == "ㄦ") row.dropLast(1) else row
            val specs = keys.map { bopomofoKey(it) }
            splitRow(specs.take(5), specs.drop(5), wide = true)
        }
        val er = ZhuyinLayout.rows.first().last()
        val left = listOf(
            modeKey("?123", KeyboardMode.SYMBOLS, 1f),
            KeySpec(",", KeyAction.Punctuation(","), role = KeyRole.ACTION),
            iconKey(
                icon = KeyIcon.GLOBE,
                action = KeyAction.NextKeyboard,
                weight = 1f,
                secondary = KeyAction.KeyboardList,
            ),
            spaceKey(),
        )
        val right = listOf(
            spaceKey(),
            bopomofoKey(er),
            deleteKey(),
            enterKey(enter, 1f),
        )
        return phonetic + splitRow(
            left,
            right,
            wide = true,
            leftWidths = listOf(1f, 1f, 1f, 2f),
            rightWidths = listOf(1.5f, 1f, 1.5f, 1f),
        )
    }

    private fun latinSplit(
        shifted: Boolean,
        capsLock: Boolean,
        enter: EnterChoice,
        topNumberRow: Boolean,
        computerKeys: Boolean,
        computerMap: ComputerKeyMap,
    ): List<KeyRow> {
        val upper = shifted || capsLock
        val rows = ArrayList<KeyRow>(5)
        if (topNumberRow) {
            val numbers = symbolKeys(split("1234567890"), computerKeys, computerMap)
            rows += splitRow(numbers.take(5), numbers.drop(5), wide = true)
        }
        val top = letters("qwertyuiop", upper, computerKeys, computerMap)
        rows += splitRow(top.take(5), top.drop(5), wide = true)
        val home = letters("asdfghjkl", upper, computerKeys, computerMap)
        rows += splitRow(home.take(5), home.drop(5), wide = true)
        val bottom = letters("zxcvbnm", upper, computerKeys, computerMap)
        val period = if (computerKeys) keyed(".", computerKeys, computerMap) else periodKey()
        rows += splitRow(
            listOf(shift(upper, capsLock)) + bottom.take(4),
            bottom.drop(4) + period,
            wide = true,
        )
        val emoji = emojiKey(computerKeys, computerMap)
        val lead = if (computerKeys) {
            listOf(latinCtrlKey(), latinLanguageKey())
        } else {
            listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.NextKeyboard,
                    weight = 1f,
                    secondary = KeyAction.KeyboardList,
                ),
            )
        }
        rows += splitRow(
            lead + emoji + spaceKey(),
            listOf(
                spaceKey(),
                deleteKey(computerKeys, computerMap),
                enterKey(enter, 1f),
            ),
            wide = true,
            leftWidths = listOf(1f, 1f, 1f, 2f),
            rightWidths = listOf(1.5f, 2f, 1.5f),
        )
        return rows
    }

    private fun latin(
        shifted: Boolean,
        capsLock: Boolean,
        enter: EnterChoice,
        topNumberRow: Boolean = true,
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
    ): List<KeyRow> {
        val upper = shifted || capsLock
        val rows = ArrayList<KeyRow>(5)
        if (topNumberRow) {
            rows += KeyRow(symbolKeys(split("1234567890"), computerKeys, computerMap))
        }
        rows += KeyRow(letters("qwertyuiop", upper, computerKeys, computerMap))
        rows += KeyRow(letters("asdfghjkl", upper, computerKeys, computerMap), leading = 0.5f, trailing = 0.5f)
        rows += KeyRow(
            listOf(shift(upper, capsLock)) +
                letters("zxcvbnm", upper, computerKeys, computerMap) +
                deleteKey(computerKeys, computerMap),
        )
        val emoji = emojiKey(computerKeys, computerMap).copy(weight = 1.15f)
        val period = if (computerKeys) keyed(".", computerKeys, computerMap) else periodKey()
        val leading = if (computerKeys) {
            listOf(latinCtrlKey(), latinLanguageKey())
        } else {
            listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1.35f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.NextKeyboard,
                    weight = 1.15f,
                    secondary = KeyAction.KeyboardList,
                ),
            )
        }
        rows += KeyRow(leading + emoji + spaceKey(3.85f) + period + enterKey(enter, 1.7f))
        return rows
    }

    /**
     * iOS 123 and #+= pages. From zhuyin or handwriting with [fullWidth] they are the iOS
     * zhuyin pages with full-width Chinese punctuation; otherwise they are the ASCII pages.
     * Either way they return to the keyboard they were opened from.
     * On row three the keys between the page key and delete share seven key widths.
     */
    private fun symbols(
        base: KeyboardMode,
        home: KeyboardMode,
        more: Boolean,
        fullWidth: Boolean,
        enter: EnterChoice,
        split: Boolean = false,
    ): List<KeyRow> {
        val written = home == KeyboardMode.HANDWRITING
        val chinese = (written || base == KeyboardMode.ZHUYIN) && fullWidth
        val (first, second, third) = when {
            !more && !chinese -> Triple(split("1234567890"), split("-/:;()$&@\""), split(".,?!'"))
            !more -> Triple(split("1234567890"), split("-/：；（）$@「」"), split("。，、？！."))
            !chinese -> Triple(split("[]{}#%^*+="), split("_\\|~`<>€£¥"), split(".,?!'•"))
            else -> Triple(
                split("[]{}#%^*+="),
                split("_—\\|～«»¥&·"),
                listOf("…", "，", "^_^", "？", "！", "’"),
            )
        }
        val page = if (more) {
            modeKey("123", KeyboardMode.SYMBOLS, 1.5f)
        } else {
            modeKey("#+=", KeyboardMode.SYMBOLS_MORE, 1.5f)
        }
        val back = when {
            written -> modeKey("back", KeyboardMode.HANDWRITING, 1.45f).copy(words = R.string.key_back)
            base == KeyboardMode.ZHUYIN -> modeKey(KeyboardMark.ZHUYIN, KeyboardMode.ZHUYIN, 1.45f)
            else -> modeKey("ABC", KeyboardMode.LATIN, 1.45f)
        }
        val wide = 7f / third.size
        val bottomLead = listOf(
            back,
            iconKey(
                icon = KeyIcon.GLOBE,
                action = KeyAction.NextKeyboard,
                weight = 1.15f,
                secondary = KeyAction.KeyboardList,
            ),
        )
        if (!split) {
            return listOf(
                KeyRow(symbolKeys(first)),
                KeyRow(symbolKeys(second)),
                KeyRow(listOf(page) + symbolKeys(third).map { it.copy(weight = wide) } + deleteKey()),
                KeyRow(
                    bottomLead +
                        spaceKey(4.6f) +
                        enterKey(enter, 1.85f),
                ),
            )
        }
        val thirds = symbolKeys(third)
        val mid = thirds.size / 2
        val leftThird = listOf(page) + thirds.take(mid)
        val rightThird = thirds.drop(mid)
        // The page key takes the cells the symbols leave in its half. The right symbols fill theirs.
        val leftWidths = List(leftThird.size) { 1f }.toMutableList()
        leftWidths[0] = LATIN_CELLS - mid
        val rightWidths = List(rightThird.size) { LATIN_CELLS / rightThird.size }
        return listOf(
            splitRow(symbolKeys(first).take(5), symbolKeys(first).drop(5), wide = true),
            splitRow(symbolKeys(second).take(5), symbolKeys(second).drop(5), wide = true),
            splitRow(leftThird, rightThird, wide = true, leftWidths = leftWidths, rightWidths = rightWidths),
            splitRow(
                bottomLead + spaceKey(),
                listOf(
                    spaceKey(),
                    deleteKey(),
                    enterKey(enter, 1f),
                ),
                wide = true,
                leftWidths = listOf(1f, 1f, 3f),
                rightWidths = listOf(1.5f, 2f, 1.5f),
            ),
        )
    }

    /**
     * The handwriting keyboard. The upper rows leave [WRITING_UNITS] blank on the left for the
     * writing area, which [com.fskeyboard.ime.handwriting.HandwritingView] draws, and keep the
     * punctuation on the right. Symbols, globe, delete and Enter sit where zhuyin has them,
     * and there are as many rows, so switching neither moves them nor changes the height.
     */
    private fun handwriting(enter: EnterChoice): List<KeyRow> {
        val half = (ZHUYIN_DELETE_ROW_UNITS - WRITING_UNITS) / 2f
        val marks = listOf("，。", "？！", "、：").map { pair ->
            KeyRow(symbolKeys(split(pair)).map { it.copy(weight = half) }, leading = WRITING_UNITS)
        }
        return marks +
            KeyRow(listOf(deleteKey().copy(weight = 2f * half)), leading = WRITING_UNITS) +
            KeyRow(
                listOf(
                    iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1.45f),
                    globeKey(1.15f),
                    clearKey(1.3f),
                    spaceKey(3.3f),
                    enterKey(enter, 1.85f),
                ),
            )
    }

    /**
     * Landscape handwriting: keys for both thumbs at the sides, the writing area between them.
     * Symbols, globe, delete and Enter sit where landscape zhuyin has them. The candidates are
     * in the bar above, so there are four rows.
     */
    private fun handwritingSplit(enter: EnterChoice): List<KeyRow> {
        fun marks(left: String, right: String) = splitRow(
            symbolKeys(split(left)),
            symbolKeys(split(right)),
            wide = false,
            rightWidths = listOf(1.75f, 1.75f),
        )
        return listOf(
            marks("、：", "，。"),
            marks("「」", "？！"),
            splitRow(
                listOf(clearKey(1f)),
                listOf(spaceKey()),
                wide = false,
                leftWidths = listOf(2f),
                rightWidths = listOf(3.5f),
            ),
            splitRow(
                listOf(iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f), globeKey(1f)),
                listOf(deleteKey(), enterKey(enter, 1f)),
                wide = false,
                rightWidths = listOf(2f, 1.5f),
            ),
        )
    }

    private fun globeKey(weight: Float) =
        iconKey(KeyIcon.GLOBE, KeyAction.NextKeyboard, weight, secondary = KeyAction.KeyboardList)

    private fun clearKey(weight: Float) =
        KeySpec("clear", KeyAction.ClearInk, weight = weight, role = KeyRole.MODIFIER, words = R.string.key_clear_ink)

    /** Rows of the handwriting keyboard beside the writing area in portrait. The last row is under it. */
    const val WRITING_ROWS = 4

    /** Key widths in the zhuyin row that ends with delete: ten keys and a delete of 1.5. */
    private const val ZHUYIN_DELETE_ROW_UNITS = 11.5f

    /** How many of those the writing area takes. */
    const val WRITING_UNITS = 9.1f

    private const val LATIN_CELLS = 5f

    /**
     * Two halves in cells. Both halves step [inset] cells away from the screen
     * edge, and a shorter right run sits against the outside. A key is one cell
     * unless [leftWidths] or [rightWidths] say otherwise.
     */
    private fun splitRow(
        left: List<KeySpec>,
        right: List<KeySpec>,
        wide: Boolean,
        inset: Float = 0f,
        leftWidths: List<Float> = List(left.size) { 1f },
        rightWidths: List<Float> = List(right.size) { 1f },
    ): KeyRow {
        val span = if (wide) SplitLayout.LATIN_SPAN else SplitLayout.ZHUYIN_SPAN
        val xs = ArrayList<Float>()
        var cursor = inset
        for (width in leftWidths) {
            xs += cursor
            cursor += width
        }
        cursor = span - rightWidths.sum() - inset
        for (width in rightWidths) {
            xs += cursor
            cursor += width
        }
        return KeyRow(
            keys = left + right,
            splitAt = left.size,
            splitX = xs,
            splitW = leftWidths + rightWidths,
            splitSpan = span,
            splitScale = if (wide) SplitLayout.LATIN_SCALE else 1f,
        )
    }

    /**
     * Four rows, four columns, and no empty cell. Delete stays at the top right and
     * Enter at the bottom right. The right column and the bottom row follow the field:
     * cursor keys for a number, plus and space for a phone, slash and colon for a date.
     * Nothing on this pad changes keyboard.
     */
    private fun number(enter: EnterChoice, pad: NumberPad): List<KeyRow> {
        fun char(value: Char, label: String = value.toString(), weight: Float = 1f) =
            KeySpec(label, KeyAction.Character(value), weight = weight)
        fun digit(value: Char, weight: Float = 1f) = char(value, weight = weight)
        fun cursor(key: ComputerKey) = KeySpec(
            label = key.label,
            action = KeyAction.Computer(key),
            role = KeyRole.ACTION,
        )
        val delete = deleteKey().copy(weight = 1f)
        val enterKey = enterKey(enter, 1f)
        val space = char(' ', label = "space").copy(icon = KeyIcon.SPACE)
        val top = KeyRow(listOf(digit('1'), digit('2'), digit('3'), delete))
        fun body(right1: KeySpec, right2: KeySpec) = listOf(
            KeyRow(listOf(digit('4'), digit('5'), digit('6'), right1)),
            KeyRow(listOf(digit('7'), digit('8'), digit('9'), right2)),
        )
        return when (pad.kind) {
            NumberPadKind.PHONE -> listOf(top) + body(char('+'), space) +
                KeyRow(listOf(char('*'), digit('0'), char('#'), enterKey))
            NumberPadKind.DATETIME -> listOf(top) + body(char('/'), char(':')) +
                KeyRow(listOf(char('-'), digit('0'), space, enterKey))
            NumberPadKind.NUMBER -> {
                val bottom = buildList {
                    if (pad.signed) add(char('-'))
                    add(digit('0', weight = 3f - (if (pad.signed) 1 else 0) - (if (pad.decimal) 1 else 0)))
                    if (pad.decimal) add(char('.'))
                    add(enterKey)
                }
                listOf(top) + body(cursor(ComputerKey.LEFT), cursor(ComputerKey.RIGHT)) + KeyRow(bottom)
            }
        }
    }

    private fun split(value: String): List<String> = value.map { it.toString() }

    /** One character commits as typed; a longer label such as ^_^ commits as text. */
    private fun symbolKeys(
        labels: List<String>,
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
    ): List<KeySpec> = labels.map { label ->
        val action = if (label.length == 1) KeyAction.Character(label[0]) else KeyAction.Punctuation(label)
        val swipes = if (computerKeys && label.length == 1) computerMap.swipes(label[0]) else emptyMap()
        KeySpec(label, action, swipes = swipes)
    }

    private fun keyed(label: String, computerKeys: Boolean, computerMap: ComputerKeyMap): KeySpec {
        val swipes = if (computerKeys) computerMap.swipes(label[0]) else emptyMap()
        return KeySpec(label, KeyAction.Character(label[0]), swipes = swipes)
    }

    private fun latinCtrlKey() = KeySpec(
        label = "Ctrl",
        action = KeyAction.Computer(ComputerKey.CTRL),
        weight = 1.35f,
        role = KeyRole.MODIFIER,
        holdKey = ComputerKey.CTRL,
    )

    /**
     * The language key. A tap goes to the next keyboard. Fn is the down-right swipe,
     * and holding that swipe locks it the way Alt locks from the up-left swipe.
     */
    private fun latinLanguageKey() = KeySpec(
        label = "",
        action = KeyAction.NextKeyboard,
        weight = 1.15f,
        role = KeyRole.ACTION,
        icon = KeyIcon.GLOBE,
        secondary = KeyAction.KeyboardList,
        swipes = mapOf(
            SwipeDirection.UP_LEFT to ComputerKey.ALT,
            SwipeDirection.DOWN_RIGHT to ComputerKey.FN,
        ),
    )

    private fun letters(
        value: String,
        shifted: Boolean = false,
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
    ): List<KeySpec> {
        return value.map { letter ->
            val shown = if (shifted) letter.uppercaseChar() else letter
            val swipes = if (computerKeys) computerMap.swipes(letter) else emptyMap()
            // Computer mode: m flicked down-left types a comma. The dedicated
            // comma position is the emoji keyboard switch, so the comma lives here.
            val extra = if (computerKeys && letter.lowercaseChar() == 'm') {
                mapOf(SwipeDirection.DOWN_LEFT to KeyAction.Punctuation(","))
            } else {
                emptyMap()
            }
            KeySpec(shown.toString(), KeyAction.Character(shown), swipes = swipes, extraSwipes = extra)
        }
    }

    private fun modeKey(label: String, mode: KeyboardMode, weight: Float) = KeySpec(
        label = label,
        action = KeyAction.SetMode(mode),
        weight = weight,
        role = KeyRole.MODIFIER,
    )

    private fun shift(active: Boolean, locked: Boolean) = KeySpec(
        label = if (locked) "⇪" else "⇧",
        action = KeyAction.Shift,
        weight = 1.4f,
        role = KeyRole.MODIFIER,
        highlighted = active,
    )

    private fun deleteKey(
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
    ) = KeySpec(
        label = "",
        action = KeyAction.Backspace,
        weight = 1.5f,
        role = KeyRole.ACTION,
        icon = KeyIcon.DELETE,
        swipes = if (computerKeys) computerMap.swipes(ComputerKeyMap.DELETE) else emptyMap(),
    )

    private fun enterKey(choice: EnterChoice, weight: Float): KeySpec {
        val icon = if (choice.confirming) KeyIcon.CHECK else KeyIcon.RETURN
        return iconKey(icon, KeyAction.Enter, weight)
    }

    private fun iconKey(
        icon: KeyIcon,
        action: KeyAction,
        weight: Float,
        secondary: KeyAction? = null,
    ) = KeySpec(
        label = "",
        action = action,
        weight = weight,
        role = KeyRole.ACTION,
        icon = icon,
        secondary = secondary,
    )

    /**
     * The row under the emoji: back to [home], space, delete and Enter. It is as wide as the zhuyin
     * bottom row and its Enter is in the same place.
     */
    fun emojiRow(home: KeyboardMode, enter: EnterChoice): List<KeySpec> = listOf(
        when (home) {
            KeyboardMode.LATIN -> modeKey("ABC", home, 1.45f)
            KeyboardMode.HANDWRITING -> modeKey("back", home, 1.45f).copy(words = R.string.key_back)
            else -> modeKey(KeyboardMark.ZHUYIN_SHORT, home, 1.45f)
        },
        spaceKey(4.25f),
        deleteKey(),
        enterKey(enter, 1.85f),
    )

    /** Every space bar. A theme may put its own words in place of the icon. */
    private fun spaceKey(weight: Float = 1f) =
        KeySpec("space", KeyAction.Space, weight = weight, role = KeyRole.SPACE, icon = KeyIcon.SPACE)

    /**
     * The period key of the native English bottom row, split by a diagonal:
     * the upper-left flick commits a comma and the lower-right flick a period.
     */
    private fun periodKey() = KeySpec(
        label = ".",
        action = KeyAction.Character('.'),
        extraSwipes = mapOf(
            SwipeDirection.UP_LEFT to KeyAction.Punctuation(","),
            SwipeDirection.DOWN_RIGHT to KeyAction.Punctuation("."),
        ),
        diagonal = "," to ".",
    )

    /**
     * The switch to [KeyboardMode.EMOJI], right after the globe on the zhuyin and English bottom
     * rows. On the English one it is where the comma key used to be. In computer mode the
     * comma position's old swipes (grave, meta) stay on this key, and the comma
     * itself is flicked from m down-left. On the plain layout the comma lives on
     * the period key as the upper-left flick.
     */
    private fun emojiKey(
        computerKeys: Boolean = false,
        computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT,
    ): KeySpec = KeySpec(
        label = "emoji",
        action = KeyAction.SetMode(KeyboardMode.EMOJI),
        role = KeyRole.ACTION,
        icon = KeyIcon.SMILE,
        swipes = if (computerKeys) computerMap.swipes(',') else emptyMap(),
    )
}

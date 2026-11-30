package com.fskeyboard.ime.keyboard

internal object KeyboardLayouts {
    /**
     * [base] is the letter keyboard the symbol pages were opened from.
     * [fullWidth] picks the Chinese symbol pages when that keyboard is zhuyin.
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
        KeyboardMode.SYMBOLS -> symbols(base, more = false, fullWidth, enter, split)
        KeyboardMode.SYMBOLS_MORE -> symbols(base, more = true, fullWidth, enter, split)
        KeyboardMode.NUMBER -> number(enter, numberPad)
        KeyboardMode.EMOJI -> emptyList() // emoji grid is rendered by EmojiKeyboardView, not rows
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
                    action = KeyAction.SetMode(KeyboardMode.LATIN),
                    weight = 1.15f,
                    secondary = KeyAction.NextInputMethod,
                ),
                // Labelled as a space bar; while composing it marks 平聲.
                KeySpec("空格", KeyAction.Space, weight = 4.6f, role = KeyRole.SPACE),
                enterKey(enter, 1.85f),
            ),
        )
    }

    /**
     * Daiqian zhuyin in four rows of ten, the arrangement on a computer keyboard.
     * ㄦ sits on the bottom row. The key where an emoji would be is the language key.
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
                    action = KeyAction.SetMode(KeyboardMode.LATIN),
                    weight = 1.05f,
                    secondary = KeyAction.NextInputMethod,
                ),
                KeySpec("注音", KeyAction.Space, weight = 3.2f, role = KeyRole.SPACE),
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
     * Landscape zhuyin. Eleven-key rows keep six keys on the left. Ten-key rows
     * keep five, and those rows step inward the way the portrait rows stagger.
     * Positions are fractions of the keyboard width.
     */
    private fun zhuyinSplit(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.mapIndexed { index, row ->
            val keys = row.map { bopomofoKey(it) }
            val indent = when (index) {
                1 -> 1
                2 -> 2
                else -> 0
            }
            if (index == 0) {
                percentRow(keys.take(6), keys.drop(6), indent)
            } else if (index == ZhuyinLayout.rows.lastIndex) {
                percentRow(
                    keys.take(6),
                    keys.drop(6) + deleteKey(),
                    indent,
                    rightWidths = List(4) { SplitLayout.KEY } + SplitLayout.FUNCTION,
                )
            } else {
                percentRow(keys.take(5), keys.drop(5), indent)
            }
        }
        return phonetic + anchoredRow(
            keys = listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.SetMode(KeyboardMode.LATIN),
                    weight = 1f,
                    secondary = KeyAction.NextInputMethod,
                ),
                KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE),
                KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE),
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
                enterKey(enter, 1f),
            ),
            xs = listOf(
                SplitLayout.SIDE,
                SplitLayout.GLOBE_X,
                SplitLayout.LEFT_SPACE_X,
                SplitLayout.RIGHT_SPACE_X,
                SplitLayout.RIGHT_SYMBOL_X,
                SplitLayout.ENTER_X,
            ),
            ws = listOf(
                SplitLayout.FUNCTION,
                SplitLayout.FUNCTION,
                SplitLayout.SPACE,
                SplitLayout.SPACE,
                SplitLayout.FUNCTION,
                SplitLayout.FUNCTION,
            ),
            splitAt = 3,
        )
    }

    /** Landscape ten-column zhuyin. Five keys a side, and ㄦ stays on the right. */
    private fun zhuyinComputerSplit(enter: EnterChoice): List<KeyRow> {
        val phonetic = ZhuyinLayout.rows.map { row ->
            val keys = if (row.last().label == "ㄦ") row.dropLast(1) else row
            val specs = keys.map { bopomofoKey(it) }
            percentRow(specs.take(5), specs.drop(5))
        }
        val er = ZhuyinLayout.rows.first().last()
        val left = listOf(
            modeKey("?123", KeyboardMode.SYMBOLS, 1f),
            KeySpec(",", KeyAction.Punctuation(","), role = KeyRole.ACTION),
            iconKey(
                icon = KeyIcon.GLOBE,
                action = KeyAction.SetMode(KeyboardMode.LATIN),
                weight = 1f,
                secondary = KeyAction.NextInputMethod,
            ),
            KeySpec("注音", KeyAction.Space, role = KeyRole.SPACE),
        )
        val right = listOf(
            KeySpec("注音", KeyAction.Space, role = KeyRole.SPACE),
            bopomofoKey(er),
            deleteKey(),
            enterKey(enter, 1f),
        )
        val leftSlots = SplitLayout.packFrom(
            SplitLayout.SIDE,
            listOf(SplitLayout.FUNCTION, SplitLayout.KEY, SplitLayout.FUNCTION, SplitLayout.SPACE),
        )
        val rightSlots = SplitLayout.packRight(
            listOf(SplitLayout.SPACE, SplitLayout.KEY, SplitLayout.FUNCTION, SplitLayout.FUNCTION),
            SplitLayout.rightEdge(),
        )
        return phonetic + anchoredRow(
            left + right,
            (leftSlots + rightSlots).map { it.first },
            (leftSlots + rightSlots).map { it.second },
            splitAt = left.size,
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
            rows += percentRow(numbers.take(5), numbers.drop(5))
        }
        val top = letters("qwertyuiop", upper, computerKeys, computerMap)
        rows += percentRow(top.take(5), top.drop(5))
        val home = letters("asdfghjkl", upper, computerKeys, computerMap)
        rows += percentRow(home.take(5), home.drop(5))
        val bottom = letters("zxcvbnm", upper, computerKeys, computerMap)
        rows += percentRow(
            listOf(shift(upper, capsLock)) + bottom.take(4),
            bottom.drop(4) + deleteKey(computerKeys, computerMap),
            leftWidths = listOf(SplitLayout.FUNCTION) + List(4) { SplitLayout.KEY },
            rightWidths = List(3) { SplitLayout.KEY } + SplitLayout.FUNCTION,
        )
        val comma = if (computerKeys) keyed(",", computerKeys, computerMap) else emojiKey()
        val period = if (computerKeys) keyed(".", computerKeys, computerMap) else periodKey()
        val lead = if (computerKeys) {
            listOf(latinCtrlKey(), latinLanguageKey())
        } else {
            listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.SetMode(KeyboardMode.ZHUYIN),
                    weight = 1f,
                    secondary = KeyAction.NextInputMethod,
                ),
            )
        }
        val leftKeys = lead + comma + KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE)
        val rightKeys = listOf(
            KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE),
            period,
            enterKey(enter, 1f),
        )
        val leftSlots = SplitLayout.packFrom(
            SplitLayout.SIDE,
            listOf(SplitLayout.FUNCTION, SplitLayout.FUNCTION, SplitLayout.KEY, 0.145f),
        )
        val rightSlots = SplitLayout.packRight(
            listOf(0.16f, SplitLayout.KEY, SplitLayout.FUNCTION),
            SplitLayout.rightEdge(),
        )
        rows += anchoredRow(
            leftKeys + rightKeys,
            (leftSlots + rightSlots).map { it.first },
            (leftSlots + rightSlots).map { it.second },
            splitAt = leftKeys.size,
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
        val comma = if (computerKeys) keyed(",", computerKeys, computerMap) else emojiKey()
        val period = if (computerKeys) keyed(".", computerKeys, computerMap) else periodKey()
        val leading = if (computerKeys) {
            listOf(latinCtrlKey(), latinLanguageKey())
        } else {
            listOf(
                iconKey(KeyIcon.SYMBOLS, KeyAction.SetMode(KeyboardMode.SYMBOLS), 1.35f),
                iconKey(
                    icon = KeyIcon.GLOBE,
                    action = KeyAction.SetMode(KeyboardMode.ZHUYIN),
                    weight = 1.15f,
                    secondary = KeyAction.NextInputMethod,
                ),
            )
        }
        rows += KeyRow(leading + comma + space() + period + enterKey(enter, 1.7f))
        return rows
    }

    /**
     * iOS 123 and #+= pages. From zhuyin with [fullWidth] they are the iOS zhuyin
     * pages with full-width Chinese punctuation; otherwise they are the ASCII pages.
     * Either way they return to the letter keyboard they were opened from.
     * On row three the keys between the page key and delete share seven key widths.
     */
    private fun symbols(
        base: KeyboardMode,
        more: Boolean,
        fullWidth: Boolean,
        enter: EnterChoice,
        split: Boolean = false,
    ): List<KeyRow> {
        val chinese = base == KeyboardMode.ZHUYIN && fullWidth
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
        val zhuyin = base == KeyboardMode.ZHUYIN
        val letters = if (zhuyin) KeyboardMode.ZHUYIN else KeyboardMode.LATIN
        val other = if (zhuyin) KeyboardMode.LATIN else KeyboardMode.ZHUYIN
        val wide = 7f / third.size
        val bottomLead = listOf(
            modeKey(if (zhuyin) "注音" else "ABC", letters, 1.45f),
            iconKey(
                icon = KeyIcon.GLOBE,
                action = KeyAction.SetMode(other),
                weight = 1.15f,
                secondary = KeyAction.NextInputMethod,
            ),
        )
        if (!split) {
            return listOf(
                KeyRow(symbolKeys(first)),
                KeyRow(symbolKeys(second)),
                KeyRow(listOf(page) + symbolKeys(third).map { it.copy(weight = wide) } + deleteKey()),
                KeyRow(
                    bottomLead +
                        KeySpec("空格", KeyAction.Space, weight = 4.6f, role = KeyRole.SPACE) +
                        enterKey(enter, 1.85f),
                ),
            )
        }
        val thirds = symbolKeys(third)
        val mid = thirds.size / 2
        val symbolBottomLeft = bottomLead + KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE)
        val symbolBottomRight = listOf(
            KeySpec("空格", KeyAction.Space, role = KeyRole.SPACE),
            enterKey(enter, 1f),
        )
        val symbolLeftSlots = SplitLayout.packFrom(
            SplitLayout.SIDE,
            listOf(SplitLayout.FUNCTION, SplitLayout.FUNCTION, SplitLayout.SPACE),
        )
        val symbolRightSlots = listOf(
            SplitLayout.RIGHT_SPACE_X to SplitLayout.SPACE,
            SplitLayout.ENTER_X to SplitLayout.FUNCTION,
        )
        return listOf(
            percentRow(symbolKeys(first).take(5), symbolKeys(first).drop(5)),
            percentRow(symbolKeys(second).take(5), symbolKeys(second).drop(5)),
            percentRow(
                listOf(page) + thirds.take(mid),
                thirds.drop(mid) + deleteKey(),
                leftWidths = listOf(SplitLayout.FUNCTION) + List(mid) { SplitLayout.KEY },
                rightWidths = List(thirds.size - mid) { SplitLayout.KEY } + SplitLayout.FUNCTION,
            ),
            anchoredRow(
                symbolBottomLeft + symbolBottomRight,
                (symbolLeftSlots + symbolRightSlots).map { it.first },
                (symbolLeftSlots + symbolRightSlots).map { it.second },
                splitAt = symbolBottomLeft.size,
            ),
        )
    }

    /**
     * Two clusters whose template edges are fractions of the keyboard width.
     * Uniform keys step by [SplitLayout.PITCH]. A wider key is packed so it
     * keeps the same gutter.
     */
    private fun percentRow(
        left: List<KeySpec>,
        right: List<KeySpec>,
        indent: Int = 0,
        leftWidths: List<Float> = List(left.size) { SplitLayout.KEY },
        rightWidths: List<Float> = List(right.size) { SplitLayout.KEY },
    ): KeyRow {
        val leftSlots = if (leftWidths.all { it == SplitLayout.KEY }) {
            left.indices.map { index -> SplitLayout.keyX(SplitLayout.leftOrigin(indent), index) to SplitLayout.KEY }
        } else {
            SplitLayout.packFrom(SplitLayout.leftOrigin(indent), leftWidths)
        }
        val rightSlots = if (rightWidths.all { it == SplitLayout.KEY }) {
            val origin = SplitLayout.rightOriginFor(right.size, indent)
            right.indices.map { index -> SplitLayout.keyX(origin, index) to SplitLayout.KEY }
        } else {
            SplitLayout.packRight(rightWidths, SplitLayout.rightEdge(indent))
        }
        val slots = leftSlots + rightSlots
        return anchoredRow(
            left + right,
            slots.map { it.first },
            slots.map { it.second },
            splitAt = left.size,
        )
    }

    private fun anchoredRow(
        keys: List<KeySpec>,
        xs: List<Float>,
        ws: List<Float>,
        splitAt: Int,
    ) = KeyRow(keys = keys, splitAt = splitAt, splitX = xs, splitW = ws)

    /**
     * Digits only. Four columns keep the grid even: delete stays at the top right,
     * minus and the decimal point take that column when the field asks for them,
     * and zero sits under 2. Nothing on this pad changes keyboard.
     */
    private fun number(enter: EnterChoice, pad: NumberPad): List<KeyRow> {
        fun digit(value: Char) = KeySpec(value.toString(), KeyAction.Character(value))
        val delete = deleteKey().copy(weight = 1f)
        return listOf(
            KeyRow(listOf(digit('1'), digit('2'), digit('3'), delete)),
            KeyRow(
                keys = listOf(digit('4'), digit('5'), digit('6')) +
                    if (pad.signed) listOf(digit('-')) else emptyList(),
                trailing = if (pad.signed) 0f else 1f,
            ),
            KeyRow(
                keys = listOf(digit('7'), digit('8'), digit('9')) +
                    if (pad.decimal) listOf(digit('.')) else emptyList(),
                trailing = if (pad.decimal) 0f else 1f,
            ),
            KeyRow(listOf(digit('0')), leading = 1f, trailing = 2f),
            KeyRow(listOf(enterKey(enter, 4f))),
        )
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
        // Computer mode: m flicked down-left types a comma (the dedicated comma
        // key becomes the emoji keyboard switch).
        val extra = if (computerKeys && label[0].lowercaseChar() == 'm') {
            mapOf(SwipeDirection.DOWN_LEFT to KeyAction.Punctuation(","))
        } else {
            emptyMap()
        }
        return KeySpec(label, KeyAction.Character(label[0]), swipes = swipes, extraSwipes = extra)
    }

    private fun latinCtrlKey() = KeySpec(
        label = "Ctrl",
        action = KeyAction.Computer(ComputerKey.CTRL),
        weight = 1.35f,
        role = KeyRole.MODIFIER,
        holdKey = ComputerKey.CTRL,
    )

    /**
     * The language key. A tap switches to zhuyin. Fn is the down-right swipe,
     * and holding that swipe locks it the way Alt locks from the up-left swipe.
     */
    private fun latinLanguageKey() = KeySpec(
        label = "",
        action = KeyAction.SetMode(KeyboardMode.ZHUYIN),
        weight = 1.15f,
        role = KeyRole.ACTION,
        icon = KeyIcon.GLOBE,
        secondary = KeyAction.NextInputMethod,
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
            KeySpec(shown.toString(), KeyAction.Character(shown), swipes = swipes)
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

    private fun space() = KeySpec("空格", KeyAction.Space, weight = 4f, role = KeyRole.SPACE)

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

    /** Emoji around the emoji key. A tap sends [EMOJI_TAP]. */
    private val EMOJI_SWIPES: Map<SwipeDirection, String> = mapOf(
        SwipeDirection.UP to "😂",
        SwipeDirection.UP_RIGHT to "😊",
        SwipeDirection.RIGHT to "😍",
        SwipeDirection.DOWN_RIGHT to "😎",
        SwipeDirection.DOWN to "😭",
        SwipeDirection.DOWN_LEFT to "🙏",
        SwipeDirection.LEFT to "👍",
        SwipeDirection.UP_LEFT to "❤",
    )

    private const val EMOJI_TAP = "😀"

    /**
     * The emoji key on the English bottom row. A tap commits 😀 and each swipe
     * direction commits the emoji drawn in that corner. The comma this key
     * replaced lives on the period key as the upper-left flick. The computer-key
     * layout keeps its comma, because that key carries grave and meta swipes there.
     */
    private fun emojiKey(): KeySpec = KeySpec(
        label = EMOJI_TAP,
        action = KeyAction.SetMode(KeyboardMode.EMOJI),
    )
}

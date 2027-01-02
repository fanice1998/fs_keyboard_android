package com.fskeyboard.ime.settings

import android.content.Context
import com.fskeyboard.ime.candidate.CLIP_SHOW_ALWAYS
import com.fskeyboard.ime.candidate.CLIP_SHOW_CHOICES
import com.fskeyboard.ime.candidate.CLIP_SHOW_DEFAULT_SECONDS
import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.keyboard.ComputerKeyMap
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.glide.GlidePause
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.acceptedImageName
import com.fskeyboard.ime.ui.readStoredAlpha
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.ThemeImage
import com.fskeyboard.ime.ui.ThemeSide
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.pressedFill
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.trade.TradeStrength
import com.fskeyboard.ime.voice.VoiceEngine

/**
 * Keyboard height, symbol width, key feedback, and the last letter keyboard.
 * The values survive process death and reboot, and are cleared only when the app data is removed.
 */
internal class KeyboardPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        NAME,
        Context.MODE_PRIVATE,
    )

    /** What goes with a file that is only on this phone, so it stays out of the backup too. */
    private val here = context.applicationContext.getSharedPreferences("fsownwords", Context.MODE_PRIVATE)

    fun rowHeightDp(): Int = KeyboardHeight.clamp(
        prefs.getInt(KEY_ROW_DP, KeyboardHeight.DEFAULT_ROW_DP),
    )

    fun setRowHeightDp(rowDp: Int, flush: Boolean = false) {
        val editor = prefs.edit().putInt(KEY_ROW_DP, KeyboardHeight.clamp(rowDp))
        if (flush) editor.commit() else editor.apply()
    }

    fun landscapeRowHeightDp(): Int = KeyboardHeight.clampLandscape(
        prefs.getInt(KEY_LANDSCAPE_ROW_DP, KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP),
    )

    fun setLandscapeRowHeightDp(rowDp: Int, flush: Boolean = false) {
        val editor = prefs.edit().putInt(KEY_LANDSCAPE_ROW_DP, KeyboardHeight.clampLandscape(rowDp))
        if (flush) editor.commit() else editor.apply()
    }

    fun voiceEngine(): VoiceEngine = VoiceEngine.of(prefs.getString(KEY_VOICE_ENGINE, null))

    fun setVoiceEngine(engine: VoiceEngine) {
        prefs.edit().putString(KEY_VOICE_ENGINE, engine.id).apply()
    }

    /** Whether the symbol pages opened from zhuyin use full-width Chinese punctuation. */
    fun fullWidthSymbols(): Boolean = prefs.getBoolean(KEY_FULL_WIDTH, true)

    fun setFullWidthSymbols(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FULL_WIDTH, enabled).apply()
    }

    /**
     * Whether zhuyin uses the ten-column computer arrangement.
     * Off keeps the staggered zhuyin rows. Latin does not read this.
     */
    fun zhuyinComputerLayout(): Boolean = prefs.getBoolean(KEY_ZHUYIN_COMPUTER_LAYOUT, false)

    fun setZhuyinComputerLayout(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ZHUYIN_COMPUTER_LAYOUT, enabled).apply()
    }

    /** Whether the Latin keyboard top row has secondary number keys. */
    fun latinTopNumberRow(): Boolean = prefs.getBoolean(KEY_LATIN_TOP_NUMBER_ROW, true)

    fun setLatinTopNumberRow(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LATIN_TOP_NUMBER_ROW, enabled).apply()
    }

    /** Whether a swipe on an English letter sends the computer key assigned to that direction. */
    fun computerKeys(): Boolean = prefs.getBoolean(KEY_COMPUTER_KEYS, false)

    fun setComputerKeys(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMPUTER_KEYS, enabled).apply()
    }

    /**
     * Swipe assignments for the English computer keys.
     * A missing preference keeps the built-in upward map. An empty string is a map the user cleared.
     */
    fun computerKeyMap(): ComputerKeyMap {
        if (!prefs.contains(KEY_COMPUTER_KEY_MAP)) return ComputerKeyMap.DEFAULT
        return ComputerKeyMap.ensuringGrave(
            ComputerKeyMap.decode(prefs.getString(KEY_COMPUTER_KEY_MAP, "").orEmpty()),
        )
    }

    fun setComputerKeyMap(map: ComputerKeyMap) {
        prefs.edit().putString(KEY_COMPUTER_KEY_MAP, map.encode()).apply()
    }

    /** The kinds of work whose words count beside the everyday ones. None until the user turns one on. */
    fun trades(): Set<Trade> = Trade.entries.filterTo(LinkedHashSet()) { prefs.getBoolean(KEY_TRADE_ON + it.id, false) }

    fun setTrade(trade: Trade, on: Boolean) {
        prefs.edit().putBoolean(KEY_TRADE_ON + trade.id, on).apply()
    }

    fun tradeStrength(trade: Trade): TradeStrength {
        val stored = prefs.getString(KEY_TRADE_STRENGTH + trade.id, null)
        return TradeStrength.entries.firstOrNull { it.name == stored } ?: TradeStrength.NORMAL
    }

    fun setTradeStrength(trade: Trade, strength: TradeStrength) {
        prefs.edit().putString(KEY_TRADE_STRENGTH + trade.id, strength.name).apply()
    }

    /** The name of the file the user's own words came from, or null without one, see OwnWords. */
    fun ownWordsName(): String? = here.getString(KEY_OWN_NAME, null)

    fun ownWordsCount(): Int = here.getInt(KEY_OWN_COUNT, 0)

    /** Another file came, or none is left. */
    fun setOwnWords(name: String?, count: Int) {
        here.edit().putString(KEY_OWN_NAME, name).putInt(KEY_OWN_COUNT, count).putBoolean(KEY_OWN_ON, name != null).apply()
        noteOwnWords()
    }

    fun ownWordsOn(): Boolean = here.getBoolean(KEY_OWN_ON, false)

    fun setOwnWordsOn(on: Boolean) {
        here.edit().putBoolean(KEY_OWN_ON, on).apply()
        noteOwnWords()
    }

    /** The engine listens to the settings that start with [KEY_TRADE]. */
    private fun noteOwnWords() = prefs.edit().putLong(KEY_TRADE_OWN_CHANGED, System.nanoTime()).apply()

    /** Whether the page to try the trades on has opened by itself. It does so once. */
    fun tradesShown(): Boolean = prefs.getBoolean(KEY_TRADES_SHOWN, false)

    fun noteTradesShown() {
        prefs.edit().putBoolean(KEY_TRADES_SHOWN, true).apply()
    }

    /** Whether this month's words of the trades are downloaded, see TradeUpdates. */
    fun updatesTrades(): Boolean = prefs.getBoolean(KEY_UPDATES_TRADES, true)

    fun setUpdatesTrades(on: Boolean) {
        prefs.edit().putBoolean(KEY_UPDATES_TRADES, on).apply()
    }

    /** Whether to ask about a trade that is off when its words are typed often, see TradeAsking. */
    fun asksAboutTrades(): Boolean = prefs.getBoolean(KEY_ASKS_ABOUT_TRADES, true)

    fun setAsksAboutTrades(on: Boolean) {
        prefs.edit().putBoolean(KEY_ASKS_ABOUT_TRADES, on).apply()
    }

    fun tradesAskedAbout(): Set<Trade> = Trade.entries.filterTo(LinkedHashSet()) { prefs.getBoolean(KEY_ASKED_ABOUT_TRADE + it.id, false) }

    /** The day, since 1970, of the last question. */
    fun tradesAskedOn(): Long = prefs.getLong(KEY_ASKED_ABOUT_TRADES_ON, Long.MIN_VALUE / 2)

    fun noteTradeAskedAbout(trade: Trade, day: Long) {
        prefs.edit().putBoolean(KEY_ASKED_ABOUT_TRADE + trade.id, true).putLong(KEY_ASKED_ABOUT_TRADES_ON, day).apply()
    }

    /** Tells [listener] of every change. Preferences hold it weakly, so the caller keeps it. */
    fun watch(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Whether the list of new words is downloaded and used, see docs/new-words.md. */
    fun newWordsEnabled(): Boolean = prefs.getBoolean(KEY_NEW_WORDS, true)

    fun setNewWordsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NEW_WORDS, enabled).apply()
    }

    /** Whether 會意 orders the words offered after a finished text by the text in front. */
    fun nextWordsByContext(): Boolean = prefs.getBoolean(KEY_NEXT_WORDS_BY_CONTEXT, false)

    fun setNextWordsByContext(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NEXT_WORDS_BY_CONTEXT, enabled).apply()
    }

    /** Whether a finger that glides over the zhuyin keys writes words. */
    fun glideZhuyin(): Boolean = prefs.getBoolean(KEY_GLIDE_ZHUYIN, false)

    fun setGlideZhuyin(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GLIDE_ZHUYIN, enabled).apply()
    }

    /** The same for English. It has no effect while [computerKeys] is on: there a swipe already means something. */
    fun glideEnglish(): Boolean = prefs.getBoolean(KEY_GLIDE_ENGLISH, false)

    fun setGlideEnglish(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GLIDE_ENGLISH, enabled).apply()
    }

    /** How long a gliding finger rests to end a syllable. */
    fun glidePause(): GlidePause = GlidePause.of(prefs.getString(KEY_GLIDE_PAUSE, null))

    fun setGlidePause(pause: GlidePause) {
        prefs.edit().putString(KEY_GLIDE_PAUSE, pause.id).apply()
    }

    /** Whether a line follows the gliding finger. */
    fun glideTrail(): Boolean = prefs.getBoolean(KEY_GLIDE_TRAIL, true)

    fun setGlideTrail(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GLIDE_TRAIL, enabled).apply()
    }

    /** The picked interface language as a tag, or null for the phone's. Read before Android 13 only. */
    fun interfaceLanguage(): String? = prefs.getString(KEY_INTERFACE_LANGUAGE, null)

    /** Written at once, as the screen is built again right after. */
    fun setInterfaceLanguage(tag: String?) {
        prefs.edit().putString(KEY_INTERFACE_LANGUAGE, tag).commit()
    }

    /** Whether key presses produce haptic vibration feedback. */
    fun vibrationEnabled(): Boolean = prefs.getBoolean(KEY_VIBRATION, true)

    fun setVibrationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATION, enabled).apply()
    }

    /** Key-tap strength from 0 to 100. 60 is the lighter click used before the slider. */
    fun vibrationScale(): Int = prefs.getInt(KEY_VIBRATION_SCALE, VIBRATION_SCALE_DEFAULT)
        .coerceIn(0, VIBRATION_SCALE_MAX)

    fun setVibrationScale(percent: Int, flush: Boolean = false) {
        val editor = prefs.edit().putInt(
            KEY_VIBRATION_SCALE,
            percent.coerceIn(0, VIBRATION_SCALE_MAX),
        )
        if (flush) editor.commit() else editor.apply()
    }

    /** Whether a press floats the key's label above the key. On unless the user turns it off. */
    fun keyPreviewEnabled(): Boolean = prefs.getBoolean(KEY_PREVIEW, true)

    fun setKeyPreviewEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREVIEW, enabled).apply()
    }

    /** Paper unless the stored id is the ink theme. */
    fun keyboardTheme(): KeyboardTheme = KeyboardTheme.of(prefs.getString(KEY_THEME, null))

    fun setKeyboardTheme(theme: KeyboardTheme) {
        if (prefs.getString(KEY_THEME, null) == theme.id) return
        val editor = prefs.edit().putString(KEY_THEME, theme.id)
        if (hasThemeSpec()) {
            // Colors the user picked stay. Colors still on the old base follow the new one.
            editor.putString(KEY_THEME_SPEC, themeSpec().rebase(keyboardTheme(), theme).encode())
        }
        editor.apply()
    }

    /** The latest day the daily picture was drawn for, or null before the first time. Not part of a theme. */
    fun dailyImageDay(): Long? = if (prefs.contains(KEY_DAILY_IMAGE_DAY)) prefs.getLong(KEY_DAILY_IMAGE_DAY, 0L) else null

    fun setDailyImageDay(day: Long) {
        prefs.edit().putLong(KEY_DAILY_IMAGE_DAY, day).apply()
    }

    fun hasThemeSpec(): Boolean = prefs.contains(KEY_THEME_SPEC)

    /**
     * The one stored theme. Without it, the old theme id and override keys give the same picture.
     * Unreadable content is treated as absent.
     */
    fun themeSpec(): ThemeSpec {
        ThemeSpec.decode(prefs.getString(KEY_THEME_SPEC, null))?.let { return it }
        return ThemeSpec.fromLegacy(keyboardTheme(), appearance())
    }

    fun setThemeSpec(spec: ThemeSpec, flush: Boolean = false) {
        val editor = prefs.edit().putString(KEY_THEME_SPEC, spec.encode())
        if (flush) editor.commit() else editor.apply()
    }

    /** Back to the selected paper or ink theme. The old override keys go too, so they cannot return. */
    fun resetThemeSpec(flush: Boolean = false) {
        val editor = prefs.edit()
        for (key in APPEARANCE_KEYS) editor.remove(key)
        editor.putString(KEY_THEME_SPEC, ThemeSpec.of(keyboardTheme()).encode())
        if (flush) editor.commit() else editor.apply()
    }

    private fun editThemeSpec(flush: Boolean, change: (ThemeSpec) -> ThemeSpec) {
        setThemeSpec(change(themeSpec()), flush)
    }

    /** Absent color keys stay null. 0 is a real color, so this cannot use getInt's default. */
    fun appearance(): AppearanceOverrides {
        return AppearanceOverrides(
            backgroundColor = colorOrNull(KEY_BACKGROUND_COLOR),
            keyFill = colorOrNull(KEY_KEY_FILL_COLOR),
            keyBorderEnabled = if (prefs.contains(KEY_KEY_BORDER_ENABLED)) {
                prefs.getBoolean(KEY_KEY_BORDER_ENABLED, false)
            } else {
                null
            },
            keyBorderColor = colorOrNull(KEY_KEY_BORDER_COLOR),
            keyLabelColor = colorOrNull(KEY_KEY_LABEL_COLOR),
            alphaPercent = readStoredAlpha(prefs.contains(KEY_ALPHA), prefs.getInt(KEY_ALPHA, 0)),
            animation = if (prefs.contains(KEY_ANIMATION)) {
                KeyAnimation.of(prefs.getString(KEY_ANIMATION, null))
            } else {
                null
            },
            imageName = acceptedImageName(
                if (prefs.contains(KEY_BACKGROUND_IMAGE)) prefs.getString(KEY_BACKGROUND_IMAGE, null) else null,
            ),
            candidateBar = colorOrNull(KEY_CANDIDATE_BAR),
            candidateSelected = colorOrNull(KEY_CANDIDATE_SELECTED),
            candidateUnselected = colorOrNull(KEY_CANDIDATE_UNSELECTED),
            candidateText = colorOrNull(KEY_CANDIDATE_TEXT),
        )
    }

    /** One button changes both the light and the dark side. The editor page will split them later. */
    fun setAppearanceColor(key: String, argb: Int, flush: Boolean = false) {
        if (key !in APPEARANCE_COLOR_KEYS) return
        val color = argb or 0xFF000000.toInt()
        editThemeSpec(flush) { spec ->
            val next = spec.copy(light = recolor(spec.light, key, color).following(spec.light), dark = recolor(spec.dark, key, color).following(spec.dark))
            // Without this the picked bar color would stay hidden behind a transparent bar.
            if (key == KEY_CANDIDATE_BAR) next.copy(shape = next.shape.copy(candidateBarOwn = true)) else next
        }
    }

    fun clearAppearance(keys: Collection<String>, flush: Boolean = false) {
        val editor = prefs.edit()
        for (key in keys) {
            if (key !in APPEARANCE_KEYS) continue
            editor.remove(key)
        }
        if (flush) editor.commit() else editor.apply()
    }

    fun setKeyAnimation(animation: KeyAnimation, flush: Boolean = false) {
        editThemeSpec(flush) { it.copy(shape = it.shape.copy(animation = animation)) }
    }

    fun setKeyboardAlpha(percent: Int, flush: Boolean = false) {
        editThemeSpec(flush) { it.copy(shape = it.shape.copy(windowAlphaPercent = percent).clamped()) }
    }

    fun setKeyBorderEnabled(enabled: Boolean, flush: Boolean = false) {
        val style = if (enabled) KeyBorderStyle.FULL else KeyBorderStyle.NONE
        editThemeSpec(flush) { it.copy(shape = it.shape.copy(keyBorderStyle = style)) }
    }

    fun setBackgroundImageName(name: String?, flush: Boolean = false) {
        val accepted = acceptedImageName(name)
        editThemeSpec(flush) { spec ->
            val kind = when {
                accepted != null -> BackgroundKind.IMAGE
                spec.shape.backgroundKind == BackgroundKind.IMAGE -> BackgroundKind.SOLID
                else -> spec.shape.backgroundKind
            }
            // The picked photo is the shared one, so both sides draw it. Colors stay as they are.
            val own = if (accepted != null) ThemeImage() else null
            spec.copy(
                shape = spec.shape.copy(backgroundKind = kind),
                lightImage = own ?: spec.lightImage,
                darkImage = own ?: spec.darkImage,
            )
        }
    }

    /**
     * A new own photo for one side. Only that side's picture is replaced, so a bundled picture on
     * the other side stays. The colors are not touched.
     */
    fun setOwnPhoto(night: Boolean, flush: Boolean = false) {
        editThemeSpec(flush) { spec ->
            val shape = spec.shape.copy(backgroundKind = BackgroundKind.IMAGE)
            if (night) spec.copy(shape = shape, darkImage = ThemeImage()) else spec.copy(shape = shape, lightImage = ThemeImage())
        }
    }

    private fun recolor(side: ThemeSide, key: String, color: Int): ThemeSide = when (key) {
        KEY_BACKGROUND_COLOR -> side.copy(background = color, backgroundEnd = color)
        KEY_KEY_FILL_COLOR -> side.copy(
            key = color,
            keyAction = color,
            keyPressed = pressedFill(color),
            candidatePressed = pressedFill(side.candidateUnselected),
        )
        KEY_KEY_BORDER_COLOR -> side.copy(keyBorder = color)
        KEY_KEY_LABEL_COLOR -> side.copy(label = color, spaceLabel = color)
        KEY_CANDIDATE_BAR -> side.copy(candidateBar = color)
        KEY_CANDIDATE_SELECTED -> side.copy(
            candidateSelected = color,
            candidatePressed = pressedFill(side.candidateUnselected),
        )
        KEY_CANDIDATE_UNSELECTED -> side.copy(
            candidateUnselected = color,
            candidatePressed = pressedFill(color),
        )
        KEY_CANDIDATE_TEXT -> side.copy(candidateText = color)
        else -> side
    }

    private fun colorOrNull(key: String): Int? {
        if (!prefs.contains(key)) return null
        return prefs.getInt(key, 0) or 0xFF000000.toInt()
    }

    /**
     * Whether a remembered word that has been offered twenty times without being
     * chosen is dropped. On unless the user turns it off.
     */
    fun forgetUnusedPredictions(): Boolean = prefs.getBoolean(KEY_FORGET_UNUSED, true)

    fun setForgetUnusedPredictions(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORGET_UNUSED, enabled).apply()
    }

    /**
     * Whether the candidate row offers an extracted one-time passcode chip
     * when the clipboard holds an SMS/email with a code. On by default.
     */
    fun zhuyinCorrectionEnabled(): Boolean = prefs.getBoolean(KEY_ZHUYIN_CORRECTION, true)

    fun setZhuyinCorrectionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ZHUYIN_CORRECTION, enabled).apply()
    }

    /** Layer 2: quietly widen the keys that can continue the open syllable. On by default. */
    fun senseByContextEnabled(): Boolean = prefs.getBoolean(KEY_SENSE_BY_CONTEXT, true)

    fun setSenseByContextEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SENSE_BY_CONTEXT, enabled).apply()
    }

    /** Layer 3: keep a local record of where the finger lands on zhuyin keys. On by default; never uploaded. */
    fun touchLogEnabled(): Boolean = prefs.getBoolean(KEY_TOUCH_LOG, true)

    fun setTouchLogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TOUCH_LOG, enabled).apply()
    }

    /** Counts how often settings cleared [part] of what was learned, so a running keyboard drops its copy too. */
    fun learnedClearCount(part: LearnedPart): Int = prefs.getInt(KEY_LEARNED_CLEARS + part.name, 0)

    fun noteLearnedCleared(part: LearnedPart) {
        prefs.edit().putInt(KEY_LEARNED_CLEARS + part.name, learnedClearCount(part) + 1).apply()
    }

    /** Counts how often settings cleared the touch record, so the keyboard drops its copy too. */
    fun touchLogClearCount(): Int = prefs.getInt(KEY_TOUCH_LOG_CLEARS, 0)

    fun noteTouchLogCleared() {
        prefs.edit().putInt(KEY_TOUCH_LOG_CLEARS, touchLogClearCount() + 1).apply()
    }

    /** The selection record for training the select model. Off by default; never uploaded. */
    fun selectionLogEnabled(): Boolean = prefs.getBoolean(KEY_SELECTION_LOG, false)

    fun setSelectionLogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SELECTION_LOG, enabled).apply()
    }

    /** Counts how often settings cleared the selection record, so the keyboard drops its copy too. */
    fun selectionLogClearCount(): Int = prefs.getInt(KEY_SELECTION_LOG_CLEARS, 0)

    fun noteSelectionLogCleared() {
        prefs.edit().putInt(KEY_SELECTION_LOG_CLEARS, selectionLogClearCount() + 1).apply()
    }

    /** The delete record for finding why a delete did nothing. Off by default; never uploaded. */
    fun deleteLogEnabled(): Boolean = prefs.getBoolean(KEY_DELETE_LOG, false)

    fun setDeleteLogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DELETE_LOG, enabled).apply()
    }

    fun gestureLogEnabled(): Boolean = prefs.getBoolean(KEY_GESTURE_LOG, false)

    fun setGestureLogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GESTURE_LOG, enabled).apply()
    }

    fun gestureLogClearCount(): Int = prefs.getInt(KEY_GESTURE_LOG_CLEARS, 0)

    fun noteGestureLogCleared() {
        prefs.edit().putInt(KEY_GESTURE_LOG_CLEARS, gestureLogClearCount() + 1).apply()
    }

    fun deleteLogClearCount(): Int = prefs.getInt(KEY_DELETE_LOG_CLEARS, 0)

    fun noteDeleteLogCleared() {
        prefs.edit().putInt(KEY_DELETE_LOG_CLEARS, deleteLogClearCount() + 1).apply()
    }

    /** Handwriting is one of the keyboards to switch between. */
    fun handwritingEnabled(): Boolean = prefs.getBoolean(KEY_HANDWRITING, true)

    fun setHandwritingEnabled(enabled: Boolean) {
        // The pen used to follow this switch. Write down what it was before the two part.
        val edit = prefs.edit().putBoolean(KEY_PEN_WRITING, penWritingEnabled()).putBoolean(KEY_HANDWRITING, enabled)
        if (!enabled) edit.putBoolean(KEY_HANDWRITING_CHOSEN, false)
        edit.apply()
    }

    /**
     * Writing with the pen: straight into a text field, and the side button that opens the
     * handwriting keyboard. Until it is set it has the value of the switch that covered both.
     */
    fun penWritingEnabled(): Boolean = prefs.getBoolean(KEY_PEN_WRITING, handwritingEnabled())

    fun setPenWritingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PEN_WRITING, enabled).apply()
    }

    /** The keyboard the user switched to is handwriting, so the next field opens on it. */
    fun handwritingChosen(): Boolean = prefs.getBoolean(KEY_HANDWRITING_CHOSEN, false)

    fun setHandwritingChosen(chosen: Boolean) {
        prefs.edit().putBoolean(KEY_HANDWRITING_CHOSEN, chosen).apply()
    }

    /**
     * An app update makes the system drop the handwriting entry and fall back to zhuyin. That is
     * not the user's pick, so what we saw before the update no longer counts. True the first time
     * after one.
     */
    fun noteAppUpdate(updatedAt: Long): Boolean {
        if (prefs.getLong(KEY_HANDWRITING_APP_UPDATE, 0L) == updatedAt) return false
        prefs.edit().putLong(KEY_HANDWRITING_APP_UPDATE, updatedAt).putBoolean(KEY_HANDWRITING_SUBTYPE_SEEN, false).apply()
        return true
    }

    /** Whether the system's current subtype was handwriting when we last looked. */
    fun handwritingSubtypeSeen(): Boolean = prefs.getBoolean(KEY_HANDWRITING_SUBTYPE_SEEN, false)

    fun setHandwritingSubtypeSeen(seen: Boolean) {
        prefs.edit().putBoolean(KEY_HANDWRITING_SUBTYPE_SEEN, seen).apply()
    }

    /** False after the user deleted the English model, so the panel does not fetch it again. */
    fun handwritingEnglishEnabled(): Boolean = prefs.getBoolean(KEY_HANDWRITING_ENGLISH, true)

    fun setHandwritingEnglishEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HANDWRITING_ENGLISH, enabled).apply()
    }

    /** Shows both models' raw candidates above the panel. */
    fun handwritingDebugEnabled(): Boolean = prefs.getBoolean(KEY_HANDWRITING_DEBUG, false)

    fun setHandwritingDebugEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HANDWRITING_DEBUG, enabled).apply()
    }

    /** API 34+: a pen tap on a field opens the handwriting panel instead of the zhuyin keys. */
    fun penAutoPanelEnabled(): Boolean = prefs.getBoolean(KEY_PEN_AUTO_PANEL, false)

    fun setPenAutoPanelEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PEN_AUTO_PANEL, enabled).apply()
    }

    fun otpDetectionEnabled(): Boolean = prefs.getBoolean(KEY_OTP_DETECTION, true)

    fun setOtpDetectionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OTP_DETECTION, enabled).apply()
    }

    /** Reads codes from Gmail notifications. Off until the user turns it on. */
    fun mailOtpEnabled(): Boolean = prefs.getBoolean(KEY_MAIL_OTP, false)

    fun setMailOtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MAIL_OTP, enabled).apply()
    }

    /** How long the clipboard chip is offered after a copy. [CLIP_SHOW_ALWAYS] has no limit. */
    fun clipShowSeconds(): Int = prefs.getInt(KEY_CLIP_SHOW_SECONDS, CLIP_SHOW_DEFAULT_SECONDS)
        .takeIf { it in CLIP_SHOW_CHOICES } ?: CLIP_SHOW_DEFAULT_SECONDS

    fun setClipShowSeconds(seconds: Int) {
        if (seconds !in CLIP_SHOW_CHOICES) return
        prefs.edit().putInt(KEY_CLIP_SHOW_SECONDS, seconds).apply()
    }

    fun clipShowMillis(): Long? = clipShowSeconds().takeIf { it != CLIP_SHOW_ALWAYS }?.let { it * 1000L }

    /**
     * The letter keyboard last chosen by the user. Missing or unknown values are zhuyin.
     * Symbol pages are not stored. An email field must not call [setLetterMode].
     */
    fun letterMode(): KeyboardMode {
        return when (prefs.getString(KEY_LETTER_MODE, null)) {
            "latin" -> KeyboardMode.LATIN
            else -> KeyboardMode.ZHUYIN
        }
    }

    fun setLetterMode(mode: KeyboardMode) {
        if (!mode.isLetters) return
        val name = if (mode == KeyboardMode.LATIN) "latin" else "zhuyin"
        if (prefs.getString(KEY_LETTER_MODE, null) == name) return
        prefs.edit().putString(KEY_LETTER_MODE, name).apply()
    }

    companion object {
        /** The file every keyboard setting is stored in. */
        const val NAME = "fskeyboard"
        const val KEY_ROW_DP = "keyboard_row_height_dp"
        const val KEY_LANDSCAPE_ROW_DP = "keyboard_landscape_row_height_dp"
        const val KEY_FULL_WIDTH = "zhuyin_full_width_symbols"
        const val KEY_ZHUYIN_COMPUTER_LAYOUT = "zhuyin_computer_layout"
        const val KEY_LATIN_TOP_NUMBER_ROW = "latin_top_number_row"
        const val KEY_COMPUTER_KEYS = "latin_computer_keys"
        const val KEY_COMPUTER_KEY_MAP = "latin_computer_key_map"
        const val KEY_NEW_WORDS = "new_words_daily"
        const val KEY_NEXT_WORDS_BY_CONTEXT = "next_words_by_context"
        const val KEY_GLIDE_ZHUYIN = "glide_typing_zhuyin"
        const val KEY_GLIDE_ENGLISH = "glide_typing_english"
        const val KEY_GLIDE_PAUSE = "glide_typing_pause"
        const val KEY_GLIDE_TRAIL = "glide_typing_trail"
        const val KEY_VIBRATION = "keyboard_vibration_enabled"
        const val KEY_VIBRATION_SCALE = "keyboard_vibration_scale"
        const val VIBRATION_SCALE_MAX = 100
        const val VIBRATION_SCALE_DEFAULT = 60
        const val KEY_PREVIEW = "key_preview_enabled"
        /** Every key that changes which trade words count starts with this. */
        const val KEY_TRADE = "trade_"
        const val KEY_TRADE_ON = "trade_on_"
        const val KEY_TRADE_STRENGTH = "trade_strength_"
        const val KEY_TRADE_OWN_CHANGED = "trade_own_changed"
        private const val KEY_OWN_NAME = "own_words_name"
        private const val KEY_OWN_COUNT = "own_words_count"
        private const val KEY_OWN_ON = "own_words_on"
        const val KEY_TRADES_SHOWN = "tried_trades"
        const val KEY_UPDATES_TRADES = "updates_trades"
        const val KEY_ASKS_ABOUT_TRADES = "asks_about_trades"
        const val KEY_ASKED_ABOUT_TRADE = "asked_about_trade_"
        const val KEY_ASKED_ABOUT_TRADES_ON = "asked_about_trades_on"
        const val KEY_THEME = "keyboard_theme"
        const val KEY_THEME_SPEC = ThemeSpec.PREF_KEY
        const val KEY_DAILY_IMAGE_DAY = "theme_daily_image_day"
        const val KEY_FORGET_UNUSED = "forget_unused_predictions"
        const val KEY_ZHUYIN_CORRECTION = "zhuyin_correction_enabled"
        const val KEY_SENSE_BY_CONTEXT = "zhuyin_sense_by_context"
        const val KEY_TOUCH_LOG = "zhuyin_touch_log"
        const val KEY_LEARNED_CLEARS = "learned_clears_"
        const val KEY_TOUCH_LOG_CLEARS = "zhuyin_touch_log_clears"
        const val KEY_SELECTION_LOG = "selection_log_enabled"
        const val KEY_SELECTION_LOG_CLEARS = "selection_log_clears"
        const val KEY_DELETE_LOG = "delete_log_enabled"
        const val KEY_DELETE_LOG_CLEARS = "delete_log_clears"
        const val KEY_GESTURE_LOG = "gesture_log_enabled"
        const val KEY_GESTURE_LOG_CLEARS = "gesture_log_clears"
        const val KEY_OTP_DETECTION = "otp_detection_enabled"
        const val KEY_MAIL_OTP = "mail_otp_enabled"
        const val KEY_CLIP_SHOW_SECONDS = "clipboard_show_seconds"
        const val KEY_VOICE_ENGINE = "voice_engine"
        const val KEY_HANDWRITING = "handwriting_enabled"
        const val KEY_PEN_WRITING = "pen_writing_enabled"
        const val KEY_HANDWRITING_CHOSEN = "handwriting_chosen"
        const val KEY_HANDWRITING_SUBTYPE_SEEN = "handwriting_subtype_seen"
        const val KEY_HANDWRITING_APP_UPDATE = "handwriting_app_update"
        const val KEY_HANDWRITING_ENGLISH = "handwriting_english_enabled"
        const val KEY_HANDWRITING_DEBUG = "handwriting_debug"
        const val KEY_PEN_AUTO_PANEL = "pen_auto_panel"
        const val KEY_LETTER_MODE = "letter_mode"
        const val KEY_BACKGROUND_COLOR = "keyboard_background_color"
        const val KEY_KEY_FILL_COLOR = "keyboard_key_fill_color"
        const val KEY_KEY_BORDER_ENABLED = "keyboard_key_border_enabled"
        const val KEY_KEY_BORDER_COLOR = "keyboard_key_border_color"
        const val KEY_KEY_LABEL_COLOR = "keyboard_key_label_color"
        const val KEY_ALPHA = "keyboard_alpha"
        const val KEY_ANIMATION = "keyboard_key_animation"
        const val KEY_BACKGROUND_IMAGE = "keyboard_background_image"
        const val KEY_CANDIDATE_BAR = "candidate_bar_color"
        const val KEY_CANDIDATE_SELECTED = "candidate_selected_color"
        const val KEY_CANDIDATE_UNSELECTED = "candidate_unselected_color"
        const val KEY_INTERFACE_LANGUAGE = "interface_language"
        const val KEY_CANDIDATE_TEXT = "candidate_text_color"

        val APPEARANCE_COLOR_KEYS = setOf(
            KEY_BACKGROUND_COLOR,
            KEY_KEY_FILL_COLOR,
            KEY_KEY_BORDER_COLOR,
            KEY_KEY_LABEL_COLOR,
            KEY_CANDIDATE_BAR,
            KEY_CANDIDATE_SELECTED,
            KEY_CANDIDATE_UNSELECTED,
            KEY_CANDIDATE_TEXT,
        )

        val APPEARANCE_KEYS = APPEARANCE_COLOR_KEYS + setOf(
            KEY_KEY_BORDER_ENABLED,
            KEY_ALPHA,
            KEY_ANIMATION,
            KEY_BACKGROUND_IMAGE,
        )
    }
}

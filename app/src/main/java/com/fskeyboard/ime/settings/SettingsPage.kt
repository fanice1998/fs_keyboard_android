package com.fskeyboard.ime.settings

/** The pages of the settings navigation. ROOT is the top-level menu. */
internal enum class SettingsPage {
    ROOT,
    APPEARANCE,

    /** The themes and pets that are sold, opened from [APPEARANCE]. Only in builds that have some. */
    SHOP,

    /** One of them, picked on [SHOP]. */
    SHOP_ITEM,

    /** What was bought. */
    SHOP_MINE,
    KEYBOARD,
    DIRECTIONS,

    /** The theme editor again, opened on its feel tab. */
    FEEL,
    /** Which words are offered, and how slips are put right. */
    PICK,

    /** The kinds of work whose words count, opened from [PICK]. */
    TRADES,

    /** One of them, picked on [TRADES]. */
    TRADE,

    /** Where their lists come from. */
    TRADE_SOURCES,

    /** A list of the user's own. */
    OWN_WORDS,

    /** Typing with the kinds of work on and off, to feel what they change. */
    TRY_TRADES,

    /** Fewer taps: the clipboard, codes and the swipe shortcuts. */
    QUICK,
    PEN,

    /** Who turns speech into text, and the offline model. */
    VOICE,
    GESTURES,
    LANGUAGE,
    /** What the keyboard remembers, and the records. */
    RECORDS,

    /** The privacy text, opened from [RECORDS]. */
    PRIVACY,
    ABOUT,
    LICENCES,

    /** One licence in full, picked on [LICENCES]. */
    LICENCE_TEXT,
}

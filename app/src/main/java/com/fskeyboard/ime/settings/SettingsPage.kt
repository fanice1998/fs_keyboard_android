package com.fskeyboard.ime.settings

/** The pages of the settings navigation. ROOT is the top-level menu. */
internal enum class SettingsPage {
    ROOT,
    APPEARANCE,
    KEYBOARD,
    DIRECTIONS,

    /** The theme editor again, opened on its feel tab. */
    FEEL,
    /** Which words are offered, and how slips are put right. */
    PICK,

    /** Fewer taps: the clipboard, codes and the swipe shortcuts. */
    QUICK,
    PEN,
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

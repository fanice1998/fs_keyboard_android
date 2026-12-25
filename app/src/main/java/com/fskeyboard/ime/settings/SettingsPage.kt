package com.fskeyboard.ime.settings

/** The pages of the settings navigation. ROOT is the top-level menu. */
internal enum class SettingsPage {
    ROOT,
    APPEARANCE,
    KEYBOARD,
    DIRECTIONS,

    /** The theme editor again, opened on its feel tab. */
    FEEL,
    INPUT,
    PEN,
    GESTURES,
    LANGUAGE,
    SYSTEM,
    PRIVACY,
    LICENCES,

    /** One licence in full, picked on [LICENCES]. */
    LICENCE_TEXT,
    LOG,
}

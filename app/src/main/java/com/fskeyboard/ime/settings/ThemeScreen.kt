package com.fskeyboard.ime.settings

import android.app.Activity
import android.net.Uri
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.dp

/** The page around the theme editor. The feel page is the same editor, with only the feel rows. */
internal class ThemeScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    photoRequestCode: Int,
    openShop: (Boolean) -> Unit = {},
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.LOOK, R.id.page_appearance, onBack)
    private val undo = SettingsKit.iconButton(activity, R.id.theme_undo, R.drawable.settings_ic_undo, s(R.string.theme_undo))
    private val tools = SettingsKit.line(activity)
    private val host = FrameLayout(activity).apply { id = R.id.theme_editor_host }
    private val editor = ThemeEditorPage(
        activity, prefs, host, undo, tools, photoRequestCode,
        onTitle = { title, asks ->
            view.title = s(title)
            view.asks = if (asks == 0) "" else s(asks)
        },
        openShop = openShop,
    )

    /** Set before the page shows: true opens it with only the feel rows. */
    var feelOnly = false

    /** Where the editor was before the phone was turned. Used once. */
    var savedState: String? = null
    var savedSteps: Any? = null

    init {
        val size = activity.dp(SettingsKit.TARGET_DP)
        view.header.addView(undo, LinearLayout.LayoutParams(size, size))
        view.header.addView(tools)
        view.fill(host)
    }

    override fun onShown() {
        editor.onShown(savedState, savedSteps, if (feelOnly) ThemeTab.FEEL else null)
        savedState = null
        savedSteps = null
    }

    override fun onHidden() = editor.onHidden()

    override fun onResumed() = editor.onResumed()

    fun onPaused() = editor.onPaused()

    override fun release() = editor.release()

    fun onBack(): Boolean = editor.onBack()

    fun saveState(): String = editor.saveState()

    fun keepSteps(): Any = editor.keepSteps()

    fun setTyping(on: Boolean) = editor.setTyping(on)

    fun onPhotoPicked(uri: Uri) = editor.onPhotoPicked(uri)
}

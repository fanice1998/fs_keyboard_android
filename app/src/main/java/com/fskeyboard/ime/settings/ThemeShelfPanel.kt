package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.scene.KeyboardScene
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.ui.BackdropSource
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.SaveResult
import com.fskeyboard.ime.ui.SavedTheme
import com.fskeyboard.ime.ui.ThemeCode
import com.fskeyboard.ime.ui.ThemeCodeResult
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeShelfActions
import com.fskeyboard.ime.ui.ThemeShelfRules
import com.fskeyboard.ime.ui.ThemeShelfStore
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.builtinThemeName
import com.fskeyboard.ime.ui.colorSetName
import com.fskeyboard.ime.ui.dp
import java.io.File
import java.util.IdentityHashMap
import kotlin.random.Random

/** What the editor page gives the panel. Everything else the panel does by itself. */
internal class ThemeShelfHost(
    val activity: Activity,
    val spec: () -> ThemeSpec,
    val night: () -> Boolean,
    /** One undo step: the theme becomes what [change] makes of it. */
    val edit: ((ThemeSpec) -> ThemeSpec) -> Unit,
    /** The list is built again, for a change that is not a change of the theme. */
    val rebuild: () -> Unit,
    /** Everything is shown again, for a photo that changed under the same theme. */
    val refresh: () -> Unit,
    /** [spec] with both sides repaired until they read, picture samples included. */
    val legible: (ThemeSpec) -> ThemeSpec,
    /** Where the picture of the current theme comes from, if there is one. */
    val pictureSource: () -> BackdropSource?,
    val themeColors: () -> List<Int>,
    val released: () -> Boolean,
)

/**
 * The rows of the theme tab: the saved themes, the quick colors and the theme code. The rows are
 * added to a list the page owns, so they are built again whenever the page rebuilds it.
 */
internal class ThemeShelfPanel(private val host: ThemeShelfHost) {
    private val activity = host.activity
    // The picture view is built when the theme tab is first shown, not when the page is made.
    private val thumbnailsLazy = lazy(LazyThreadSafetyMode.NONE) { ThemeThumbnails(activity) }
    private val thumbnails: ThemeThumbnails get() = thumbnailsLazy.value
    private val store: ThemeShelfStore = ThemeShelfActions.store(activity)

    /** Only one save or restore runs at a time. */
    @Volatile
    private var busy = false

    fun release() {
        if (thumbnailsLazy.isInitialized()) thumbnails.release()
    }

    private fun s(id: Int): String = activity.getString(id)

    private fun toast(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------
    // My themes
    // ---------------------------------------------------------------

    fun addShelf(list: LinearLayout) {
        val saved = store.list()
        list.addView(
            ThemeViews.button(activity, s(R.string.theme_shelf_save)) { saveCurrent() },
            ThemeViews.inset(activity),
        )
        list.addView(
            ThemeViews.heading(activity, activity.getString(R.string.theme_shelf_mine, saved.size, ThemeShelfRules.MAX_SAVED)),
        )
        if (saved.isEmpty()) {
            list.addView(ThemeViews.note(activity, s(R.string.theme_shelf_empty)))
        } else {
            addGrid(list, saved.map { mine(it) })
        }
        list.addView(ThemeViews.heading(activity, s(R.string.theme_shelf_builtin)))
        val builtin = BuiltinTheme.values().map { builtin(it) }
        addGrid(list, builtin)
    }

    /** Every theme on one line, the user's own first. Renaming and deleting are on the page of my themes. */
    fun addStrip(list: LinearLayout) = addLine(list, "themes", store.list().map { mine(it) } + BuiltinTheme.values().map { builtin(it) })

    /** The sets of colors, each shown on the keyboard as it is now. A tap changes the colors and nothing else. */
    fun addColorSets(list: LinearLayout) = addLine(list, "colors", ColorSet.values().map { colorSet(it) })

    /** The themes that draw the whole keyboard and move. Most builds have none. */
    fun addScenes(list: LinearLayout) {
        val on = host.spec().scene
        val open = Scenes.all.filter { Paid.isOpen(it.id) }
        if (open.isEmpty()) return
        addLine(list, "scenes", open.map { scene(Scenes.look(it, on) ?: it) })
        addLooks(list, open.firstOrNull { Scenes.look(it, on) != null } ?: return)
    }

    /** The colors of the scene that is on, under the tiles. */
    private fun addLooks(list: LinearLayout, scene: KeyboardScene) {
        val looks = scene.looks.ifEmpty { return }
        val edge = activity.dp(SettingsKit.EDGE_DP)
        list.addView(
            SettingsSection(activity, activity.getString(R.string.theme_scene_looks, s(scene.title))),
            SettingsKit.fullWidth().apply { setMargins(edge, activity.dp(8), edge, 0) },
        )
        list.addView(
            ThemeViews.chipStrip(activity, looks.map { s(it.name) }, looks.indexOfFirst { it.scene.id == host.spec().scene }) { index ->
                val look = looks[index]
                applyPlain(look.scene.apply(host.spec()), s(look.name))
            },
            SettingsKit.fullWidth().apply { bottomMargin = activity.dp(8) },
        )
    }

    private fun addLine(list: LinearLayout, key: String, tiles: List<Tile>) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dp(SettingsKit.EDGE_DP), 0, activity.dp(SettingsKit.EDGE_DP - 12), 0)
        }
        for (tile in tiles) {
            row.addView(
                tileView(tile, menu = false),
                LinearLayout.LayoutParams(activity.dp(STRIP_TILE_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = activity.dp(12) },
            )
        }
        list.addView(ChipScroller(activity, key).apply { addView(row) })
    }

    /** One tile: a picture, a name, and what a tap and the menu do. */
    private class Tile(
        val name: String,
        val spec: ThemeSpec,
        val photoDir: File?,
        val hasPhoto: Boolean,
        val onTap: () -> Unit,
        /** Null for a theme that cannot be renamed or deleted. */
        val onMenu: (() -> Unit)?,
    )

    private fun mine(theme: SavedTheme): Tile = Tile(
        name = theme.name,
        spec = theme.spec,
        photoDir = if (theme.hasPhoto) store.photoDir(theme.id) else null,
        hasPhoto = theme.hasPhoto,
        onTap = { applySaved(theme) },
        onMenu = { openMenu(theme) },
    )

    private fun builtin(theme: BuiltinTheme): Tile {
        val spec = theme.spec()
        return Tile(
            name = s(builtinThemeName(theme)),
            spec = spec,
            photoDir = null,
            hasPhoto = false,
            onTap = { applyPlain(spec, s(builtinThemeName(theme))) },
            onMenu = null,
        )
    }

    private fun colorSet(set: ColorSet): Tile {
        val spec = ColorSets.apply(host.spec(), set)
        return Tile(
            name = s(colorSetName(set)),
            spec = spec,
            photoDir = null,
            hasPhoto = false,
            onTap = { applyPlain(spec, s(colorSetName(set))) },
            onMenu = null,
        )
    }

    private fun scene(scene: KeyboardScene): Tile {
        val spec = scene.apply(host.spec())
        return Tile(
            name = s(scene.title),
            spec = spec,
            photoDir = null,
            hasPhoto = false,
            onTap = {
                Paid.remember(activity)
                applyPlain(spec, s(scene.title))
            },
            onMenu = null,
        )
    }

    private fun addGrid(list: LinearLayout, tiles: List<Tile>) {
        var row: LinearLayout? = null
        tiles.forEachIndexed { index, tile ->
            if (index % COLUMNS == 0) {
                row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                list.addView(
                    row,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(activity.dp(10), 0, activity.dp(10), 0) },
                )
            }
            row?.addView(
                tileView(tile),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(activity.dp(4), activity.dp(8), activity.dp(4), 0) },
            )
        }
        // An odd last row keeps its tile the same width as the others.
        val last = row
        if (last != null) {
            val missing = (COLUMNS - tiles.size % COLUMNS) % COLUMNS
            repeat(missing) {
                last.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
            }
        }
    }

    private fun tileView(tile: Tile, menu: Boolean = true): View {
        val night = host.night()
        val dir = tile.photoDir ?: appearanceDir(activity)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val current = host.spec() == tile.spec
        val picture = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = ThemeViews.selectedFill(activity, current)
            clipToOutline = true
            foreground = if (current) ThemeViews.ring(activity) else null
        }
        val ready = thumbnails.cached(tile.spec, night, dir)
        if (ready != null) {
            picture.setImageBitmap(ready)
        } else {
            // Drawn one after the other, after the list is on screen, so opening the tab stays quick.
            picture.minimumHeight = activity.dp(THUMB_MIN_HEIGHT_DP)
            picture.post { fill(picture, tile.spec, night, dir) }
        }
        column.addView(picture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val onMenu = if (menu) tile.onMenu else null
        val label = TextView(activity).apply {
            text = tile.name
            textSize = 14f
            toned(TonePart.TEXT) { setTextColor(it.text) }
            if (current) typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = if (onMenu == null) Gravity.CENTER else Gravity.CENTER_VERTICAL
            minHeight = activity.dp(MIN_TARGET_DP)
            maxLines = 2
        }
        val labelRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        labelRow.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onMenu != null) {
            val more = TextView(activity).apply {
                text = "⋮"
                textSize = 20f
                gravity = Gravity.CENTER
                minWidth = activity.dp(MIN_TARGET_DP)
                minHeight = activity.dp(MIN_TARGET_DP)
                isClickable = true
                isFocusable = true
                contentDescription = activity.getString(R.string.theme_shelf_menu, tile.name)
                setOnClickListener { onMenu() }
            }
            labelRow.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        column.addView(labelRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // The whole tile is one button for a screen reader: name, whether it is the one in use, photo.
        column.isClickable = true
        column.isFocusable = true
        ThemeViews.markSelected(column, current)
        column.contentDescription = listOfNotNull(
            tile.name,
            if (current) s(R.string.theme_shelf_current) else null,
            if (tile.hasPhoto) s(R.string.theme_shelf_has_photo) else null,
        ).joinToString(s(R.string.summary_separator))
        column.setOnClickListener { tile.onTap() }
        if (onMenu != null) {
            column.setOnLongClickListener {
                onMenu()
                true
            }
        }
        return column
    }

    private fun fill(picture: ImageView, spec: ThemeSpec, night: Boolean, dir: File) {
        if (host.released()) return
        thumbnails.request(spec, night, dir) { bitmap -> if (bitmap != null) picture.setImageBitmap(bitmap) }
    }

    private fun applyPlain(spec: ThemeSpec, name: String) {
        if (spec == host.spec()) return
        host.edit { spec }
        toast(activity.getString(R.string.theme_shelf_applied, name))
    }

    /** A theme before a photo swap, and the saved theme that keeps the photos it had. */
    private val photosBefore = IdentityHashMap<ThemeSpec, String>()

    fun photoSteps(): Map<ThemeSpec, String> = photosBefore

    /** The steps of the screen that was there before the phone was turned. The keys are the same objects. */
    fun adoptPhotoSteps(steps: Map<ThemeSpec, String>) {
        photosBefore.putAll(steps)
    }

    private fun applySaved(theme: SavedTheme) {
        if (busy) return
        if (!theme.hasPhoto) {
            applyPlain(theme.spec, theme.name)
            return
        }
        busy = true
        val target = appearanceDir(activity)
        val before = host.spec()
        val prefix = s(R.string.theme_shelf_default_name)
        Thread {
            // The photos in use are about to be replaced. A saved theme has to hold them first.
            val kept = store.keepPhotos(before, target, System.currentTimeMillis(), prefix)
            val ok = kept !is SaveResult.Full && kept !is SaveResult.Failed && store.restorePhotos(theme.id, target)
            activity.runOnUiThread {
                busy = false
                if (host.released()) return@runOnUiThread
                if (kept is SaveResult.Full) {
                    toast(s(R.string.theme_shelf_full))
                    return@runOnUiThread
                }
                if (!ok) {
                    toast(s(R.string.theme_shelf_apply_failed))
                    return@runOnUiThread
                }
                val now = host.spec()
                if (now == theme.spec) {
                    // Only the photo is different, so there is no step to undo.
                    host.refresh()
                    toast(activity.getString(R.string.theme_switched, theme.name))
                } else {
                    if (kept is SaveResult.Saved) photosBefore[now] = kept.theme.id
                    host.edit { theme.spec }
                    toast(activity.getString(R.string.theme_shelf_applied, theme.name))
                }
            }
        }.start()
    }

    /** The page is going back to [spec]: the photos it had come back too. */
    fun beforeUndoTo(spec: ThemeSpec) {
        val id = photosBefore.remove(spec) ?: return
        if (!store.restorePhotos(id, appearanceDir(activity))) toast(s(R.string.theme_shelf_apply_failed))
    }

    private fun saveCurrent() {
        if (busy) return
        busy = true
        val spec = host.spec()
        val photos = ThemeShelfActions.photosFor(activity, spec)
        val prefix = s(R.string.theme_shelf_default_name)
        Thread {
            val result = store.save(spec, null, photos, System.currentTimeMillis(), prefix)
            activity.runOnUiThread {
                busy = false
                if (host.released()) return@runOnUiThread
                when (result) {
                    is SaveResult.Saved -> {
                        toast(activity.getString(R.string.theme_shelf_saved, result.theme.name))
                        host.rebuild()
                    }
                    SaveResult.Full -> toast(s(R.string.theme_shelf_full))
                    SaveResult.Failed -> toast(s(R.string.theme_shelf_save_failed))
                }
            }
        }.start()
    }

    private fun openMenu(theme: SavedTheme) {
        val labels = arrayOf(s(R.string.theme_shelf_rename), s(R.string.theme_shelf_delete))
        AlertDialog.Builder(activity)
            .setTitle(theme.name)
            .setItems(labels) { _, which ->
                if (which == 0) askRename(theme) else askDelete(theme)
            }
            .show()
    }

    private fun askRename(theme: SavedTheme) {
        val box = EditText(activity).apply {
            setText(theme.name)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            minimumHeight = activity.dp(MIN_TARGET_DP)
            contentDescription = s(R.string.theme_shelf_rename_title)
            // Twice the limit leaves room for emoji; the store counts characters and cuts the rest.
            filters = arrayOf(InputFilter.LengthFilter(ThemeShelfRules.MAX_NAME * 2))
            setSelection(text.length)
        }
        val holder = LinearLayout(activity).apply {
            setPadding(activity.dp(20), activity.dp(8), activity.dp(20), 0)
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.theme_shelf_rename_title))
            .setView(holder)
            .setPositiveButton(s(R.string.theme_shelf_confirm)) { _, _ ->
                if (store.rename(theme.id, box.text.toString())) host.rebuild()
            }
            .setNegativeButton(s(R.string.theme_shelf_cancel), null)
            .show()
    }

    private fun askDelete(theme: SavedTheme) {
        AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.theme_shelf_delete_ask, theme.name))
            .setPositiveButton(s(R.string.theme_shelf_delete)) { _, _ ->
                store.delete(theme.id)
                host.rebuild()
            }
            .setNegativeButton(s(R.string.theme_shelf_cancel), null)
            .show()
    }

    // ---------------------------------------------------------------
    // Quick colors
    // ---------------------------------------------------------------

    fun addColor(list: LinearLayout) {
        val name = s(R.string.theme_quick_color)
        val start = host.spec().side(host.night()).accent
        list.addView(ThemeViews.note(activity, s(R.string.theme_quick_color_note)))
        list.addView(
            ThemeViews.colorRow(activity, name, start) {
                ThemeColorPicker.show(activity, name, start, host.themeColors()) { picked ->
                    host.edit { host.legible(ThemeEdits.quickColor(it, picked).copy(scene = null)) }
                }
            },
        )
    }

    fun addPicture(list: LinearLayout) {
        list.addView(
            ThemeViews.button(activity, s(R.string.theme_quick_picture)) { colorFromPicture() },
            ThemeViews.inset(activity),
        )
    }

    private fun colorFromPicture() {
        val source = host.pictureSource()
        if (source == null) {
            toast(s(R.string.theme_quick_picture_fail))
            return
        }
        ThemeImageInfo.loadThumbnail(activity, source, PICTURE_EDGE) { bitmap ->
            if (host.released()) return@loadThumbnail
            val color = bitmap?.let { pictureColorOf(it) }
            bitmap?.recycle()
            if (color == null) {
                toast(s(R.string.theme_quick_picture_fail))
            } else {
                host.edit { host.legible(ThemeEdits.quickColor(it, color).copy(scene = null)) }
            }
        }
    }

    private fun pictureColorOf(bitmap: Bitmap): Int? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return ThemeGenerator.pictureColor(pixels)
    }

    fun addRandom(list: LinearLayout) {
        list.addView(
            ThemeViews.button(activity, s(R.string.theme_quick_random)) {
                host.edit { host.legible(ThemeEdits.randomTheme(it, Random(System.nanoTime())).copy(scene = null)) }
            },
            ThemeViews.inset(activity),
        )
    }

    fun addMirror(list: LinearLayout) {
        val night = host.night()
        val label = if (night) s(R.string.theme_quick_mirror_to_light) else s(R.string.theme_quick_mirror_to_dark)
        list.addView(
            ThemeViews.button(activity, label) {
                host.edit { host.legible(ThemeEdits.mirrorSide(it, night)) }
            },
            ThemeViews.inset(activity),
        )
    }

    // ---------------------------------------------------------------
    // Theme code
    // ---------------------------------------------------------------

    fun addCopy(list: LinearLayout) {
        list.addView(ThemeViews.note(activity, s(R.string.theme_share_copy_note)))
        if (ThemeCode.usesOwnPhoto(host.spec())) list.addView(ThemeViews.note(activity, s(R.string.theme_share_photo_note)))
        list.addView(
            ThemeViews.button(activity, s(R.string.theme_share_copy)) {
                val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newPlainText(s(R.string.theme_share_copy), ThemeCode.encode(host.spec())))
                toast(s(R.string.theme_share_copied))
            },
            ThemeViews.inset(activity),
        )
    }

    fun addPaste(list: LinearLayout) {
        list.addView(ThemeViews.heading(activity, s(R.string.theme_share_paste_heading)))
        val box = EditText(activity).apply {
            ThemeViews.dressBox(this)
            hint = s(R.string.theme_share_paste_hint)
            contentDescription = s(R.string.theme_share_paste_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 4
            minimumHeight = activity.dp(MIN_TARGET_DP)
            // A longer text cannot be a code, so there is no use in holding it.
            filters = arrayOf(InputFilter.LengthFilter(ThemeCode.MAX_CODE_CHARS + PASTE_SLACK))
        }
        val error = TextView(activity).apply {
            textSize = 14f
            toned(TonePart.TEXT) { setTextColor(it.danger) }
            setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(8), activity.dp(SettingsKit.ROW_PAD_DP), 0)
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        list.addView(box, ThemeViews.inset(activity, ViewGroup.LayoutParams.MATCH_PARENT, bottom = 0))
        list.addView(error)
        list.addView(
            ThemeViews.button(activity, s(R.string.theme_share_apply)) {
                when (val result = ThemeCode.decode(box.text.toString())) {
                    is ThemeCodeResult.Ok -> {
                        error.visibility = View.GONE
                        host.edit { result.spec }
                        toast(s(R.string.theme_share_applied))
                    }
                    ThemeCodeResult.Invalid -> {
                        error.text = s(R.string.theme_share_invalid)
                        error.visibility = View.VISIBLE
                    }
                }
            },
            ThemeViews.inset(activity),
        )
    }

    private companion object {
        const val COLUMNS = 2
        const val STRIP_TILE_DP = 132
        const val MIN_TARGET_DP = 48
        const val THUMB_MIN_HEIGHT_DP = 90
        const val PICTURE_EDGE = 64
        const val PASTE_SLACK = 2048
    }
}

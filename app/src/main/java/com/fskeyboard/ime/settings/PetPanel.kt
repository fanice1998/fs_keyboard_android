package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.pet.KeyboardPet
import com.fskeyboard.ime.pet.PetGrowth
import com.fskeyboard.ime.pet.PetKeeper
import com.fskeyboard.ime.pet.PetPicture
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.ui.dp
import java.text.NumberFormat

/**
 * The pets on the first page of the look: which one is out, how far it has grown, and what it wears.
 * They are not part of a theme, as a pet stays when the theme changes. Most builds have none.
 */
internal class PetPanel(
    private val activity: Activity,
    private val night: () -> Boolean,
    /** Another pet or another coat was chosen. */
    private val onChanged: () -> Unit,
) {
    private val keeper = PetKeeper(activity)
    private val pictures = HashMap<String, PetPicture>()
    private val drawn = HashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())
    private var released = false

    private fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)

    private fun number(count: Int): String = NumberFormat.getIntegerInstance(activity.resources.configuration.locales[0]).format(count)

    fun add(page: LinearLayout) {
        val out = keeper.pet
        page.addView(ChipScroller(activity, "pets").apply { addView(choices(out)) })
        if (out == null) return
        val edge = activity.dp(SettingsKit.EDGE_DP)
        page.addView(
            SettingsCard(activity).apply {
                addView(growth(out), SettingsKit.fullWidth())
                addView(coats(out), SettingsKit.fullWidth())
                if (out.looks.size > 1) addView(looks(out), SettingsKit.fullWidth())
            },
            SettingsKit.fullWidth().apply { setMargins(edge, activity.dp(4), edge, activity.dp(14)) },
        )
    }

    private fun choices(out: KeyboardPet?): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dp(SettingsKit.EDGE_DP), 0, activity.dp(SettingsKit.EDGE_DP - 12), 0)
        }
        fun put(tile: View) = row.addView(
            tile,
            LinearLayout.LayoutParams(activity.dp(TILE_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = activity.dp(12) },
        )
        put(tile(R.id.pet_none, s(R.string.pet_none), "", null, TILE_DP, TILE_HEIGHT_DP, out == null) { choose(null) })
        for (pet in Pets.all.filter { Paid.isOpen(it.id) }) {
            val portrait = Portrait(pet, PetGrowth.STAGES - 1, keeper.coat(pet), keeper.look(pet))
            val here = out === pet || keeper.hasCome(pet)
            put(
                tile(
                    View.NO_ID, s(pet.title), if (here) "" else s(R.string.pet_comes_at, number(pet.comesAt)),
                    portrait, TILE_DP, TILE_HEIGHT_DP, out === pet, locked = !here,
                    onTap = if (here) ({ choose(pet) }) else null,
                ),
            )
        }
        return row
    }

    private fun growth(pet: KeyboardPet): View = SettingsKit.column(activity).apply {
        val count = keeper.count(pet)
        val stage = PetGrowth.stageOf(count)
        val far = if (stage < PetGrowth.STAGES - 1) {
            val missing = number(PetGrowth.stageAt(stage + 1) - count)
            activity.resources.getQuantityString(R.plurals.pet_growing, count, number(count), missing, s(pet.stages[stage + 1]))
        } else {
            activity.resources.getQuantityString(R.plurals.pet_grown, count, number(count))
        }
        addView(ThemeViews.heading(activity, s(pet.stages[stage])))
        addView(ThemeViews.note(activity, far))
        addView(
            columns(PetGrowth.STAGES) { i, width ->
                val from = PetGrowth.stageAt(i)
                tile(
                    View.NO_ID, s(pet.stages[i]), s(R.string.pet_from, number(from)),
                    Portrait(pet, i, keeper.coat(pet), keeper.look(pet)), width, STAGE_HEIGHT_DP, chosen = i == stage, onTap = null,
                )
            },
        )
    }

    private fun coats(pet: KeyboardPet): View = SettingsKit.column(activity).apply {
        addView(ThemeViews.heading(activity, s(R.string.pet_coats)))
        addView(
            columns(PetGrowth.COATS) { i, width ->
                val from = PetGrowth.coatAt(i)
                val mine = keeper.hasCoat(pet, i)
                tile(
                    View.NO_ID, s(pet.coats[i]), if (mine) "" else s(R.string.pet_from, number(from)),
                    Portrait(pet, COAT_STAGE, i, keeper.look(pet)), width, COAT_HEIGHT_DP, chosen = mine && keeper.coat(pet) == i,
                    onTap = if (mine) ({ wear(pet, i) }) else null, locked = !mine,
                )
            },
        )
    }

    private fun looks(pet: KeyboardPet): View = SettingsKit.column(activity).apply {
        addView(ThemeViews.heading(activity, s(R.string.pet_looks)))
        addView(
            columns(pet.looks.size) { i, width ->
                val mine = keeper.hasLook(pet, i)
                tile(
                    View.NO_ID, s(pet.looks[i]), if (mine) "" else s(R.string.pet_from, number(PetGrowth.lookAt(i))),
                    Portrait(pet, PetGrowth.STAGES - 1, keeper.coat(pet), i), width, LOOK_HEIGHT_DP, chosen = mine && keeper.look(pet) == i,
                    onTap = if (mine) ({ dress(pet, i) }) else null, locked = !mine,
                )
            },
        )
    }

    /** [count] tiles that share the width of a card. */
    private fun columns(count: Int, tile: (Int, Int) -> View): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        val pad = activity.dp(SettingsKit.ROW_PAD_DP - 4)
        setPadding(pad, activity.dp(8), pad, activity.dp(12))
        val screen = activity.resources.configuration.screenWidthDp
        for (i in 0 until count) {
            addView(
                tile(i, (screen / count).coerceIn(60, 160)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(activity.dp(3), 0, activity.dp(3), 0) },
            )
        }
    }

    /** No pet: the space key with nothing but its sign. */
    private class PlainKey(private val ink: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) = KeyIcons.draw(canvas, KeyIcon.SPACE, RectF(bounds), ink, paint)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class Portrait(val pet: KeyboardPet, val stage: Int, val coat: Int, val look: Int)

    /** A picture with a name, and maybe a line, under it. [onTap] is null for one that is only to look at. */
    private fun tile(
        id: Int, name: String, line: String, portrait: Portrait?, widthDp: Int, heightDp: Int, chosen: Boolean, locked: Boolean = false, onTap: (() -> Unit)?,
    ): View {
        val column = SettingsKit.column(activity)
        column.id = id
        val picture = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = ThemeViews.selectedFill(activity, chosen)
            clipToOutline = true
            foreground = if (chosen) ThemeViews.ring(activity) else null
        }
        if (locked) picture.alpha = LOCKED_ALPHA
        if (portrait == null) picture.setImageDrawable(PlainKey(SettingsTone.of(activity).soft)) else fill(picture, portrait, activity.dp(widthDp), activity.dp(heightDp))
        column.addView(picture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(heightDp)))
        fun words(text: String, sp: Float, part: TonePart, tone: (SettingsTone) -> Int) = TextView(activity).apply {
            this.text = text
            textSize = sp
            gravity = Gravity.CENTER_HORIZONTAL
            toned(part) { setTextColor(tone(it)) }
            setPadding(0, activity.dp(4), 0, 0)
        }
        column.addView(words(name, 14f, TonePart.TEXT) { it.text }.apply { if (chosen) typeface = android.graphics.Typeface.DEFAULT_BOLD })
        if (line.isNotEmpty()) column.addView(words(line, 13f, TonePart.TEXT) { it.soft })
        column.minimumHeight = activity.dp(48)
        column.contentDescription = listOf(name, line, if (chosen) s(R.string.theme_shelf_current) else "")
            .filter { it.isNotEmpty() }.joinToString(s(R.string.summary_separator))
        if (onTap != null) {
            column.isClickable = true
            column.isFocusable = true
            ThemeViews.markSelected(column, chosen)
            column.setOnClickListener { onTap() }
        }
        return column
    }

    /** The pictures are made where the pet on the keyboard is drawn too, one after the other. */
    private fun fill(into: ImageView, portrait: Portrait, width: Int, height: Int) {
        val night = night()
        val pet = portrait.pet
        val key = "${pet.id}|${portrait.stage}|${portrait.coat}|${portrait.look}|$night|$width|$height"
        drawn[key]?.let {
            into.setImageBitmap(it)
            return
        }
        val picture = pictures.getOrPut(pet.id) { PetPicture(pet) }
        val density = activity.resources.displayMetrics.density
        PetPicture.thread.execute {
            val bitmap = try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    val canvas = Canvas(it)
                    canvas.scale(density, density)
                    picture.drawPortrait(canvas, width / density, height / density, portrait.stage, portrait.coat, night, portrait.look)
                }
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: RuntimeException) {
                null
            }
            main.post {
                if (released || bitmap == null) return@post
                drawn[key] = bitmap
                into.setImageBitmap(bitmap)
            }
        }
    }

    private fun choose(pet: KeyboardPet?) {
        if (keeper.pet === pet) return
        Paid.remember(activity)
        keeper.choose(pet)
        onChanged()
    }

    private fun wear(pet: KeyboardPet, coat: Int) {
        if (keeper.coat(pet) == coat) return
        keeper.wear(pet, coat)
        onChanged()
    }

    private fun dress(pet: KeyboardPet, look: Int) {
        if (keeper.look(pet) == look) return
        keeper.dress(pet, look)
        onChanged()
    }

    fun release() {
        if (released) return
        released = true
        val old = pictures.values.toList()
        pictures.clear()
        drawn.clear()
        if (old.isNotEmpty()) PetPicture.thread.execute { for (picture in old) picture.release() }
    }

    private companion object {
        const val TILE_DP = 132
        const val TILE_HEIGHT_DP = 84
        const val STAGE_HEIGHT_DP = 58
        const val COAT_HEIGHT_DP = 58
        const val LOOK_HEIGHT_DP = 72

        /** The coats are shown on a pet that is nearly grown, where their colors can be told apart. */
        const val COAT_STAGE = 3
        const val LOCKED_ALPHA = 0.5f
    }
}

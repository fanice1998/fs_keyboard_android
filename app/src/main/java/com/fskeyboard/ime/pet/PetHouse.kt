package com.fskeyboard.ime.pet

import android.graphics.PointF
import android.graphics.Rect
import android.view.View
import com.fskeyboard.ime.ui.ThemeFrameLayout

/** Brings together what was typed, the pet on the space key and what it had to eat so far. */
internal class PetHouse(
    private val root: ThemeFrameLayout,
    private val view: PetView,
    private val keeper: PetKeeper,
    /** The row of candidates, which the characters come from. */
    private val row: () -> View?,
) {
    private var pet: KeyboardPet? = null

    /** The settings may have changed. [blind] is for a field with a password. */
    fun refresh(night: Boolean, blind: Boolean) {
        val pet = keeper.pet
        this.pet = pet
        view.blind = blind
        if (pet == null) {
            root.food.clear()
            view.show(null, 0, 0, 0, night)
        } else {
            view.show(pet, keeper.count(pet), keeper.coat(pet), keeper.look(pet), night)
        }
    }

    /** [text] was typed. It is counted, shown on its way to the pet, and forgotten. */
    fun typed(text: String) {
        val pet = pet ?: return
        val bites = PetGrowth.bites(text)
        if (bites.isEmpty()) return
        keeper.feed(pet, bites.size)
        val eaten = { this.pet?.let { view.eat(keeper.count(it)) } ?: Unit }
        val from = row()?.takeIf { it.isShown && it.height > 0 }
        val density = root.resources.displayMetrics.density
        val flies = if (from != null) {
            val at = placeOf(from)
            root.food.send(bites, at.left + FIRST_CANDIDATE_DP * density, at.exactCenterY(), pet.accent, ::mouth, eaten)
        } else {
            // In landscape the candidates are in the middle, between the keys.
            root.food.send(bites, root.width / 2f, root.height / 3f, pet.accent, ::mouth, eaten)
        }
        if (!flies) eaten()
    }

    fun save() = keeper.save()

    fun release() {
        keeper.save()
        root.food.clear()
        view.release()
        pet = null
    }

    private fun mouth(): PointF? {
        val at = view.mouth() ?: return null
        val place = placeOf(view)
        return PointF(place.left + at.x, place.top + at.y)
    }

    private val place = Rect()

    private fun placeOf(view: View): Rect {
        place.set(0, 0, view.width, view.height)
        root.offsetDescendantRectToMyCoords(view, place)
        return place
    }

    private companion object {
        /** The middle of the first candidate, which the space key takes. */
        const val FIRST_CANDIDATE_DP = 40f
    }
}

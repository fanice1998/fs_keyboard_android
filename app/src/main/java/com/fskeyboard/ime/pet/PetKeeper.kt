package com.fskeyboard.ime.pet

import android.content.Context
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.shop.Paid

/**
 * Which pet is out, and how many characters were typed for each. Only the number is kept, never a
 * character. It is in the keyboard preferences, so it goes along to a new phone with them.
 */
internal class PetKeeper(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(KeyboardPreferences.NAME, Context.MODE_PRIVATE)

    /** The pet on the keyboard, or null for none. */
    val pet: KeyboardPet? get() = Pets.of(chosenId)

    /** The id of the pet that was chosen, also when it may not be used now. */
    val chosenId: String? get() = prefs.getString(KEY_PET, null)

    fun choose(pet: KeyboardPet?) {
        val editor = prefs.edit()
        if (pet == null) editor.remove(KEY_PET) else editor.putString(KEY_PET, pet.id)
        editor.apply()
    }

    /** Characters that are counted but not written down yet, and whose they are. */
    private var unsaved = 0
    private var unsavedId = ""

    fun count(pet: KeyboardPet): Int {
        val saved = prefs.getInt(KEY_COUNT + pet.id, 0).coerceIn(0, MOST)
        return if (unsavedId == pet.id) minOf(MOST, saved + unsaved) else saved
    }

    /** Gives [bites] more characters to [pet]. What it has had by now. They are written down a few words at a time. */
    fun feed(pet: KeyboardPet, bites: Int): Int {
        if (unsavedId != pet.id) {
            save()
            unsavedId = pet.id
        }
        if (bites > 0) unsaved += bites
        if (unsaved >= SAVE_EVERY) save()
        return count(pet)
    }

    /** Writes down what is only in memory. The keyboard may be ended at any time after it is hidden. */
    fun save() {
        if (unsaved == 0) return
        val now = minOf(MOST, prefs.getInt(KEY_COUNT + unsavedId, 0).coerceIn(0, MOST) + unsaved)
        unsaved = 0
        prefs.edit().putInt(KEY_COUNT + unsavedId, now).apply()
    }

    /** What was typed for all pets of this build together. */
    fun total(): Int = Pets.all.sumOf { count(it).toLong() }.coerceAtMost(MOST.toLong()).toInt()

    /** Whether enough was typed for [pet] to come. One that has been here stays. */
    fun hasCome(pet: KeyboardPet): Boolean = Paid.testing || pet.comesAt <= 0 || count(pet) > 0 || total() >= pet.comesAt

    fun hasCoat(pet: KeyboardPet, coat: Int): Boolean =
        coat in 0 until PetGrowth.COATS && (Paid.testing || PetGrowth.hasCoat(coat, count(pet)))

    fun hasLook(pet: KeyboardPet, look: Int): Boolean =
        look == 0 || look in pet.looks.indices && (Paid.testing || PetGrowth.hasLook(look, count(pet)))

    /** The coat it wears. The first, when it has not grown far enough for the chosen one. */
    fun coat(pet: KeyboardPet): Int = prefs.getInt(KEY_COAT + pet.id, 0).takeIf { hasCoat(pet, it) } ?: 0

    fun wear(pet: KeyboardPet, coat: Int) {
        prefs.edit().putInt(KEY_COAT + pet.id, coat).apply()
    }

    /** The look it wears. Its own, when it has not grown far enough for the chosen one. */
    fun look(pet: KeyboardPet): Int =
        prefs.getInt(KEY_LOOK + pet.id, 0).takeIf { hasLook(pet, it) } ?: 0

    fun dress(pet: KeyboardPet, look: Int) {
        prefs.edit().putInt(KEY_LOOK + pet.id, look).apply()
    }

    private companion object {
        const val KEY_PET = "pet"
        const val KEY_COUNT = "pet_count_"
        const val KEY_COAT = "pet_coat_"
        const val KEY_LOOK = "pet_look_"
        const val MOST = 999_999_999
        const val SAVE_EVERY = 40
    }
}

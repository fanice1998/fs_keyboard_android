package com.fskeyboard.ime.pet

/**
 * The pets this build has. The project itself has none: they come from the folder given to the build
 * with -PextraScenes, see docs/pets.md. Without them neither the settings nor the keyboard change.
 */
internal object Pets {
    /** The object that a folder with pets has to have. The name is also in proguard-rules.pro. */
    private const val SHELF = "com.fskeyboard.ime.pet.ExtraPets"

    private val packed: List<KeyboardPet> by lazy {
        try {
            (Class.forName(SHELF).getField("INSTANCE").get(null) as PetShelf).pets
        } catch (e: ReflectiveOperationException) {
            emptyList()
        }
    }

    /** Pets of a test, in place of the packed ones. */
    var forTests: List<KeyboardPet>? = null

    val all: List<KeyboardPet> get() = forTests ?: packed

    /** Null for no pet, and for a pet this build does not have. */
    fun of(id: String?): KeyboardPet? = if (id == null) null else all.firstOrNull { it.id == id }
}

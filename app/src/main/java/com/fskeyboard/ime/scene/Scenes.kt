package com.fskeyboard.ime.scene

import com.fskeyboard.ime.shop.Paid

/**
 * The scenes this build has. The project itself has none: they come from a folder given to the build
 * with -PextraScenes, see docs/scenes.md. Without one the settings do not mention them.
 */
internal object Scenes {
    /** The object that a folder with scenes has to have. The name is also in proguard-rules.pro. */
    private const val SHELF = "com.fskeyboard.ime.scene.ExtraScenes"

    private val packed: List<KeyboardScene> by lazy {
        try {
            (Class.forName(SHELF).getField("INSTANCE").get(null) as SceneShelf).scenes
        } catch (e: ReflectiveOperationException) {
            emptyList()
        }
    }

    /** Scenes of a test, in place of the packed ones. */
    var forTests: List<KeyboardScene>? = null

    val all: List<KeyboardScene> get() = forTests ?: packed

    /** Null for a theme without a scene, for a scene this build does not have, and for one that has to be bought first. */
    fun of(id: String?): KeyboardScene? {
        val scene = baseOf(id) ?: return null
        return if (Paid.isOpen(scene.id)) look(scene, id) else null
    }

    /** The scene that has a look with this id, whether it may be used or not. */
    fun baseOf(id: String?): KeyboardScene? = if (id == null) null else all.firstOrNull { look(it, id) != null }

    /** [scene] in the look with this id, or null when it has none of that id. */
    fun look(scene: KeyboardScene, id: String?): KeyboardScene? =
        if (scene.id == id) scene else scene.looks.firstOrNull { it.scene.id == id }?.scene
}

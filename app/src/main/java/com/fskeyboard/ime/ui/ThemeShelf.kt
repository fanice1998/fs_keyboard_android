package com.fskeyboard.ime.ui

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One theme the user saved. */
internal data class SavedTheme(
    val id: String,
    val name: String,
    val spec: ThemeSpec,
    /** True when the theme brought its own photos, kept in [ThemeShelfStore.photoDir]. */
    val hasPhoto: Boolean,
    val savedAt: Long,
)

/** What saving a theme did. */
internal sealed class SaveResult {
    data class Saved(val theme: SavedTheme) : SaveResult()
    object Full : SaveResult()

    /** Nothing was written, usually for lack of room. The stored themes are as they were. */
    object Failed : SaveResult()
}

/** Names and order. No files. */
internal object ThemeShelfRules {
    const val MAX_SAVED = 30
    const val MAX_NAME = 12

    /** Control characters out, ends trimmed, at most [MAX_NAME] characters. Null when nothing is left. */
    fun cleanName(raw: String?): String? {
        if (raw == null) return null
        val kept = StringBuilder()
        for (ch in raw) if (!Character.isISOControl(ch)) kept.append(ch)
        val text = kept.toString().trim()
        if (text.isEmpty()) return null
        val points = text.codePointCount(0, text.length)
        if (points <= MAX_NAME) return text
        return text.substring(0, text.offsetByCodePoints(0, MAX_NAME)).trim().ifEmpty { null }
    }

    /** `prefix 1`, `prefix 2`, ...: the first number no theme uses yet. */
    fun defaultName(prefix: String, taken: Collection<String>): String {
        var n = 1
        while ("$prefix $n" in taken) n++
        return "$prefix $n"
    }

    /**
     * The place after [at] in a list of [size], wrapping round. Places that look the same as the
     * theme in use are passed over, so a copy does not trap the loop. [at] below 0 means the theme
     * in use is not in the list, and the first comes. Null when there is nothing else to go to.
     */
    fun nextOf(at: Int, size: Int, same: (Int) -> Boolean): Int? {
        for (step in 1..size) {
            val index = (at.coerceAtLeast(-1) + step) % size
            if (index != at && !same(index)) return index
        }
        return null
    }

    fun validId(id: String): Boolean = id.isNotEmpty() && id.length <= MAX_ID && id.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

    private const val MAX_ID = 40
}

/**
 * The user's saved themes: `<root>/<id>/theme.txt` and, for a theme with its own photos,
 * `<root>/<id>/photos/`. A file is written to a temporary name and then renamed, so a stop in the
 * middle leaves the old one. A broken file is left out of [list]. No Android types.
 */
internal class ThemeShelfStore(private val root: File) {
    fun photoDir(id: String): File = File(File(root, id), PHOTOS)

    /** Saved themes, oldest first. A folder that cannot be read is skipped. */
    fun list(): List<SavedTheme> {
        val found: Array<File>? = try {
            root.listFiles()
        } catch (e: SecurityException) {
            null
        }
        val folders = found ?: return emptyList()
        val out = ArrayList<SavedTheme>()
        for (folder in folders) {
            if (!folder.isDirectory || !ThemeShelfRules.validId(folder.name)) continue
            val theme = read(folder.name) ?: continue
            out += theme
        }
        out.sortWith(compareBy<SavedTheme> { it.savedAt }.thenBy { it.id })
        return out
    }

    fun load(id: String): SavedTheme? = if (ThemeShelfRules.validId(id)) read(id) else null

    /**
     * Saves [spec] as a new theme. [photos] are the files to keep with it; they are copied, never
     * moved. Any failure removes what was written, so nothing half-saved is left.
     */
    fun save(spec: ThemeSpec, name: String?, photos: List<File>, now: Long, defaultPrefix: String): SaveResult {
        val existing = list()
        if (existing.size >= ThemeShelfRules.MAX_SAVED) return SaveResult.Full
        val id = freshId(now)
        val folder = File(root, id)
        try {
            if (!folder.mkdirs() && !folder.isDirectory) return SaveResult.Failed
            var kept = false
            if (photos.isNotEmpty()) {
                val dir = photoDir(id)
                if (!dir.mkdirs() && !dir.isDirectory) throw IOException("no photo folder")
                for (photo in photos) {
                    if (!photo.isFile || photo.name !in PHOTO_NAMES) continue
                    copyAtomic(photo, File(dir, photo.name))
                    kept = true
                }
            }
            val chosen = ThemeShelfRules.cleanName(name)
                ?: ThemeShelfRules.defaultName(defaultPrefix, existing.map { it.name })
            val theme = SavedTheme(id, chosen, spec, kept, now)
            write(theme)
            return SaveResult.Saved(theme)
        } catch (e: IOException) {
            folder.deleteRecursively()
            return SaveResult.Failed
        } catch (e: SecurityException) {
            folder.deleteRecursively()
            return SaveResult.Failed
        }
    }

    /** False when the theme is gone or the name is empty. The photos stay. */
    fun rename(id: String, name: String?): Boolean {
        val clean = ThemeShelfRules.cleanName(name) ?: return false
        val old = load(id) ?: return false
        return try {
            write(old.copy(name = clean))
            true
        } catch (e: IOException) {
            false
        }
    }

    /** Removes the theme and its photos. */
    fun delete(id: String): Boolean {
        if (!ThemeShelfRules.validId(id)) return false
        val folder = File(root, id)
        if (!folder.isDirectory) return false
        return folder.deleteRecursively()
    }

    /**
     * Puts the theme's own photos where the keyboard reads them, in [appearanceDir]. All of them
     * are copied to temporary names first, so a full disk leaves the current photos alone. Photos
     * the theme does not have are removed, or its other side would show them. A theme with no
     * photos changes nothing and gives true. Call [keepPhotos] first: this replaces photos.
     */
    fun restorePhotos(id: String, appearanceDir: File): Boolean {
        if (!ThemeShelfRules.validId(id)) return false
        val dir = photoDir(id)
        val files = (dir.listFiles() ?: return true).filter { it.isFile && it.name in PHOTO_NAMES }
        if (files.isEmpty()) return true
        val temps = ArrayList<Pair<File, File>>()
        try {
            if (!appearanceDir.mkdirs() && !appearanceDir.isDirectory) return false
            for (file in files) {
                val target = File(appearanceDir, file.name)
                val temp = File(appearanceDir, file.name + TEMP)
                Files.copy(file.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
                temps += temp to target
            }
            for ((temp, target) in temps) move(temp, target)
            for (name in PHOTO_NAMES) if (files.none { it.name == name }) File(appearanceDir, name).delete()
            return true
        } catch (e: IOException) {
            for ((temp, _) in temps) temp.delete()
            return false
        } catch (e: SecurityException) {
            for ((temp, _) in temps) temp.delete()
            return false
        }
    }

    /** True when the photos in [appearanceDir] are the very ones the theme [id] keeps. */
    fun samePhotos(id: String, appearanceDir: File): Boolean {
        if (!ThemeShelfRules.validId(id)) return false
        val dir = photoDir(id)
        return try {
            PHOTO_NAMES.all { name -> sameFile(File(dir, name), File(appearanceDir, name)) }
        } catch (e: IOException) {
            false
        }
    }

    private fun sameFile(a: File, b: File): Boolean {
        if (!a.isFile || !b.isFile) return a.isFile == b.isFile
        return a.length() == b.length() && a.readBytes().contentEquals(b.readBytes())
    }

    /** The saved theme that is exactly [spec], own photos included, or null. */
    fun find(spec: ThemeSpec, appearanceDir: File, saved: List<SavedTheme> = list()): SavedTheme? =
        saved.firstOrNull { it.spec == spec && (!ThemeCode.usesOwnPhoto(spec) || samePhotos(it.id, appearanceDir)) }

    /**
     * Makes sure the photos in [appearanceDir] are kept by some saved theme before they are
     * replaced. When none has them, [current] is saved with them; a theme that does not show them
     * is saved as one that does. Null when there is nothing to keep.
     */
    fun keepPhotos(current: ThemeSpec, appearanceDir: File, now: Long, prefix: String): SaveResult? {
        val photos = PHOTO_NAMES.map { File(appearanceDir, it) }.filter { it.isFile }
        if (photos.isEmpty()) return null
        list().firstOrNull { it.hasPhoto && samePhotos(it.id, appearanceDir) }?.let { return SaveResult.Saved(it) }
        val shown = if (ThemeCode.usesOwnPhoto(current)) {
            current
        } else {
            current.copy(
                shape = current.shape.copy(backgroundKind = BackgroundKind.IMAGE),
                lightImage = ThemeImage(),
                darkImage = ThemeImage(),
            )
        }
        return save(shown, null, photos, now, prefix)
    }

    private fun freshId(now: Long): String {
        var n = 0L
        while (true) {
            val id = "t" + java.lang.Long.toString(now, 36) + (if (n == 0L) "" else "-$n")
            if (!File(root, id).exists()) return id
            n++
        }
    }

    private fun write(theme: SavedTheme) {
        val folder = File(root, theme.id)
        val text = buildString {
            append(HEADER).append('\n')
            append("name=").append(theme.name.replace('\n', ' ').replace('\r', ' ')).append('\n')
            append("saved=").append(theme.savedAt).append('\n')
            append("photo=").append(theme.hasPhoto).append('\n')
            append(SEPARATOR).append('\n')
            append(theme.spec.encode())
        }
        val temp = File(folder, FILE + TEMP)
        temp.writeText(text, Charsets.UTF_8)
        move(temp, File(folder, FILE))
    }

    private fun read(id: String): SavedTheme? {
        val file = File(File(root, id), FILE)
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
        return try {
            parse(id, file.readText(Charsets.UTF_8))
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun parse(id: String, text: String): SavedTheme? {
        val lines = text.split('\n')
        if (lines.firstOrNull()?.trim() != HEADER) return null
        val cut = lines.indexOf(SEPARATOR)
        if (cut < 0) return null
        var name: String? = null
        var saved = 0L
        var photo = false
        for (line in lines.subList(1, cut)) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val value = line.substring(eq + 1)
            when (line.substring(0, eq)) {
                "name" -> name = ThemeShelfRules.cleanName(value)
                "saved" -> saved = value.trim().toLongOrNull() ?: 0L
                "photo" -> photo = value.trim() == "true"
            }
        }
        val title = name ?: return null
        val spec = ThemeSpec.decode(lines.subList(cut + 1, lines.size).joinToString("\n")) ?: return null
        val hasPhoto = photo && (photoDir(id).listFiles()?.any { it.isFile && it.name in PHOTO_NAMES } == true)
        return SavedTheme(id, title, spec, hasPhoto, saved)
    }

    private fun copyAtomic(from: File, to: File) {
        val temp = File(to.parentFile, to.name + TEMP)
        try {
            Files.copy(from.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            move(temp, to)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val FILE = "theme.txt"
        const val PHOTOS = "photos"
        private const val TEMP = ".tmp"
        private const val HEADER = "FXTHEME1"
        private const val SEPARATOR = "---"
        private const val MAX_FILE_BYTES = 64L * 1024L

        /** The only files a theme keeps as photos. They are the names the keyboard reads. */
        val PHOTO_NAMES: Set<String> =
            setOf(APPEARANCE_IMAGE_FILE, APPEARANCE_IMAGE_LIGHT_FILE, APPEARANCE_IMAGE_DARK_FILE)
    }
}

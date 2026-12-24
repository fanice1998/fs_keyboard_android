package com.fskeyboard.ime.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemeShelfTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val paper = ThemeSpec.of(KeyboardTheme.paper())
    private val ink = ThemeSpec.of(KeyboardTheme.ink())

    private fun store() = ThemeShelfStore(File(tmp.root, "themes"))

    private fun saved(result: SaveResult): SavedTheme = (result as SaveResult.Saved).theme

    @Test
    fun saveThenReadBack() {
        val s = store()
        val theme = saved(s.save(ink, "夜讀", emptyList(), 1000L, "我的主題"))
        val list = s.list()
        assertEquals(1, list.size)
        assertEquals("夜讀", list[0].name)
        assertEquals(ink, list[0].spec)
        assertEquals(theme.id, list[0].id)
        assertFalse(list[0].hasPhoto)
        assertEquals(ink, s.load(theme.id)?.spec)
    }

    @Test
    fun emptyListWhenNothingWasSaved() {
        assertEquals(emptyList<SavedTheme>(), store().list())
    }

    @Test
    fun defaultNamesCountUpAndFillGaps() {
        val s = store()
        val a = saved(s.save(paper, null, emptyList(), 1L, "我的主題"))
        val b = saved(s.save(paper, "  ", emptyList(), 2L, "我的主題"))
        val c = saved(s.save(paper, null, emptyList(), 3L, "我的主題"))
        assertEquals(listOf("我的主題 1", "我的主題 2", "我的主題 3"), listOf(a.name, b.name, c.name))
        assertTrue(s.delete(b.id))
        val d = saved(s.save(paper, null, emptyList(), 4L, "我的主題"))
        assertEquals("我的主題 2", d.name)
    }

    @Test
    fun listIsOldestFirst() {
        val s = store()
        saved(s.save(paper, "後", emptyList(), 20L, "x"))
        saved(s.save(ink, "先", emptyList(), 10L, "x"))
        assertEquals(listOf("先", "後"), s.list().map { it.name })
    }

    @Test
    fun renameKeepsTheThemeAndTrimsTheName() {
        val s = store()
        val t = saved(s.save(ink, "舊", emptyList(), 1L, "x"))
        assertTrue(s.rename(t.id, "一二三四五六七八九十甲乙丙丁"))
        val back = s.load(t.id)!!
        assertEquals("一二三四五六七八九十甲乙", back.name)
        assertEquals(ink, back.spec)
        assertFalse(s.rename(t.id, "   "))
        assertEquals("一二三四五六七八九十甲乙", s.load(t.id)!!.name)
        assertFalse(s.rename("nope", "x"))
    }

    @Test
    fun deleteRemovesTheFolder() {
        val s = store()
        val t = saved(s.save(ink, "a", emptyList(), 1L, "x"))
        assertTrue(s.delete(t.id))
        assertEquals(emptyList<SavedTheme>(), s.list())
        assertFalse(s.delete(t.id))
        assertFalse(s.delete("../etc"))
    }

    @Test
    fun atMostThirtyAreKept() {
        val s = store()
        for (i in 1..ThemeShelfRules.MAX_SAVED) saved(s.save(paper, null, emptyList(), i.toLong(), "我的主題"))
        assertEquals(SaveResult.Full, s.save(paper, null, emptyList(), 99L, "我的主題"))
        assertEquals(ThemeShelfRules.MAX_SAVED, s.list().size)
        // A freed place can be used again.
        assertTrue(s.delete(s.list().first().id))
        assertTrue(s.save(paper, null, emptyList(), 100L, "我的主題") is SaveResult.Saved)
    }

    @Test
    fun aBrokenFileIsSkippedAndTheRestStillLoad() {
        val s = store()
        val good = saved(s.save(ink, "好", emptyList(), 1L, "x"))
        val bad = saved(s.save(paper, "壞", emptyList(), 2L, "x"))
        File(File(tmp.root, "themes/${bad.id}"), ThemeShelfStore.FILE).writeText("garbage \u0000 not a theme")
        val empty = File(tmp.root, "themes/tempty")
        empty.mkdirs()
        val cut = File(tmp.root, "themes/tcut")
        cut.mkdirs()
        File(cut, ThemeShelfStore.FILE).writeText("FXTHEME1\nname=x\nsaved=1\nphoto=false\n---\nv=2\n")
        File(tmp.root, "themes/loose.txt").writeText("hi")
        assertEquals(listOf(good.id), s.list().map { it.id })
        assertNull(s.load(bad.id))
        assertNull(s.load("tempty"))
    }

    @Test
    fun aTemporaryFileLeftBehindIsNotATheme() {
        val s = store()
        val t = saved(s.save(ink, "a", emptyList(), 1L, "x"))
        File(File(tmp.root, "themes/${t.id}"), ThemeShelfStore.FILE + ".tmp").writeText("half")
        assertEquals(1, s.list().size)
        assertTrue(s.rename(t.id, "b"))
        assertEquals("b", s.list()[0].name)
    }

    @Test
    fun aFailedSaveLeavesNothingBehind() {
        // A file where the themes folder should be makes every write fail.
        File(tmp.root, "themes").writeText("not a folder")
        val s = store()
        assertEquals(SaveResult.Failed, s.save(ink, "a", emptyList(), 1L, "x"))
        assertEquals(emptyList<SavedTheme>(), s.list())
    }

    @Test
    fun photosAreCopiedWithTheThemeAndRestoredLater() {
        val photos = tmp.newFolder("appearance")
        val one = File(photos, APPEARANCE_IMAGE_FILE).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val two = File(photos, APPEARANCE_IMAGE_DARK_FILE).apply { writeBytes(byteArrayOf(4, 5)) }
        File(photos, "other.txt").writeText("ignore")
        val s = store()
        val t = saved(s.save(ink, "有照片", listOf(one, two, File(photos, "other.txt")), 1L, "x"))
        assertTrue(t.hasPhoto)
        assertEquals(setOf(APPEARANCE_IMAGE_FILE, APPEARANCE_IMAGE_DARK_FILE), s.photoDir(t.id).list()!!.toSet())
        // The original photos are copied, not moved.
        assertTrue(one.isFile && two.isFile)
        assertTrue(s.list()[0].hasPhoto)

        // The user's current photo changes, then the theme is applied again.
        one.writeBytes(byteArrayOf(9, 9, 9, 9))
        two.delete()
        assertTrue(s.restorePhotos(t.id, photos))
        assertEquals(listOf<Byte>(1, 2, 3), one.readBytes().toList())
        assertEquals(listOf<Byte>(4, 5), two.readBytes().toList())
        assertEquals(setOf(APPEARANCE_IMAGE_FILE, APPEARANCE_IMAGE_DARK_FILE, "other.txt"), photos.list()!!.toSet())
    }

    @Test
    fun deletingAThemeDeletesItsPhotos() {
        val photos = tmp.newFolder("appearance")
        val one = File(photos, APPEARANCE_IMAGE_FILE).apply { writeBytes(byteArrayOf(1)) }
        val s = store()
        val t = saved(s.save(ink, "a", listOf(one), 1L, "x"))
        val dir = s.photoDir(t.id)
        assertTrue(dir.isDirectory)
        assertTrue(s.delete(t.id))
        assertFalse(dir.exists())
        assertTrue(one.isFile)
    }

    @Test
    fun aThemeWithoutPhotosRestoresNothing() {
        val s = store()
        val t = saved(s.save(ink, "a", emptyList(), 1L, "x"))
        val appearance = tmp.newFolder("appearance")
        File(appearance, APPEARANCE_IMAGE_FILE).writeBytes(byteArrayOf(7))
        assertTrue(s.restorePhotos(t.id, appearance))
        assertEquals(listOf<Byte>(7), File(appearance, APPEARANCE_IMAGE_FILE).readBytes().toList())
        assertFalse(s.restorePhotos("../x", appearance))
    }

    @Test
    fun aFolderNameThatIsNotAnIdIsNeverTouched() {
        val s = store()
        assertNull(s.load("a/b"))
        assertNull(s.load(""))
        assertFalse(s.rename("..", "x"))
        assertNotNull(saved(s.save(ink, "ok", emptyList(), 1L, "x")))
    }

    @Test
    fun cleanNameLimitsToTwelveCharactersAndDropsControls() {
        assertEquals("一二三四五六七八九十甲乙", ThemeShelfRules.cleanName("一二三四五六七八九十甲乙丙"))
        assertEquals("ab", ThemeShelfRules.cleanName("a\nb"))
        assertNull(ThemeShelfRules.cleanName("\n\t "))
        assertNull(ThemeShelfRules.cleanName(null))
        assertEquals(12, ThemeShelfRules.cleanName("😀".repeat(20))!!.codePointCount(0, ThemeShelfRules.cleanName("😀".repeat(20))!!.length))
    }

    @Test
    fun defaultNameTakesTheFirstFreeNumber() {
        assertEquals("我的主題 1", ThemeShelfRules.defaultName("我的主題", emptyList()))
        assertEquals("我的主題 3", ThemeShelfRules.defaultName("我的主題", listOf("我的主題 1", "我的主題 2", "我的主題 4")))
    }

    @Test
    fun nextThemeWrapsAndStartsAtTheFirstWhenCurrentIsNotInTheList() {
        val none: (Int) -> Boolean = { false }
        assertEquals(1, ThemeShelfRules.nextOf(0, 3, none))
        assertEquals(0, ThemeShelfRules.nextOf(2, 3, none))
        assertEquals(0, ThemeShelfRules.nextOf(-1, 3, none))
        assertNull(ThemeShelfRules.nextOf(-1, 0, none))
        assertNull(ThemeShelfRules.nextOf(0, 1, none))
    }

    @Test
    fun nextThemeSkipsCopiesOfTheCurrentOne() {
        assertEquals(2, ThemeShelfRules.nextOf(0, 3) { it < 2 })
        assertEquals(0, ThemeShelfRules.nextOf(2, 3) { it == 2 })
        assertNull(ThemeShelfRules.nextOf(0, 2) { true })
    }

    @Test
    fun photosAboutToBeReplacedAreKeptOnce() {
        val photos = tmp.newFolder("appearance")
        val s = store()
        assertNull(s.keepPhotos(ink, photos, 1L, "x"))
        File(photos, APPEARANCE_IMAGE_LIGHT_FILE).writeBytes(byteArrayOf(1, 2, 3))
        val first = saved(s.keepPhotos(ink, photos, 2L, "x")!!)
        // Ink shows no photo, so what is kept is a theme that does.
        assertTrue(first.hasPhoto && ThemeCode.usesOwnPhoto(first.spec))
        assertEquals(first.id, saved(s.keepPhotos(paper, photos, 3L, "x")!!).id)
        assertEquals(1, s.list().size)
        assertEquals(first.id, s.find(first.spec, photos)?.id)
        // The same length, another picture.
        File(photos, APPEARANCE_IMAGE_LIGHT_FILE).writeBytes(byteArrayOf(1, 2, 4))
        assertNull(s.find(first.spec, photos))
        assertFalse(first.id == saved(s.keepPhotos(first.spec, photos, 4L, "x")!!).id)
        // The first theme has no photo of its own for the night, so the one lying there has to go.
        File(photos, APPEARANCE_IMAGE_DARK_FILE).writeBytes(byteArrayOf(9))
        assertTrue(s.restorePhotos(first.id, photos))
        assertTrue(s.samePhotos(first.id, photos))
        assertFalse(File(photos, APPEARANCE_IMAGE_DARK_FILE).exists())
    }
}

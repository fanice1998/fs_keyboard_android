package com.fskeyboard.ime.ui

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeCodeTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun deflate(raw: ByteArray): ByteArray {
        val d = Deflater(Deflater.BEST_COMPRESSION)
        d.setInput(raw)
        d.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!d.finished()) out.write(buffer, 0, d.deflate(buffer))
        d.end()
        return out.toByteArray()
    }

    private fun codeOf(raw: ByteArray): String =
        ThemeCode.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(deflate(raw))

    private fun assertInvalid(text: String?) {
        assertTrue("expected invalid: ${text?.take(40)}", ThemeCode.decode(text) is ThemeCodeResult.Invalid)
    }

    @Test
    fun codeStartsWithThePrefixAndRoundTrips() {
        val spec = BuiltinTheme.MATCHA.spec()
        val code = ThemeCode.encode(spec)
        assertTrue(code.startsWith("FX1."))
        assertFalse(code.contains('+'))
        assertFalse(code.contains('/'))
        val result = ThemeCode.decode(code)
        assertTrue(result is ThemeCodeResult.Ok)
        assertEquals(spec, (result as ThemeCodeResult.Ok).spec)
    }

    @Test
    fun everyBuiltinThemeRoundTrips() {
        for (theme in BuiltinTheme.values()) {
            val spec = theme.spec()
            assertEquals(spec, (ThemeCode.decode(ThemeCode.encode(spec)) as ThemeCodeResult.Ok).spec)
        }
    }

    @Test
    fun spacesAndLineBreaksInACopiedCodeAreIgnored() {
        val code = ThemeCode.encode(paper)
        val broken = "  " + code.chunked(40).joinToString("\n") + "\n"
        assertEquals(paper, (ThemeCode.decode(broken) as ThemeCodeResult.Ok).spec)
    }

    @Test
    fun ownPhotoBecomesSnow() {
        val own = paper.copy(shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE))
        assertTrue(ThemeCode.usesOwnPhoto(own))
        val back = (ThemeCode.decode(ThemeCode.encode(own)) as ThemeCodeResult.Ok).spec
        assertEquals("preset:snow", back.lightImage.image)
        assertEquals("preset:snow", back.darkImage.image)
        assertFalse(ThemeCode.usesOwnPhoto(back))
    }

    @Test
    fun aPresetPictureIsKept() {
        val spec = ThemePresets.apply(paper, "tea")
        assertFalse(ThemeCode.usesOwnPhoto(spec))
        assertEquals(spec, (ThemeCode.decode(ThemeCode.encode(spec)) as ThemeCodeResult.Ok).spec)
    }

    @Test
    fun badInputIsInvalidAndDoesNotThrow() {
        assertInvalid(null)
        assertInvalid("")
        assertInvalid("   ")
        assertInvalid("FX1.")
        assertInvalid("hello")
        assertInvalid("FX2." + ThemeCode.encode(paper).removePrefix("FX1."))
        assertInvalid("FX1.@@@@not base64!!")
        assertInvalid("FX1.AAAA")
        // Base64 of text that is not compressed data.
        assertInvalid(ThemeCode.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString("v=1\nbackgroundKind=SOLID".toByteArray()))
    }

    @Test
    fun aCutShortCodeIsInvalid() {
        val code = ThemeCode.encode(BuiltinTheme.WORKBOOK.spec())
        for (keep in listOf(5, 10, code.length / 2, code.length - 8, code.length - 1)) {
            assertInvalid(code.substring(0, keep))
        }
    }

    @Test
    fun anInflatedBombIsRefused() {
        val bomb = ByteArray(10 * 1024 * 1024) { 'a'.code.toByte() }
        val code = codeOf(bomb)
        assertTrue(code.length < ThemeCode.MAX_CODE_CHARS)
        assertInvalid(code)
    }

    @Test
    fun aCodeThatIsTooLongIsRefusedBeforeItIsRead() {
        val long = ThemeCode.PREFIX + "A".repeat(ThemeCode.MAX_CODE_CHARS + 1)
        assertInvalid(long)
        assertInvalid("A".repeat(ThemeCode.MAX_CODE_CHARS * 3))
    }

    @Test
    fun compressedTextThatIsNotAThemeIsInvalid() {
        assertInvalid(codeOf("just some words".toByteArray()))
        assertInvalid(codeOf(ByteArray(0)))
    }
}

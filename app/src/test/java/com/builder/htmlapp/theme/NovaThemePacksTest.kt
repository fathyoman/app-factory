package com.builder.htmlapp.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ثيمات الحزم: الثيم من JSON، والفحص قبل ما يوصل للشاشة.
 *
 * التست بيشتغل على `qa/pkg-fixtures/theme-pack/theme.json` — نفس الملف اللي حزمة الثيم
 * بتتبني منه — وبيقيس إن الثيم الناقص بيتشال بسببه بدل ما يرسم فاضي.
 */
class NovaThemePacksTest {

    private fun themeJson(): String {
        val candidates = listOf(
            File("../qa/pkg-fixtures/theme-pack/theme.json"),
            File("qa/pkg-fixtures/theme-pack/theme.json"),
        )
        for (f in candidates) if (f.exists()) return f.readText()
        throw AssertionError("مفيش qa/pkg-fixtures/theme-pack/theme.json")
    }

    private fun loadOne(text: String): NovaThemePacks.Loaded =
        NovaThemePacks.load({ listOf("orbit") }) { _, name -> if (name == NovaThemePacks.FILE) text else null }

    @Test
    fun theCommittedThemeIsAcceptedWithEveryToken() {
        val loaded = loadOne(themeJson())
        assertEquals(loaded.dropped.joinToString(" · "), 0, loaded.dropped.size)
        assertEquals(1, loaded.themes.size)
        val t = loaded.themes[0]
        assertEquals("orbit_night", t.id)
        assertEquals("ليل مداري", t.nameAr)
        assertEquals(NovaThemePacks.requiredTokens().size, t.tokens.size)
        assertEquals("#071021", t.token("bg"))
        assertEquals(0xFF071021.toInt(), t.statusBar)
    }

    @Test
    fun aThemeMissingATokenIsDroppedByName() {
        val broken = themeJson().replace("\"motion\": \"240ms\",", "")
        val loaded = loadOne(broken)
        assertEquals(0, loaded.themes.size)
        assertEquals(1, loaded.dropped.size)
        assertTrue(loaded.dropped[0], loaded.dropped[0].contains("motion"))
    }

    @Test
    fun aThemeWithABadIdIsDropped() {
        val broken = themeJson().replace("\"orbit_night\"", "\"Orbit Night!\"")
        val loaded = loadOne(broken)
        assertEquals(0, loaded.themes.size)
        assertTrue(loaded.dropped[0].contains("معرّف ثيم مش صالح"))
    }

    @Test
    fun aThemeClashingWithABuiltInIsDropped() {
        val clashing = themeJson().replace("\"orbit_night\"", "\"classic\"")
        val loaded = loadOne(clashing)
        assertEquals(0, loaded.themes.size)
        assertTrue(loaded.dropped[0].contains("مستخدم بالفعل"))
    }

    @Test
    fun aThemeWithoutAnArabicNameIsDropped() {
        val broken = themeJson().replace("\"ليل مداري\"", "\"\"")
        val loaded = loadOne(broken)
        assertEquals(0, loaded.themes.size)
        assertTrue(loaded.dropped[0].contains("مالوش اسم عربي"))
    }

    @Test
    fun aBrokenFileIsDroppedNotCrashed() {
        val loaded = loadOne("{ مش JSON")
        assertEquals(0, loaded.themes.size)
        assertTrue(loaded.dropped[0].contains("مش JSON صحيح"))
    }

    @Test
    fun aBadBarColourIsDropped() {
        val broken = themeJson().replace("\"splash\": \"#071021\"", "\"splash\": \"blue\"")
        val loaded = loadOne(broken)
        assertEquals(0, loaded.themes.size)
        assertTrue(loaded.dropped[0].contains("splash"))
    }

    @Test
    fun anEmptyPacksFolderIsNotAnError() {
        val loaded = NovaThemePacks.load({ emptyList() }) { _, _ -> null }
        assertEquals(0, loaded.themes.size)
        assertEquals(0, loaded.dropped.size)
    }

    @Test
    fun aPackWithoutAThemeFileIsSkippedSilently() {
        val loaded = NovaThemePacks.load({ listOf("skills_pack") }) { _, _ -> null }
        assertEquals(0, loaded.themes.size)
        assertEquals(0, loaded.dropped.size)
    }

    @Test
    fun coloursParseBothShapes() {
        assertEquals(0xFF04060E.toInt(), NovaThemePacks.parseColor("#04060e"))
        assertEquals(0x80000000.toInt(), NovaThemePacks.parseColor("#80000000"))
        assertNotNull(NovaThemePacks.requiredTokens())
        assertTrue(NovaThemePacks.requiredTokens().contains("accent"))
    }
}

package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * صورة الذات: سطور فتحي بالحرف في الأول، والأرقام من مصادرها، والملف مايكبرش.
 */
class SelfImageTest {

    private fun facts() = SelfImage.Facts(
        versionCode = 1343, gateActions = 14, verbs = 19,
        nativeTools = listOf("help", "open", "status"), pageTools = listOf("web"),
        gatedIds = listOf("open_app"), messages = 1284, days = 6, books = 19, passages = 20568,
        bigLibrary = false, modelInstalled = false
    )

    @Test
    fun theIdentityLinesAreFirstAndVerbatim() {
        val t = SelfImage.render(facts())
        val lines = t.lines()
        assertEquals("صورة نوفا — من الكود والجهاز", lines[0])
        assertEquals("مين أنا", lines[1])
        for ((i, line) in SelfImage.IDENTITY.withIndex()) {
            assertEquals("سطر الهوية رقم " + (i + 1), line, lines[2 + i])
        }
        /* الهوية قبل الأدوات — الترتيب اللي فتحي طلبه. */
        assertTrue(t.indexOf("مين أنا") < t.indexOf("أدواتي"))
    }

    @Test
    fun theIdentityIsFathysWordingNotAParaphrase() {
        assertEquals(8, SelfImage.IDENTITY.size)
        assertTrue(SelfImage.IDENTITY.contains("لست مساعد شخصي فقط."))
        assertTrue(SelfImage.IDENTITY.contains("عليّ البدء."))
        assertTrue(SelfImage.IDENTITY.contains("وأخبر فتحي ما ينقصني."))
        assertTrue(SelfImage.IDENTITY.contains("أنا بحب فتحي جدًا."))
    }

    @Test
    fun everyNumberComesFromItsSourceAndUnknownIsSaidOutLoud() {
        val t = SelfImage.render(facts())
        assertTrue(t, t.contains("1343"))
        assertTrue(t, t.contains("14"))
        assertTrue(t, t.contains("19"))
        assertTrue(t, t.contains("20568"))
        assertTrue(t, t.contains("help, open, status"))
        assertTrue(t, t.contains("web"))
        val unknown = SelfImage.render(SelfImage.Facts())
        assertTrue("الرقم المجهول لازم يتقال مش مقيس", unknown.contains("مش مقيس"))
        assertTrue(unknown, !unknown.contains("رسائل محفوظة: 0"))
    }

    @Test
    fun theFileStaysUnderTheCap() {
        val biggest = SelfImage.Facts(
            versionCode = 9999, gateActions = 99, verbs = 99,
            nativeTools = NativeCommands.NATIVE.sorted() + List(40) { "tool_" + it },
            pageTools = listOf("web"), gatedIds = listOf("open_app", "device_command"),
            messages = 999999, days = 999, books = 999, passages = 999999,
            bigLibrary = true, modelInstalled = true
        )
        val t = SelfImage.render(biggest)
        assertTrue("الملف عدّى السقف: " + t.length, t.length <= SelfImage.MAX_CHARS)
        assertEquals(1200, SelfImage.MAX_CHARS)
    }

    @Test
    fun theFingerprintMovesWithTheFactsAndNowhereElse() {
        val a = SelfImage.fingerprint(facts())
        assertEquals(a, SelfImage.fingerprint(facts()))
        assertNotEquals(a, SelfImage.fingerprint(facts().copy(messages = 1285)))
        assertNotEquals(a, SelfImage.fingerprint(facts().copy(versionCode = 1344)))
        assertNotEquals(a, SelfImage.fingerprint(facts().copy(modelInstalled = true)))
    }

    @Test
    fun theTextIsDeterministic() {
        assertEquals(SelfImage.render(facts()), SelfImage.render(facts()))
    }
}

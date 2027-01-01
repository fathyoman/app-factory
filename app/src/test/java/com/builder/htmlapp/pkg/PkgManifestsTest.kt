package com.builder.htmlapp.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * بيان الحزمة: الشكل والقواعد. التست بيشتغل على البيان التجريبي اللي في `qa/pkg-fixtures`
 * (اللي اتوقّع بـ`scripts/pkg-key.mjs`)، فلو الصيغة اتغيّرت في مكان واحد بس، التست بيفشل.
 */
class PkgManifestsTest {

    private fun fixture(name: String): String {
        val candidates = listOf(File("../qa/pkg-fixtures/$name"), File("qa/pkg-fixtures/$name"))
        for (f in candidates) if (f.exists()) return f.readText()
        throw AssertionError("مفيش qa/pkg-fixtures/$name")
    }

    private fun ok(text: String): PkgManifests.Parsed.Ok {
        val parsed = PkgManifests.parse(text)
        assertTrue("البيان اترفض: " + (parsed as? PkgManifests.Parsed.Rejected)?.why, parsed is PkgManifests.Parsed.Ok)
        return parsed as PkgManifests.Parsed.Ok
    }

    private fun why(text: String): String {
        val parsed = PkgManifests.parse(text)
        assertTrue("البيان اتقبل وهو المفروض يترفض", parsed is PkgManifests.Parsed.Rejected)
        return (parsed as PkgManifests.Parsed.Rejected).why
    }

    private fun base(vararg extra: String): String = buildString {
        appendLine("format 1")
        appendLine("id design.orbit")
        appendLine("type design")
        appendLine("version 3")
        appendLine("min_platform 1400")
        for (e in extra) appendLine(e)
        appendLine("file tokens.json 512 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
        appendLine("signature AAAA")
    }

    @Test
    fun theCommittedFixtureParses() {
        val m = ok(fixture("sample.manifest")).manifest
        assertEquals(1, m.format)
        assertEquals("design.test_theme", m.id)
        assertEquals("design", m.type)
        assertEquals(2, m.version)
        assertEquals(1400, m.minPlatform)
        assertEquals(listOf("android.permission.INTERNET"), m.permissions)
        assertEquals(1, m.deps.size)
        assertEquals("core.base", m.deps[0].id)
        assertEquals(1, m.files.size)
        assertEquals("tokens.json", m.files[0].name)
        assertEquals(512L, m.files[0].bytes)
        assertTrue(m.signature.length > 20)
    }

    @Test
    fun theBodyIsEverythingBeforeTheSignature() {
        val parsed = ok(fixture("sample.manifest"))
        assertTrue("الجسم لازم ينتهي بسطر جديد", parsed.body.endsWith("\n"))
        assertTrue("الجسم مالهوش علاقة بالتوقيع", !parsed.body.contains("signature "))
        assertEquals(parsed.body, PkgManifests.bodyOf(parsed.manifest))
    }

    @Test
    fun aManifestWithoutASignatureIsRejected() {
        val text = fixture("sample.manifest").lines().filter { !it.startsWith("signature ") }.joinToString("\n")
        assertTrue(why(text).contains("توقيع"))
    }

    @Test
    fun anEmptyOrMissingManifestIsRejectedWithAReason() {
        assertEquals("البيان فاضي", why(""))
        assertEquals("البيان فاضي", why("   \n\n"))
    }

    @Test
    fun anUnknownLineIsRejected() {
        assertTrue(why(base("color red")).contains("سطر مش معروف"))
    }

    @Test
    fun theIdMustMatchTheType() {
        val text = base().replace("id design.orbit", "id skills.orbit")
        assertTrue(why(text).contains("مش مطابق للنوع"))
    }

    @Test
    fun anUnknownTypeIsRejected() {
        val text = base().replace("type design", "type plugin").replace("id design.orbit", "id plugin.orbit")
        assertTrue(why(text).contains("نوع حزمة مش معروف"))
    }

    @Test
    fun aFileWithABadHashIsRejected() {
        val text = base().replace("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", "abc")
        assertTrue(why(text).contains("بصمة مش كاملة"))
    }

    @Test
    fun aFileWithATraversalNameIsRejected() {
        val text = base().replace("file tokens.json", "file ../tokens.json")
        assertTrue(why(text).contains("اسم ملف مش صالح"))
    }

    @Test
    fun aPackageWithoutFilesIsRejected() {
        val text = base().lines().filter { !it.startsWith("file ") }.joinToString("\n")
        assertTrue(why(text).contains("مفيهاش ولا ملف"))
    }

    @Test
    fun aDuplicateFileNameIsRejected() {
        val line = "file tokens.json 512 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        assertTrue(why(base(line)).contains("اسم ملف مكرر"))
    }

    @Test
    fun aPackageDependingOnItselfIsRejected() {
        assertTrue(why(base("dep design.orbit 1")).contains("بتعتمد على نفسها"))
    }

    @Test
    fun aFutureFormatIsRejected() {
        val text = base().replace("format 1", "format 9")
        assertTrue(why(text).contains("نسخة بيان مش مفهومة"))
    }

    @Test
    fun aPackageWithNoMinPlatformIsRejected() {
        val text = base().lines().filter { !it.startsWith("min_platform ") }.joinToString("\n")
        assertTrue(why(text).contains("أقل نسخة تطبيق"))
    }

    @Test
    fun theSamePermissionTwiceCountsOnce() {
        val m = ok(base("permission android.permission.CAMERA", "permission android.permission.CAMERA")).manifest
        assertEquals(1, m.permissions.size)
    }
}

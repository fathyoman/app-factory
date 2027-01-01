package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حفظ الملفات: الاسم بيتنضّف، والمكان محدود، والنجاح بيتأكد بقراءة راجعة.
 * أي ملف بيكتب بره مجلد التنزيلات أو باسم من كلام الموديل = عيب.
 */
class NovaFilesTest {

    /** محاكاة الـMediaStore: بتكتب في خريطة، وتقدر تغش. */
    private class FakeSink(
        var renameTo: String? = null,
        var corrupt: Boolean = false,
        var refuse: Boolean = false
    ) : NovaFiles.Sink {
        val files = LinkedHashMap<String, ByteArray>()

        override fun write(name: String, mime: String, bytes: ByteArray): NovaFiles.Written? {
            if (refuse) return null
            val real = renameTo ?: name
            files[real] = if (corrupt) bytes.copyOf().also { it[0] = (it[0] + 1).toByte() } else bytes
            return NovaFiles.Written(real, "/Download/Nova/" + real, bytes.size)
        }

        override fun readBack(name: String): ByteArray? = files[name]
    }

    @Test
    fun aPathFromTheModelCannotLeaveTheDownloadsFolder() {
        assertEquals("_etc_passwd.txt", NovaFiles.safeName("/etc/passwd"))
        for (raw in listOf("../../secret.txt", "..\\..\\windows\\x.txt", "/data/data/x.db", "a/b/c.txt")) {
            val n = NovaFiles.safeName(raw)
            assertTrue("مسار باقي في الاسم: " + n, !n.contains("/") && !n.contains("\\"))
            assertTrue("الاسم بيبدأ بنقطة: " + n, !n.startsWith("."))
            assertTrue("فيه .. في الاسم: " + n, !n.contains(".."))
        }
    }

    @Test
    fun controlCharactersAndIllegalSymbolsAreReplaced() {
        val n = NovaFiles.safeName("a\u0000b:c*d?e\"f|g<h>i.txt")
        assertTrue(n, n.none { it in "\u0000:*?\"|<>" })
    }

    @Test
    fun anEmptyNameGetsAFallbackAndAnExtension() {
        assertEquals("nova-file.txt", NovaFiles.safeName(""))
        assertEquals("nova-file.txt", NovaFiles.safeName("   "))
        assertEquals("nova-file.txt", NovaFiles.safeName(null))
    }

    @Test
    fun onlyTextLikeExtensionsSurvive() {
        assertEquals("setup.txt", NovaFiles.safeName("setup.exe"))
        assertEquals("script.txt", NovaFiles.safeName("script.sh"))
        assertEquals("notes.md", NovaFiles.safeName("notes.md"))
        assertEquals("data.json", NovaFiles.safeName("data.JSON"))
    }

    @Test
    fun aVeryLongNameIsCut() {
        val n = NovaFiles.safeName("x".repeat(300) + ".txt")
        assertTrue(n.length <= NovaFiles.MAX_NAME + 4)
        assertTrue(n.endsWith(".txt"))
    }

    @Test
    fun aGoodSaveIsVerifiedByReadingItBack() {
        val sink = FakeSink()
        val r = NovaFiles.save(sink, "ملاحظات.md", "# عنوان")
        assertTrue(r is NovaFiles.Result.Ok)
        assertEquals("# عنوان", String(sink.files["ملاحظات.md"]!!, Charsets.UTF_8))
    }

    @Test
    fun arabicContentSurvivesTheRoundTrip() {
        val sink = FakeSink()
        val text = "سطر أول\nسطر تاني \"بين علامات\""
        assertTrue(NovaFiles.save(sink, "نص.txt", text) is NovaFiles.Result.Ok)
        assertEquals(text, String(sink.files["نص.txt"]!!, Charsets.UTF_8))
    }

    @Test
    fun aFileSavedUnderAnotherNameIsAFailure() {
        val sink = FakeSink(renameTo = "تاني.txt")
        val r = NovaFiles.save(sink, "الأول.txt", "محتوى")
        assertTrue(r is NovaFiles.Result.Failed)
        assertTrue((r as NovaFiles.Result.Failed).message.contains("باسم تاني"))
    }

    @Test
    fun aFileThatReadsBackDifferentIsAFailure() {
        val r = NovaFiles.save(FakeSink(corrupt = true), "x.txt", "محتوى")
        assertTrue(r is NovaFiles.Result.Failed)
        assertTrue((r as NovaFiles.Result.Failed).message.contains("مش زي اللي اتكتب"))
    }

    @Test
    fun aSystemThatRefusesTheWriteIsAFailureNotACrash() {
        val r = NovaFiles.save(FakeSink(refuse = true), "x.txt", "محتوى")
        assertTrue(r is NovaFiles.Result.Failed)
    }

    @Test
    fun emptyContentIsRefusedBeforeTouchingTheDisk() {
        val sink = FakeSink()
        assertTrue(NovaFiles.save(sink, "x.txt", "   ") is NovaFiles.Result.Failed)
        assertTrue(sink.files.isEmpty())
    }

    @Test
    fun theToolSaysSavedOnlyWhenTheFileIsThere() {
        val sink = FakeSink()
        val tool = NativeFileSkills.build(true, sink, null).first()
        val (ok, text) = tool.execute(mapOf("name" to "تقرير.txt", "text" to "محتوى"))
        assertTrue(ok)
        assertTrue(text.contains("اتقرا تاني"))
        assertTrue(sink.files.containsKey("تقرير.txt"))
    }

    @Test
    fun theFileToolIsOffWhenItsSinkIsMissing() {
        assertEquals(0, NativeFileSkills.build(true, null, null).size)
        assertEquals(0, NativeFileSkills.build(false, FakeSink(), null).size)
        /* أداتين دلوقت: create_file وread_file. */
        assertEquals(2, NativeFileSkills.build(true, FakeSink(), null).size)
    }
}

package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * read_file: بيقرا من التنزيلات بس، وبيرفض الملفات اللي مش نص، وبيقول لما بيقص.
 */
class NativeFileReadTest {

    private class FakeSink(var files: MutableMap<String, ByteArray> = HashMap()) : NovaFiles.Sink {
        override fun write(name: String, mime: String, bytes: ByteArray): NovaFiles.Written? {
            files[name] = bytes
            return NovaFiles.Written(name, "التنزيلات", bytes.size)
        }
        override fun readBack(name: String): ByteArray? = files[name]
    }

    private fun run(sink: NovaFiles.Sink, args: Map<String, String>): Pair<Boolean, String> =
        NativeFileSkills.build(true, sink, null).first { it.id == "read_file" }.execute(args)

    private fun runWithReader(sink: NovaFiles.Sink, reader: NovaFiles.Reader, args: Map<String, String>) =
        NativeFileSkills.build(true, sink, reader).first { it.id == "read_file" }.execute(args)

    /** التنزيلات فيها ملفات مش من الجلسة دي: الـReader هو اللي بيقراها. */
    private class ExistingFiles(var files: Map<String, ByteArray> = emptyMap()) : NovaFiles.Reader {
        val asked = ArrayList<String>()
        override fun readExisting(name: String): ByteArray? {
            asked.add(name)
            return files[name]
        }
    }

    @Test
    fun bothFileToolsAreThereAndTheIdIsReadFile() {
        assertEquals(
            listOf("create_file", "read_file"),
            NativeFileSkills.build(true, FakeSink(), null).map { it.id }
        )
        assertEquals(0, NativeFileSkills.build(true, null, null).size)
    }

    @Test
    fun aNameIsRequired() {
        val (ok, text) = run(FakeSink(), emptyMap())
        assertTrue(!ok)
        assertTrue(text.contains("اسم الملف"))
    }

    @Test
    fun aMissingFileSaysSoAndNothingIsInvented() {
        val (ok, text) = run(FakeSink(), mapOf("name" to "مش-موجود.txt"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش ملف"))
    }

    @Test
    fun anEmptyFileIsReadAsEmpty() {
        val sink = FakeSink(mutableMapOf("فاضي.txt" to ByteArray(0)))
        val (ok, text) = run(sink, mapOf("name" to "فاضي.txt"))
        assertTrue(ok)
        assertTrue(text.contains("فاضي"))
    }

    @Test
    fun aBinaryFileIsRefusedNotFakedAsText() {
        /* safeName بيحوّل أي امتداد مش مسموح لـtxt، فالملف بيتخزّن بالاسم المنضّف. */
        val key = NovaFiles.safeName("صورة.png")
        val sink = FakeSink(mutableMapOf(key to byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)))
        val (ok, text) = run(sink, mapOf("name" to "صورة.png"))
        assertTrue(!ok)
        assertTrue(text.contains("مش ملف نصي"))
    }

    @Test
    fun aTextFileComesBackWhole() {
        val sink = FakeSink(mutableMapOf("ملاحظات.txt" to "سطر أول\nسطر تاني".toByteArray()))
        val (ok, text) = run(sink, mapOf("name" to "ملاحظات.txt"))
        assertTrue(ok)
        assertTrue(text.contains("سطر أول"))
        assertTrue(text.contains("سطر تاني"))
    }

    @Test
    fun aLongFileIsCutAndSaysItWasCut() {
        val big = "ا".repeat(NativeFileSkills.READ_CAP + 500)
        val sink = FakeSink(mutableMapOf("كبير.txt" to big.toByteArray()))
        val (ok, text) = run(sink, mapOf("name" to "كبير.txt"))
        assertTrue(ok)
        assertTrue(text.contains("اتقص"))
        assertTrue(text.length < big.length)
    }

    @Test
    fun theFileWrittenByCreateFileCanBeReadBack() {
        val sink = FakeSink()
        val create = NativeFileSkills.build(true, sink, null).first { it.id == "create_file" }
        assertTrue(create.execute(mapOf("name" to "خطة.txt", "text" to "الخطة")).first)
        val (ok, text) = run(sink, mapOf("name" to "خطة.txt"))
        assertTrue(ok)
        assertTrue(text.contains("الخطة"))
    }

    @Test
    fun aFileThatExistsInDownloadsIsReadEvenIfThisSessionDidNotWriteIt() {
        val sink = FakeSink()  /* الذاكرة فاضية: الملف اتكتب في جلسة قديمة */
        val reader = ExistingFiles(mapOf("قديم.txt" to "محتوى قديم".toByteArray()))
        val (ok, text) = runWithReader(sink, reader, mapOf("name" to "قديم.txt"))
        assertTrue("المفروض يتقرا من التنزيلات: " + text, ok)
        assertTrue(text.contains("محتوى قديم"))
        assertEquals(listOf("قديم.txt"), reader.asked)
    }

    @Test
    fun withoutAReaderTheMissingFileIsStillReportedHonestly() {
        val (ok, text) = run(FakeSink(), mapOf("name" to "قديم.txt"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش ملف"))
    }
}

package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** النسخ الاحتياطي: الكلام اللي فا بيقراه بعد كل زرار، من أرقام حقيقية. */
class NovaBackupTest {

    private class Mem : NovaStore {
        val rows = LinkedHashMap<Long, StoreRecord>()
        var next = 1L
        override fun insert(table: String, values: Map<String, Any?>): Long {
            val id = next++
            val f = LinkedHashMap<String, String?>()
            f[NovaStoreSchema.ID] = id.toString()
            for ((k, v) in values) f[k] = canon(v)
            rows[id] = StoreRecord(table, id, f)
            return id
        }
        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int = 0
        override fun read(table: String, id: Long): StoreRecord? = rows[id]
        override fun readAll(table: String): List<StoreRecord> = rows.values.filter { it.table == table }
        override fun count(table: String): Int = readAll(table).size
    }

    private val ts = 1_767_000_000_000L

    @Test
    fun theExportFileIsNamedLikeThePageOne() {
        assertTrue(NovaBackup.exportName(ts).startsWith("nova-export-"))
        assertTrue(NovaBackup.exportName(ts).endsWith(".json"))
    }

    @Test
    fun aCompleteExportSaysWhatWasWritten() {
        val msg = NovaBackup.exported("nova-export-x.json", 1234, true)
        assertTrue(msg.contains("nova-export-x.json"))
        assertTrue(msg.contains("1234"))
        assertTrue(msg.contains("اتقرت تاني"))
    }

    @Test
    fun anIncompleteExportIsNotCalledAValidBackup() {
        val msg = NovaBackup.exported("nova-export-x.json", 10, false)
        assertTrue(msg.contains("ناقص"))
        assertTrue(!msg.contains("اتحفظت نسخة احتياطية"))
    }

    @Test
    fun theImportReportCarriesTheRealCounts() {
        val r = NovaImport.Report(
            inserted = mapOf("aiNotes" to 2, "aiTasks" to 1),
            skipped = mapOf("aiNotes" to 3),
            failed = emptyList(),
            skippedKeys = emptyList()
        )
        val text = NovaBackup.importReport(r)
        assertTrue(text.contains("دخل: 3"))
        assertTrue(text.contains("اتخطى"))
        assertTrue(text.contains("3"))
        assertTrue(text.contains("خلص"))
    }

    @Test
    fun failuresAndUnknownKeysAreNamed() {
        val r = NovaImport.Report(
            inserted = emptyMap(),
            skipped = emptyMap(),
            failed = listOf("aiNotes: المخزن رفض"),
            skippedKeys = listOf("aiPacks")
        )
        val text = NovaBackup.importReport(r)
        assertTrue(text.contains("فشلت"))
        assertTrue(text.contains("aiNotes: المخزن رفض"))
        assertTrue(text.contains("aiPacks"))
    }

    @Test
    fun aRoundTripThroughTheBackupTextKeepsTheNotes() {
        val src = Mem()
        src.insert("notes", mapOf("ts" to ts, "text" to "ملاحظة مهمة"))
        val dst = Mem()
        val text = NovaBackup.importText(NovaBackup.exportText(src, ts), VerifiedWrite(dst), dst)
        assertTrue(text.contains("دخل: 1"))
        assertEquals("ملاحظة مهمة", dst.readAll("notes").single().text("text"))
    }

    @Test
    fun aGarbageFileIsRefusedWithAReasonAndNothingIsWritten() {
        val dst = Mem()
        val text = NovaBackup.importText("{ ليس هذا ملف تصدير", VerifiedWrite(dst), dst)
        assertTrue(text.contains("ناقص") || text.contains("مش مفهوم"))
        assertTrue(dst.rows.isEmpty())
    }
}

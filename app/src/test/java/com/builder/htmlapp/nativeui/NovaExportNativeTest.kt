package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * التصدير الجديد: كل مفاتيح الصفحة موجودة، والاستيراد بيرجّع نفس عدد الصفوف.
 */
class NovaExportNativeTest {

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
    fun everyPageKeyIsWrittenSoTheImportAcceptsTheFile() {
        val json = NovaExportNative.build(Mem(), ts)
        assertEquals(NovaStoreSchema.pageDataKeys.sorted(), NovaExportNative.writtenKeys().sorted())
        assertTrue("الملف لازم يبقى كامل", NovaExportNative.complete(json))
        assertTrue(NovaImport.parse(json) != null)
    }

    @Test
    fun anEmptyStoreStillExportsACompleteFile() {
        val json = NovaExportNative.build(Mem(), ts)
        val root = NovaImport.parse(json)
        assertNotNull(root)
        assertTrue(json.contains("\"aiNotes\":\"[]\""))
        assertTrue(json.contains("\"aiPacks\":\"[]\""))
    }

    @Test
    fun notesTasksAndKnowledgeSurviveARoundTrip() {
        val src = Mem()
        src.insert("notes", mapOf("ts" to ts, "text" to "اشتري لبن"))
        src.insert("tasks", mapOf("title" to "اتصل بالبنك", "priority" to 1L, "due" to "غداً", "done" to 0L, "created_ts" to ts, "done_ts" to 0L))
        src.insert("kb", mapOf("ts" to ts, "title" to "القهوة", "body" to "سادة", "tags" to "fact"))
        src.insert("decisions", mapOf("ts" to ts, "decision" to "أرخص", "reason" to "الفرق كبير", "project" to ""))

        val json = NovaExportNative.build(src, ts)
        val dst = Mem()
        val report = NovaImport.run(json, VerifiedWrite(dst), dst)

        assertTrue("الاستيراد فشل: " + report.failed, report.ok)
        assertEquals(1, dst.readAll("notes").size)
        assertEquals("اشتري لبن", dst.readAll("notes").single().text("text"))
        assertEquals(1, dst.readAll("tasks").size)
        assertEquals("اتصل بالبنك", dst.readAll("tasks").single().text("title"))
        assertEquals(1L, dst.readAll("tasks").single().number("priority"))
        assertEquals(1, dst.readAll("kb").size)
        assertEquals("سادة", dst.readAll("kb").single().text("body"))
        assertEquals(1, dst.readAll("decisions").size)
        assertEquals("الفرق كبير", dst.readAll("decisions").single().text("reason"))
    }

    @Test
    fun tasbeehGoesOutAsADayNameMapAndComesBack() {
        val src = Mem()
        src.insert("tasbeeh", mapOf("day" to "2027-01-01", "name" to "سبحان الله", "count" to 33L))
        val json = NovaExportNative.build(src, ts)
        assertTrue(json.contains("2027-01-01|سبحان الله"))

        val dst = Mem()
        val report = NovaImport.run(json, VerifiedWrite(dst), dst)
        assertTrue(report.ok)
        val row = dst.readAll("tasbeeh").single()
        assertEquals("سبحان الله", row.text("name"))
        assertEquals(33L, row.number("count"))
    }

    @Test
    fun aProjectGoesOutWithItsTasksAndLog() {
        val src = Mem()
        val pid = src.insert("projects", mapOf("name" to "نوفا", "goal" to "كلها كوتلن", "created_ts" to ts))
        src.insert("project_tasks", mapOf("project_id" to pid, "text" to "باتش ١", "done" to 1L, "done_ts" to 0L))
        src.insert("project_log", mapOf("project_id" to pid, "day" to "2027-01-01", "entry" to "خلص"))

        val dst = Mem()
        val report = NovaImport.run(NovaExportNative.build(src, ts), VerifiedWrite(dst), dst)
        assertTrue(report.ok)
        assertEquals(1, dst.readAll("projects").size)
        val newId = dst.readAll("projects").single().id
        assertEquals(1, dst.readAll("project_tasks").count { it.number("project_id") == newId })
        assertEquals(1, dst.readAll("project_log").count { it.number("project_id") == newId })
    }

    @Test
    fun anEmptyStoreImportsToNothingWithoutFailing() {
        val dst = Mem()
        val report = NovaImport.run(NovaExportNative.build(Mem(), ts), VerifiedWrite(dst), dst)
        assertTrue(report.ok)
        assertEquals(0, report.totalInserted)
    }

    @Test
    fun theFileNameIsTheSameShapeThePageUsed() {
        assertTrue(NovaExportNative.fileName(ts).startsWith("nova-export-"))
        assertTrue(NovaExportNative.fileName(ts).endsWith(".json"))
    }
}

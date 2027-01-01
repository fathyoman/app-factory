package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المستورد: ملف ناقص بيترفض كله، الإضافة بس، التكرار بيتخطى، وكل صف بيتقرا تاني.
 */
class NovaImportTest {

    private class Mem(var lie: Boolean = false) : NovaStore {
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
        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val old = rows[id] ?: return 0
            val f = LinkedHashMap(old.fields)
            for ((k, v) in changes) f[k] = canon(v)
            rows[id] = old.copy(fields = f)
            return 1
        }
        override fun read(table: String, id: Long): StoreRecord? = if (lie) null else rows[id]
        override fun readAll(table: String): List<StoreRecord> = rows.values.filter { it.table == table }
        override fun count(table: String): Int = readAll(table).size
    }

    private fun full(extra: Map<String, String> = emptyMap()): String {
        val base = LinkedHashMap<String, String>()
        for (k in NovaStoreSchema.pageDataKeys) base[k] = "[]"
        base.putAll(extra)
        val keys = base.entries.joinToString(",") { "\"" + it.key + "\":" + quote(it.value) }
        return "{\"ts\":1,\"keys\":{" + keys + "}}"
    }

    private fun quote(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun import(raw: String?, store: Mem) = NovaImport.run(raw, VerifiedWrite(store), store)

    @Test
    fun anIncompleteFileIsRefusedAndNothingIsWritten() {
        val store = Mem()
        val r = import("{\"ts\":1,\"keys\":{\"aiNotes\":\"[]\"}}", store)
        assertTrue(!r.ok)
        assertEquals(0, r.totalInserted)
        assertEquals(0, store.rows.size)
    }

    @Test
    fun aFileWithAnErrorInsideIsRefused() {
        val store = Mem()
        val r = import(full().replace("{\"ts\":1,", "{\"ts\":1,\"error\":\"boom\","), store)
        assertTrue(!r.ok)
        assertEquals(0, store.rows.size)
    }

    @Test
    fun notesAreImportedWithTheirTimeAndText() {
        val store = Mem()
        val r = import(full(mapOf("aiNotes" to "[{\"ts\":1700000000000,\"text\":\"اشتري لبن\"}]")), store)
        assertTrue(r.failed.toString() + " / " + r.inserted, r.ok)
        assertEquals(1, r.inserted["aiNotes"])
        val row = store.readAll("notes").first()
        assertEquals("اشتري لبن", row.text("text"))
        assertEquals("1700000000000", row.fields["ts"])
    }

    @Test
    fun tasksKeepTheirPriorityAndDoneState() {
        val store = Mem()
        val r = import(full(mapOf("aiTasks" to "[{\"title\":\"ادفع\",\"p\":9,\"due\":\"2027-01-05\",\"done\":true}]")), store)
        assertTrue(r.ok)
        val t = store.readAll("tasks").first()
        assertEquals("3", t.fields["priority"])
        assertEquals("1", t.fields["done"])
        assertEquals("2027-01-05", t.text("due"))
    }

    @Test
    fun runningTheSameFileTwiceInsertsNothingTheSecondTime() {
        val store = Mem()
        val raw = full(mapOf("aiNotes" to "[{\"ts\":1,\"text\":\"ملاحظة\"}]"))
        val first = import(raw, store)
        assertEquals(1, first.totalInserted)
        val second = import(raw, store)
        assertEquals(0, second.totalInserted)
        assertEquals(1, second.totalSkipped)
        assertEquals(1, store.count("notes"))
    }

    @Test
    fun existingDataIsNeverRemoved() {
        val store = Mem()
        store.insert("notes", mapOf("ts" to 5L, "text" to "قديمة"))
        import(full(mapOf("aiNotes" to "[{\"ts\":9,\"text\":\"جديدة\"}]")), store)
        assertEquals(2, store.count("notes"))
    }

    @Test
    fun aProjectBringsItsTasksAndLogWithIt() {
        val store = Mem()
        val projects = "[{\"name\":\"نوفا\",\"goal\":\"كوتلن\",\"created\":5," +
            "\"tasks\":[{\"t\":\"المخزن\",\"done\":true},{\"t\":\"الأدوات\",\"done\":false}]," +
            "\"log\":[{\"d\":\"2027-01-01\",\"e\":\"خلصت المخزن\"}]}]"
        val r = import(full(mapOf("aiProjects" to projects)), store)
        assertTrue(r.ok)
        assertEquals(1, store.count("projects"))
        assertEquals(2, store.count("project_tasks"))
        assertEquals(1, store.count("project_log"))
        val pid = store.readAll("projects").first().id.toString()
        assertTrue(store.readAll("project_tasks").all { it.fields["project_id"] == pid })
    }

    @Test
    fun theCounterMapIsSplitIntoDaysAndNames() {
        val store = Mem()
        val r = import(full(mapOf("aiTasbeeh" to "{\"2027-01-01|سبحان الله\":33}")), store)
        assertTrue(r.ok)
        val row = store.readAll("tasbeeh").first()
        assertEquals("2027-01-01", row.text("day"))
        assertEquals("سبحان الله", row.text("name"))
        assertEquals("33", row.fields["count"])
    }

    @Test
    fun importedSkillsLandAsPendingDrafts() {
        val store = Mem()
        val r = import(full(mapOf("aiCustomSkills" to "[{\"name\":\"تلخيص\",\"text\":\"لخص\",\"when\":\"لما أطلب\"}]")), store)
        assertTrue(r.ok)
        assertEquals("pending", store.readAll("skills").first().text("status"))
    }

    @Test
    fun keysWithoutATableAreNamedInsteadOfDroppedSilently() {
        val store = Mem()
        val r = import(full(mapOf("aiReminders" to "[{\"id\":1,\"title\":\"حاجة\"}]")), store)
        assertTrue(r.ok)
        assertTrue("لازم يتقال إن فيه مفتاح ماتستوردش", r.skippedKeys.contains("aiReminders"))
    }

    @Test
    fun aStoreThatDoesNotReadBackMakesTheImportFailLoudly() {
        val store = Mem(lie = true)
        val r = import(full(mapOf("aiNotes" to "[{\"ts\":1,\"text\":\"ملاحظة\"}]")), store)
        assertTrue(!r.ok)
        assertEquals(0, r.totalInserted)
        assertTrue(r.failed.first().startsWith("aiNotes"))
    }

    @Test
    fun garbageIsRefusedWithoutThrowing() {
        val store = Mem()
        assertTrue(!import("not json at all", store).ok)
        assertTrue(!import(null, store).ok)
        assertEquals(0, store.rows.size)
    }
}

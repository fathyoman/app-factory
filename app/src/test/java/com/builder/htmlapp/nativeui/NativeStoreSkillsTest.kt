package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أدوات المخزن: الباب (المفتاح) والرد (من القرص) والكتابة (اللي بيتحفظ فعلًا).
 */
class NativeStoreSkillsTest {

    /** مخزن في الذاكرة. [lie] بيخلي القراءة بعد الكتابة ترجّع فاضي — عشان نتأكد إن الأداة بتفشل. */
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

    private fun tools(store: NovaStore, enabled: Boolean = true) =
        NativeStoreSkills.build(enabled, VerifiedWrite(store), store) { 1000L }

    private fun run(store: NovaStore, id: String, args: Map<String, String> = emptyMap()): Pair<Boolean, String> {
        val t = tools(store).firstOrNull { it.id == id } ?: error("مفيش أداة اسمها " + id)
        return t.execute(args)
    }

    @Test
    fun theFlagOffMeansNoToolsAtAll() {
        val store = Mem()
        assertEquals(emptyList<String>(), NativeStoreSkills.ids(false, VerifiedWrite(store), store))
    }

    @Test
    fun theFlagOnRegistersExactlyTheseSevenTools() {
        val store = Mem()
        assertEquals(
            listOf("save_note", "list_notes", "add_task", "list_tasks", "complete_task", "add_routine", "list_routines"),
            NativeStoreSkills.ids(true, VerifiedWrite(store), store)
        )
    }

    @Test
    fun everyStoreToolIsSafeAndNeedsNoApproval() {
        for (t in tools(Mem())) assertEquals("أداة مخزن مش SAFE: " + t.id, Risk.SAFE, t.risk(emptyMap()))
    }

    @Test
    fun savingANoteWritesItAndTheReplyComesFromTheRowOnDisk() {
        val store = Mem()
        val (ok, text) = run(store, "save_note", mapOf("text" to "اشتري لبن"))
        assertTrue(ok)
        assertEquals("اتحفظت ملاحظة رقم 1: اشتري لبن", text)
        assertEquals("اشتري لبن", store.readAll("notes").first().text("text"))
    }

    @Test
    fun aStoreThatDoesNotReadBackMakesTheToolFailNotSaySaved() {
        val store = Mem(lie = true)
        val (ok, text) = run(store, "save_note", mapOf("text" to "حاجة"))
        assertTrue("الأداة قالت نجحت وهي مش حافظة", !ok)
        assertTrue("رسالة نجاح في حالة فشل: " + text, !text.contains("اتحفظت"))
        assertTrue(text.contains("ما اتأكدتش") || text.contains("مفيش صف"))
    }

    @Test
    fun anEmptyNoteIsRefusedBeforeAnyWrite() {
        val store = Mem()
        val (ok, text) = run(store, "save_note", mapOf("text" to "   "))
        assertTrue(!ok)
        /* البوابة بترفض الوسيط الفاضي قبل ما توصل للتخزين، والرسالة بتسمّي الوسيط. */
        assertTrue(text.contains("text"))
        assertEquals(0, store.count("notes"))
    }

    @Test
    fun aTaskIsStoredWithItsPriorityAndStartsOpen() {
        val store = Mem()
        val (ok, text) = run(store, "add_task", mapOf("title" to "ادفع الكهربا", "priority" to "1"))
        assertTrue(ok)
        assertEquals("اتضافت مهمة رقم 1: ادفع الكهربا", text)
        val t = store.readAll("tasks").first()
        assertEquals("1", t.fields["priority"])
        assertEquals("0", t.fields["done"])
    }

    @Test
    fun aPriorityOutsideTheRangeIsClampedNotStored() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "مهمة", "priority" to "9"))
        assertEquals("3", store.readAll("tasks").first().fields["priority"])
    }

    @Test
    fun listingTasksShowsOpenOnesOnly() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "أولى"))
        run(store, "add_task", mapOf("title" to "تانية"))
        run(store, "complete_task", mapOf("index" to "1"))
        val (ok, text) = run(store, "list_tasks")
        assertTrue(ok)
        assertTrue(text.contains("تانية"))
        assertTrue(!text.contains("أولى"))
    }

    @Test
    fun completingATaskClosesItAndSaysItsTitleFromDisk() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "اقرأ صفحة"))
        val (ok, text) = run(store, "complete_task", mapOf("index" to "1"))
        assertTrue(ok)
        assertEquals("اتقفلت مهمة رقم 1: اقرأ صفحة", text)
        assertEquals("1", store.read("tasks", 1L)!!.fields["done"])
    }

    @Test
    fun completingANonExistentTaskIsAFailure() {
        val store = Mem()
        val (ok, text) = run(store, "complete_task", mapOf("index" to "4"))
        assertTrue(!ok)
        assertTrue(text.contains("رقم غير صحيح"))
    }

    @Test
    fun aRoutineWithABadTimeIsRefusedAndNothingIsStored() {
        val store = Mem()
        val (ok, text) = run(store, "add_routine", mapOf("time" to "25", "prompt" to "اقرا"))
        assertTrue(!ok)
        assertTrue(text.contains("HH:MM"))
        assertEquals(0, store.count("routines"))
    }

    @Test
    fun aRoutineWithAGoodTimeIsStoredAndListed() {
        val store = Mem()
        assertTrue(run(store, "add_routine", mapOf("time" to "07:30", "prompt" to "اذكار الصباح")).first)
        val (ok, text) = run(store, "list_routines")
        assertTrue(ok)
        assertTrue(text.contains("07:30"))
        assertTrue(text.contains("اذكار الصباح"))
    }

    @Test
    fun listingNotesGivesNewestFirstAndRespectsTheLimit() {
        val store = Mem()
        for (i in 1..3) run(store, "save_note", mapOf("text" to ("ملاحظة " + i)))
        val (ok, text) = run(store, "list_notes", mapOf("limit" to "2"))
        assertTrue(ok)
        assertEquals("1. ملاحظة 3\n2. ملاحظة 2", text)
    }

    @Test
    fun aMissingRequiredArgumentIsRefusedWithItsName() {
        val store = Mem()
        val (ok, text) = run(store, "add_task", emptyMap())
        assertTrue(!ok)
        assertTrue(text.contains("title"))
    }
}

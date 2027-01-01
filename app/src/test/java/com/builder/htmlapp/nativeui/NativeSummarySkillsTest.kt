package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ملخص الصبح: من بيانات فا هو، ومفيش اختراع لما تكون فاضية. */
class NativeSummarySkillsTest {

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

    private class FakeRem(var items: List<NativeReminderSkills.Item> = emptyList()) :
        NativeReminderSkills.Reminders {
        override fun schedule(text: String, seconds: Long): NativeReminderSkills.Reminder? = null
        override fun pending() = items
        override fun cancel(id: Int) = true
        override fun format(dueAt: Long) = "٠٩:٣٠"
    }

    private fun run(store: Mem, rem: FakeRem) =
        NativeSummarySkills.build(true, store, rem).single().execute(emptyMap())

    @Test
    fun theToolIsOffWithoutStoreOrReminders() {
        assertEquals(0, NativeSummarySkills.build(true, null, FakeRem()).size)
        assertEquals(0, NativeSummarySkills.build(true, Mem(), null).size)
        assertEquals(0, NativeSummarySkills.build(false, Mem(), FakeRem()).size)
        assertEquals(listOf("morning_summary"), NativeSummarySkills.build(true, Mem(), FakeRem()).map { it.id })
    }

    @Test
    fun anEmptyDaySaysSoInsteadOfInventingItems() {
        val (ok, text) = run(Mem(), FakeRem())
        assertTrue(ok)
        assertTrue(text.contains("صباح الخير"))
        assertTrue(text.contains("مفيش تذكيرات"))
    }

    @Test
    fun theSummaryCarriesRemindersOpenTasksAndRoutines() {
        val store = Mem()
        store.insert("tasks", mapOf("title" to "مهمة مفتوحة", "priority" to 2L, "due" to "", "done" to 0L, "created_ts" to 0L, "done_ts" to 0L))
        store.insert("tasks", mapOf("title" to "مهمة خلصت", "priority" to 2L, "due" to "", "done" to 1L, "created_ts" to 0L, "done_ts" to 0L))
        store.insert("routines", mapOf("time_hhmm" to "07:00", "prompt" to "قراءة", "last_done_day" to ""))
        val rem = FakeRem(listOf(NativeReminderSkills.Item(1, "اشرب مياه", 1_700_000_000_000L)))

        val (ok, text) = run(store, rem)
        assertTrue(ok)
        assertTrue(text.contains("اشرب مياه"))
        assertTrue(text.contains("مهمة مفتوحة"))
        assertTrue(!text.contains("مهمة خلصت"))
        assertTrue(text.contains("قراءة"))
    }

    @Test
    fun theListsAreCappedAndTheRestIsCounted() {
        val store = Mem()
        for (i in 1..8) {
            store.insert("tasks", mapOf("title" to "مهمة $i", "priority" to 2L, "due" to "", "done" to 0L, "created_ts" to 0L, "done_ts" to 0L))
        }
        val (ok, text) = run(store, FakeRem())
        assertTrue(ok)
        assertTrue(text.contains("8"))
        assertTrue(text.contains("كمان"))
    }
}

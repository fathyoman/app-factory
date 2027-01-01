package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** مصفوفة القرار وتقرير الأسبوع: حساب من بيانات موجودة، مش تخمين. */
class NativeThinkSkillsTest {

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

    private val now = 1_700_000_000_000L

    @Test
    fun theMatrixRanksByTheWeightedTotal() {
        val (ok, text) = NativeThinkSkills.matrix("سريع:9,3\nرخيص:4,9", "0.6,0.4")
        assertTrue(ok)
        /* سريع = 9*0.6 + 3*0.4 = 6.6 · رخيص = 4*0.6 + 9*0.4 = 6.0 */
        assertTrue(text.indexOf("سريع") < text.indexOf("رخيص"))
        assertTrue(text.contains("6.60"))
        assertTrue(text.contains("← الأعلى"))
    }

    @Test
    fun aCountMismatchIsRefusedWithTheReason() {
        val (ok, text) = NativeThinkSkills.matrix("أ:1,2", "0.5")
        assertTrue(!ok)
        assertTrue(text.contains("لازم يتساووا"))
    }

    @Test
    fun aNonNumberIsRefused() {
        val (ok, text) = NativeThinkSkills.matrix("أ:واحد,2", "0.5,0.5")
        assertTrue(!ok)
        assertTrue(text.contains("مش رقم"))
    }

    @Test
    fun noOptionsIsRefused() {
        assertTrue(!NativeThinkSkills.matrix("", "1").first)
    }

    @Test
    fun theWeeklyReportCountsFromTheStore() {
        val store = Mem()
        store.insert("tasks", mapOf("title" to "أ", "done" to 1L))
        store.insert("tasks", mapOf("title" to "ب", "done" to 0L))
        store.insert("time_log", mapOf("ts" to now - 1000L, "day" to "2027-01-01", "activity" to "قراية", "minutes" to 45L))
        store.insert("wird", mapOf("ts" to now - 1000L, "day" to "2027-01-01", "item" to "ورد", "amount" to ""))
        store.insert("hifz", mapOf("ts" to now - 1000L, "day" to "2027-01-01", "kind" to "حفظ", "entry" to "البقرة"))
        store.insert("muhasaba", mapOf("day" to "2027-01-01", "score" to 8L, "good" to "", "improve" to ""))
        val (ok, text) = NativeThinkSkills.weekly(store, now, 7)
        assertTrue(ok)
        assertTrue(text.contains("خلصت 1 ومفتوحة 1"))
        assertTrue(text.contains("وقت مسجل: 45 دقيقة"))
        assertTrue(text.contains("أيام الورد: 1 من 7"))
        assertTrue(text.contains("مدخلات الحفظ: 1"))
        assertTrue(text.contains("8.0/10"))
    }

    @Test
    fun theWeeklyReportOnAnEmptyStoreSaysZeroesNotFailure() {
        val (ok, text) = NativeThinkSkills.weekly(Mem(), now, 7)
        assertTrue(ok)
        assertTrue(text.contains("خلصت 0"))
        assertTrue(text.contains("مفيش"))
    }

    @Test
    fun oldEntriesFallOutsideTheWindow() {
        val store = Mem()
        store.insert("time_log", mapOf("ts" to now - 30L * 86_400_000L, "day" to "2026-12-01", "activity" to "قديم", "minutes" to 300L))
        val (_, text) = NativeThinkSkills.weekly(store, now, 7)
        assertTrue(text.contains("وقت مسجل: 0 دقيقة"))
    }

    /* الأداتين بيتنادوا من نفس المكان اللي الموديل بينادي منه — مش الدالة الداخلية بس. */
    @Test
    fun theDecisionMatrixToolItselfRanksAndRefusesBadInput() {
        val tools = NativeThinkSkills.build(true, Mem()) { now }
        val matrix = tools.first { it.id == "decision_matrix" }
        val (ok, text) = matrix.execute(mapOf("options" to "سريع:9,3\nرخيص:4,9", "weights" to "0.6,0.4"))
        assertTrue(ok)
        assertTrue(text.contains("سريع"))
        assertTrue(!matrix.execute(mapOf("options" to "أ:1,2", "weights" to "0.5")).first)
    }

    @Test
    fun theWeeklyReportToolItselfCountsFromTheStore() {
        val store = Mem()
        /* التقرير بيعدّ المهام والوقت والورد والحفظ — فبندخل الصفوف اللي بيعدّها فعلًا. */
        store.insert("tasks", mapOf("title" to "مهمة", "priority" to 2L, "due" to "", "done" to 1L, "created_ts" to 0L, "done_ts" to 0L))
        store.insert("time_log", mapOf("ts" to now, "day" to "2027-01-01", "activity" to "شغل", "minutes" to 45L))
        val tools = NativeThinkSkills.build(true, store) { now }
        val weekly = tools.first { it.id == "weekly_report" }
        val (ok, text) = weekly.execute(mapOf("days" to "7"))
        assertTrue(ok)
        assertTrue(text.contains("خلصت 1"))
        assertTrue(text.contains("45"))
    }
}

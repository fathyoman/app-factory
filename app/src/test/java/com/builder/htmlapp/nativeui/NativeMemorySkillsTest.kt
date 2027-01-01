package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الذاكرة: الحقيقة بتتسجّل وتتقرا، والبحث بيرجّع من أنهي جدول جه. */
class NativeMemorySkillsTest {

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

    private fun tools(store: Mem) = NativeMemorySkills.build(true, VerifiedWrite(store), store) { now }

    private fun run(store: Mem, id: String, args: Map<String, String>) =
        tools(store).first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutStoreOrWrite() {
        val s = Mem()
        assertEquals(0, NativeMemorySkills.build(false, VerifiedWrite(s), s) { now }.size)
        assertEquals(0, NativeMemorySkills.build(true, null, s) { now }.size)
        assertEquals(0, NativeMemorySkills.build(true, VerifiedWrite(s), null) { now }.size)
        assertEquals(listOf("fact_add", "recall"), tools(s).map { it.id })
    }

    @Test
    fun aFactIsStoredVerifiedAndTagged() {
        val s = Mem()
        val (ok, text) = run(s, "fact_add", mapOf("text" to "بيحب القهوة السادة"))
        assertTrue(ok)
        assertTrue(text.contains("اتسجّلت حقيقة"))
        assertTrue(text.contains("بيحب القهوة السادة"))
        val row = s.readAll("kb").single()
        assertEquals("fact", row.text("tags"))
        assertEquals("بيحب القهوة السادة", row.text("body"))
    }

    @Test
    fun anEmptyFactIsRefused() {
        val s = Mem()
        assertTrue(!run(s, "fact_add", mapOf("text" to "  ")).first)
        assertTrue(s.readAll("kb").isEmpty())
    }

    @Test
    fun recallFindsTheFactAndSaysWhichTableItCameFrom() {
        val s = Mem()
        run(s, "fact_add", mapOf("text" to "بيحب القهوة السادة"))
        val (ok, text) = run(s, "recall", mapOf("query" to "قهوة"))
        assertTrue(ok)
        assertTrue(text.contains("معرفة"))
        assertTrue(text.contains("قهوة"))
    }

    @Test
    fun recallSearchesNotesAndDecisionsToo() {
        val s = Mem()
        s.insert("notes", mapOf("ts" to now, "text" to "اشتري قهوة بكرة"))
        s.insert("decisions", mapOf("ts" to now, "decision" to "القهوة السادة", "reason" to "أرخص", "project" to ""))
        val (ok, text) = run(s, "recall", mapOf("query" to "قهوة"))
        assertTrue(ok)
        assertTrue(text.contains("ملاحظة"))
        assertTrue(text.contains("قرار"))
    }

    @Test
    fun everyWordMustMatch() {
        val s = Mem()
        s.insert("notes", mapOf("ts" to now, "text" to "قهوة سادة"))
        val (ok, text) = run(s, "recall", mapOf("query" to "قهوة شاي"))
        /* مفيش تطابق كامل = مفيش نتيجة، والإجابة نفسها نجاح. */
        assertTrue(ok)
        assertTrue(text.contains("مفيش حاجة متسجّلة"))
    }

    @Test
    fun anEmptyQueryIsRefused() {
        val s = Mem()
        assertTrue(!run(s, "recall", mapOf("query" to " ")).first)
    }

    @Test
    fun noHitSaysThereIsNoRecordInsteadOfGuessing() {
        val s = Mem()
        val (ok, text) = run(s, "recall", mapOf("query" to "حاجة-مش-موجودة"))
        /* مفيش نتيجة = إجابة، مش فشل. */
        assertTrue(ok)
        assertTrue(text.contains("مفيش حاجة متسجّلة"))
    }

    @Test
    fun aLongTextIsCutInTheExcerpt() {
        val long = "ا".repeat(500)
        assertTrue(NativeMemorySkills.excerpt(long).endsWith("…"))
        assertTrue(NativeMemorySkills.excerpt(long).length <= NativeMemorySkills.EXCERPT + 1)
    }
}

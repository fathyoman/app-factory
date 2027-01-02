package com.builder.htmlapp.nativeui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * النسخة الاحتياطية للناس والمناسبات: تصدير من مخزن، استيراد في مخزن فاضي، ونفس الناس ترجع.
 *
 * السبب: التصدير كان بيكتب مفاتيح الصفحة بس، فأي نسخة احتياطية كانت بتشيل الناس والمناسبات
 * اللي فا حفظهم في صمت. ده ضياع بيانات، مش ميزة ناقصة.
 */
class NovaPeopleBackupTest {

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

    /** مخزن فيه شخص ومناسبتين، زي ما فا كان هيحفظهم. */
    private fun saved(): Mem {
        val store = Mem()
        val write = VerifiedWrite(store)
        val p = write.insert(
            "people",
            mapOf("name" to "أحمد", "relation" to "أخويا", "phone" to "01000000000", "note" to "بيحب القهوة", "created_ts" to 11L)
        )
        val id = p.recordOrNull()!!.id
        assertTrue(
            write.insert("occasions", mapOf("person_id" to id, "kind" to "عيد ميلاد", "day" to "1995-11-08", "note" to "", "created_ts" to 12L))
                is WriteResult.Verified
        )
        assertTrue(
            write.insert("occasions", mapOf("person_id" to id, "kind" to "جواز", "day" to "2027-05-01", "note" to "قاعة", "created_ts" to 13L))
                is WriteResult.Verified
        )
        return store
    }

    private fun importInto(store: NovaStore, json: String) =
        NovaImport.run(json, VerifiedWrite(store), store)

    @Test
    fun aPersonAndTheirOccasionsSurviveTheRoundTrip() {
        val json = NovaExportNative.build(saved(), ts)
        assertTrue("الملف لازم يبقى كامل", NovaExportNative.complete(json))
        assertTrue("الاستيراد لازم يفهم الملف", NovaImport.parse(json) != null)

        val fresh = Mem()
        val report = importInto(fresh, json)
        assertTrue("الاستيراد فشل: " + report.failed, report.ok)
        assertEquals(3, report.totalInserted)

        assertEquals(1, fresh.count("people"))
        val p = fresh.readAll("people").first()
        assertEquals("أحمد", p.text("name"))
        assertEquals("أخويا", p.text("relation"))
        assertEquals("01000000000", p.text("phone"))
        assertEquals("بيحب القهوة", p.text("note"))

        assertEquals(2, fresh.count("occasions"))
        /* رقم الشخص في المخزن الجديد مش رقمه في الملف — المناسبة لازم تاخد الرقم الجديد. */
        val occasions = fresh.readAll("occasions")
        for (o in occasions) assertEquals(p.id.toString(), o.text("person_id"))
        assertEquals(listOf("عيد ميلاد", "جواز"), occasions.map { it.text("kind") })
        assertEquals("قاعة", occasions.last().text("note"))
    }

    @Test
    fun importingTheSameFileTwiceDoesNotDuplicateAnything() {
        val json = NovaExportNative.build(saved(), ts)
        val fresh = Mem()
        importInto(fresh, json)
        val second = importInto(fresh, json)
        assertTrue(second.ok)
        assertEquals(0, second.totalInserted)
        assertEquals(3, second.totalSkipped)
        assertEquals(1, fresh.count("people"))
        assertEquals(2, fresh.count("occasions"))
    }

    @Test
    fun aPersonAlreadyThereInAnotherSpellingIsNotCopiedAgain() {
        val json = NovaExportNative.build(saved(), ts)
        val fresh = Mem()
        VerifiedWrite(fresh).insert("people", mapOf("name" to "احمد", "relation" to "صاحبي", "created_ts" to 5L))

        val report = importInto(fresh, json)
        assertTrue(report.ok)
        assertEquals("اتعمل نسخة تانية من نفس الشخص", 1, fresh.count("people"))
        assertEquals("صاحبي", fresh.readAll("people").first().text("relation"))
        assertEquals(2, fresh.count("occasions"))
        assertEquals(fresh.readAll("people").first().id.toString(), fresh.readAll("occasions").first().text("person_id"))
    }

    @Test
    fun anOccasionWithoutItsPersonInTheFileIsReportedAndNotWritten() {
        val json = JSONObject()
            .put("ts", ts)
            .put(
                "keys",
                JSONObject().put(NovaExportNative.PEOPLE_KEY, JSONObject().put("people", org.json.JSONArray()).put(
                    "occasions",
                    org.json.JSONArray().put(JSONObject().put("person_id", 99L).put("kind", "عيد ميلاد").put("day", "11-08"))
                ).toString())
            )
            .toString()
        /* بقية مفاتيح الصفحة مطلوبة للاستيراد، فبنكمّلها فاضية. */
        val full = completeWith(json)
        val fresh = Mem()
        val report = importInto(fresh, full)
        assertTrue("كان لازم يقول إن المناسبة مالهاش صاحب", report.failed.isNotEmpty())
        assertEquals(0, fresh.count("occasions"))
        assertEquals(0, fresh.count("people"))
    }

    @Test
    fun anOldExportWithoutThePeopleKeyStillImports() {
        val full = JSONObject(NovaExportNative.build(Mem(), ts))
        val keys = full.getJSONObject("keys")
        keys.remove(NovaExportNative.PEOPLE_KEY)
        val old = JSONObject().put("ts", ts).put("keys", keys).toString()

        assertTrue("ملف قديم لازم يفضل كامل", NovaExportNative.complete(old))
        val fresh = Mem()
        val report = importInto(fresh, old)
        assertTrue("الملف القديم فشل: " + report.failed, report.ok)
        assertEquals(0, fresh.count("people"))
        assertEquals(0, fresh.count("occasions"))
    }

    @Test
    fun theExportedKeyHoldsBothLists() {
        val json = NovaExportNative.build(saved(), ts)
        val raw = JSONObject(json).getJSONObject("keys").getString(NovaExportNative.PEOPLE_KEY)
        val o = JSONObject(raw)
        assertEquals(1, o.getJSONArray("people").length())
        assertEquals(2, o.getJSONArray("occasions").length())
    }

    /** بيحط مفتاح الناس جوه ملف كامل بمفاتيح الصفحة كلها، عشان الاستيراد مايرفضوش كملف ناقص. */
    private fun completeWith(json: String): String {
        val o = JSONObject(json)
        val keys = o.getJSONObject("keys")
        for (k in NovaStoreSchema.pageDataKeys) if (!keys.has(k)) keys.put(k, "[]")
        return o.toString()
    }
}

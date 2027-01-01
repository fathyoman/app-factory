package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * البوابة اللي كل كتابة بتمر منها.
 *
 * التستات دي بتحرس القاعدة اللي فا شاف عيبها في الصفحة: أداة بتقول "اتحفظ" وهي مش حافظة.
 * أي واحد فيهم لو وقع، يبقى فيه طريق تقول فيه نجاح من غير دليل.
 */
class VerifiedWriteTest {

    /**
     * مخزن بيتصرف بالطريقة اللي التست عايزها. [readBack] هو اللي بيحدد الغش:
     * نكتب حاجة، والقراءة ترجّع حاجة تانية.
     */
    private class FakeStore(
        var readBack: ((String, Long, Map<String, Any?>) -> StoreRecord?)? = null,
        var writeReturnsId: Long = 1L,
        var updateReturnsRows: Int = 1,
        var throwOnWrite: Boolean = false
    ) : NovaStore {
        val rows = LinkedHashMap<Long, StoreRecord>()
        var nextId = 1L

        override fun insert(table: String, values: Map<String, Any?>): Long {
            if (throwOnWrite) throw RuntimeException("disk full")
            val id = writeReturnsId.takeIf { it > 0 } ?: return writeReturnsId
            val f = LinkedHashMap<String, String?>()
            f[NovaStoreSchema.ID] = id.toString()
            for ((k, v) in values) f[k] = canon(v)
            rows[id] = StoreRecord(table, id, f)
            nextId = maxOf(nextId, id + 1)
            return id
        }

        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            if (throwOnWrite) throw RuntimeException("locked")
            if (updateReturnsRows <= 0) return updateReturnsRows
            val old = rows[id] ?: return 0
            val f = LinkedHashMap(old.fields)
            for ((k, v) in changes) f[k] = canon(v)
            rows[id] = old.copy(fields = f)
            return updateReturnsRows
        }

        override fun read(table: String, id: Long): StoreRecord? {
            readBack?.let { return it(table, id, rows[id]?.fields ?: emptyMap()) }
            return rows[id]
        }

        override fun readAll(table: String): List<StoreRecord> = rows.values.filter { it.table == table }

        override fun count(table: String): Int = readAll(table).size
    }

    @Test
    fun aRealWriteIsVerifiedAndCarriesTheRowFromDisk() {
        val store = FakeStore()
        val r = VerifiedWrite(store).insert("notes", mapOf("ts" to 5L, "text" to "اشتري لبن"))
        assertTrue(r.ok)
        val rec = r.recordOrNull()!!
        assertEquals(1L, rec.id)
        assertEquals("اشتري لبن", rec.text("text"))
    }

    @Test
    fun successTextIsBuiltFromTheRowThatCameBackNotFromAConstant() {
        /* الرسالة بتتقرا من الصف: غيّر الصف، تتغيّر الرسالة. مفيش نص نجاح ثابت في الكود. */
        val rec = StoreRecord(
            "notes", 42L,
            linkedMapOf(NovaStoreSchema.ID to "42", "text" to "اشتري لبن")
        )
        assertEquals("اتحفظت ملاحظة رقم 42: اشتري لبن", NovaStoreText.saved("ملاحظة", rec, "text"))
        val other = rec.copy(fields = linkedMapOf(NovaStoreSchema.ID to "42", "text" to "ادفع الكهربا"))
        assertEquals("اتحفظت ملاحظة رقم 42: ادفع الكهربا", NovaStoreText.saved("ملاحظة", other, "text"))
    }

    @Test
    fun aValueTheStoreChangedOnTheWayInIsAFailure() {
        /* كتبنا "  اشتري لبن  " ورجع "اشتري لبن" — القيمة اللي المستخدم طلبها مش اللي اتخزنت. */
        val store = FakeStore(readBack = { table, id, _ ->
            StoreRecord(table, id, linkedMapOf(NovaStoreSchema.ID to id.toString(), "text" to "اشتري لبن"))
        })
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "  اشتري لبن  "))
        assertTrue(!r.ok)
        assertEquals(VerifiedWrite.READ_BACK_MISMATCH, (r as WriteResult.Failed).code)
    }

    @Test
    fun aStoreThatSaysSavedButReadsBackNothingIsAFailure() {
        val store = FakeStore(readBack = { _, _, _ -> null })
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "حاجة"))
        assertTrue(!r.ok)
        val f = r as WriteResult.Failed
        assertEquals(VerifiedWrite.READ_BACK_EMPTY, f.code)
        assertTrue(f.message.contains("مفيش صف اتقرا"))
    }

    @Test
    fun aDifferentValueOnReadBackIsAFailureEvenThoughTheRowExists() {
        val store = FakeStore(readBack = { table, id, _ ->
            StoreRecord(table, id, linkedMapOf(NovaStoreSchema.ID to id.toString(), "text" to "حاجة تانية"))
        })
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "حاجة"))
        assertTrue(!r.ok)
        assertEquals(VerifiedWrite.READ_BACK_MISMATCH, (r as WriteResult.Failed).code)
        assertTrue(!NovaStoreText.failed(r).contains("اتحفظت"))
    }

    @Test
    fun aRowThatComesBackWithAnotherIdIsAFailure() {
        val store = FakeStore(readBack = { table, _, _ ->
            StoreRecord(table, 99L, linkedMapOf(NovaStoreSchema.ID to "99", "text" to "حاجة"))
        })
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "حاجة"))
        assertEquals(VerifiedWrite.READ_BACK_MISMATCH, (r as WriteResult.Failed).code)
    }

    @Test
    fun anInsertThatReturnsNoRowIdIsAFailure() {
        val store = FakeStore(writeReturnsId = -1L)
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "حاجة"))
        assertEquals(VerifiedWrite.WRITE_FAILED, (r as WriteResult.Failed).code)
        assertNull(r.recordOrNull())
    }

    @Test
    fun aWriteThatThrowsIsAFailureNotACrash() {
        val store = FakeStore(throwOnWrite = true)
        val r = VerifiedWrite(store).insert("notes", mapOf("text" to "حاجة"))
        assertEquals(VerifiedWrite.WRITE_FAILED, (r as WriteResult.Failed).code)
    }

    @Test
    fun anUpdateThatChangesNoRowIsAFailure() {
        val store = FakeStore(updateReturnsRows = 0)
        store.insert("tasks", mapOf("title" to "مهمة", "done" to 0L))
        val r = VerifiedWrite(store).update("tasks", 1L, mapOf("done" to 1L))
        assertEquals(VerifiedWrite.NOTHING_UPDATED, (r as WriteResult.Failed).code)
    }

    @Test
    fun aRealUpdateIsVerifiedOnTheChangedFields() {
        val store = FakeStore()
        store.insert("tasks", mapOf("title" to "مهمة", "done" to 0L))
        val r = VerifiedWrite(store).update("tasks", 1L, mapOf("done" to 1L))
        assertTrue(r.ok)
        assertEquals("1", r.recordOrNull()!!.fields["done"])
    }

    @Test
    fun anUnknownTableIsRefusedBeforeTouchingTheDisk() {
        val store = FakeStore()
        val r = VerifiedWrite(store).insert("passwords", mapOf("x" to "y"))
        assertEquals(VerifiedWrite.BAD_TABLE, (r as WriteResult.Failed).code)
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun anUnknownColumnIsRefusedBeforeTouchingTheDisk() {
        val store = FakeStore()
        val r = VerifiedWrite(store).insert("notes", mapOf("nope" to "y"))
        assertEquals(VerifiedWrite.BAD_COLUMN, (r as WriteResult.Failed).code)
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun theIdColumnIsNotWritableByHand() {
        val store = FakeStore()
        val r = VerifiedWrite(store).insert("notes", mapOf("id" to 7L, "text" to "حاجة"))
        assertEquals(VerifiedWrite.BAD_COLUMN, (r as WriteResult.Failed).code)
    }

    @Test
    fun numbersAreComparedAfterCanonNotByKotlinType() {
        /* 5L من الكوتلن بيرجع 5 من SQLite — من غير التوحيد كان هيقول فشل على كتابة سليمة. */
        val store = FakeStore(readBack = { table, id, _ ->
            StoreRecord(table, id, linkedMapOf(NovaStoreSchema.ID to id.toString(), "ts" to "5", "text" to "حاجة"))
        })
        val r = VerifiedWrite(store).insert("notes", mapOf("ts" to 5L, "text" to "حاجة"))
        assertTrue(r.ok)
    }

    @Test
    fun aNullValueThatStaysNullPassesAndANullThatBecomesTextFails() {
        /* kb فيها عمود tags، و notes مافيهاش. */
        val ok = FakeStore(readBack = { table, id, _ ->
            StoreRecord(table, id, linkedMapOf(NovaStoreSchema.ID to id.toString(), "title" to "عنوان", "tags" to null))
        })
        assertTrue(VerifiedWrite(ok).insert("kb", mapOf("title" to "عنوان", "tags" to null)).ok)

        val bad = FakeStore(readBack = { table, id, _ ->
            StoreRecord(table, id, linkedMapOf(NovaStoreSchema.ID to id.toString(), "title" to "عنوان", "tags" to "null"))
        })
        assertTrue(!VerifiedWrite(bad).insert("kb", mapOf("title" to "عنوان", "tags" to null)).ok)
    }
}

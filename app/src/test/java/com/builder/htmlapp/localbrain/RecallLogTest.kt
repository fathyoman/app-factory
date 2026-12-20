package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * سجل الاسترجاع: اللي بيتخزن واللي مابيتخزنش.
 *
 * اللي بيتأكد هنا: السؤال الخام ونص الرسايل مابيدخلوش السجل خالص، والبصمة بتفرّق بين الاستعلامات،
 * والترتيب والدرجات والعدد بيتخزنوا. اللي مش هنا: الكتابة في SQLite على الجهاز.
 */
class RecallLogTest {

    private fun msg(t: String, ts: Long = 1L) = StoredMessage("user", t, ts)

    @Test
    fun theRawQuestionAndTheMessageTextNeverReachTheRow() {
        val secret = "فاتحي بيقول إنه مسافر القاهرة يوم الثلاثاء"
        val row = RecallLog.row(secret, listOf(msg("الرسالة الخاصة نفسها")), doubleArrayOf(0.9), "fts")
        assertFalse("السؤال الخام في السطر", row.contains("مسافر القاهرة"))
        assertFalse("نص الرسالة في السطر", row.contains("الرسالة الخاصة"))
        assertTrue("مفيش بصمة", row.contains("\"qh\":\""))
        assertEquals(RecallLog.HASH_LEN, Regex("\"qh\":\"([0-9a-f]*)\"").find(row)!!.groupValues[1].length)
    }

    @Test
    fun theHashTellsQueriesApartAndDoesNotGiveTheTextBack() {
        val a = RecallLog.hash("العربية الزرقا")
        val b = RecallLog.hash("العربية الحمرا")
        assertEquals(a, RecallLog.hash("  العربية الزرقا  "))
        assertNotEquals(a, b)
        assertEquals("", RecallLog.hash(""))
        assertFalse(a.contains("العربية"))
    }

    @Test
    fun theRowKeepsOrderScoresAndCount() {
        val row = RecallLog.row("س", listOf(msg("a", 10), msg("b", 20)), doubleArrayOf(0.91, 0.4), "fts")
        assertTrue(row, row.contains("\"n\":2"))
        assertTrue(row, row.contains("\"rank\":0"))
        assertTrue(row, row.contains("\"rank\":1"))
        assertTrue(row, row.contains("\"score\":0.9100"))
        assertTrue(row, row.contains("\"ts\":20"))
        assertTrue(row, row.contains("\"why\":\"fts\""))
        assertFalse(RecallLog.isEmpty(row))
    }

    @Test
    fun aMissingScoreIsNullAndNotZero() {
        val row = RecallLog.row("س", listOf(msg("نص")), null, "like")
        assertTrue(row, row.contains("\"score\":null"))
        assertFalse("صفر مش نفس «مش محسوبة»", row.contains("\"score\":0"))
    }

    @Test
    fun anEmptyResultIsRecordedAsSuch() {
        val row = RecallLog.row("حاجة مش موجودة", emptyList(), null, "fts")
        assertTrue(RecallLog.isEmpty(row))
        assertTrue(row, row.contains("\"n\":0"))
    }

    @Test
    fun theHitCountIsCappedAndTheTotalIsStillStated() {
        val hits = (1..80).map { msg("نص $it", it.toLong()) }
        val row = RecallLog.row("س", hits, null, "fts")
        assertEquals(RecallLog.MAX_HITS, Regex("\"rank\"").findAll(row).count())
        assertTrue("العدد الكلي مكتوب", row.contains("\"n\":80"))
    }
}

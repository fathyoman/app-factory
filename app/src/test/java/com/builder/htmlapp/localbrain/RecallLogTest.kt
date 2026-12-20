package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * سجل الاسترجاع: السطر اللي بيفسّر أي رد بعد كده.
 *
 * اللي بيتأكد هنا: السطر بيطلع JSON سليم، والدرجة الغايبة بتتخزن null مش صفر، والنص بيتقص،
 * والاستعلام الطويل بيتقص، وعدد النتايج ليه سقف. اللي مش بيتأكد هنا: الكتابة نفسها في SQLite
 * على الجهاز — دي محتاجة جهاز.
 */
class RecallLogTest {

    private fun msg(t: String, ts: Long = 1L) = StoredMessage("user", t, ts)

    @Test
    fun aRowCarriesTheQueryTheHitsAndTheirScores() {
        val row = RecallLog.row("العربية الزرقا", listOf(msg("في الورشة", 10), msg("محتاجة كاوتش", 20)), doubleArrayOf(0.91, 0.4), "fts")
        assertTrue(row, row.startsWith("{\"q\":\"العربية الزرقا\""))
        assertTrue(row, row.contains("\"score\":0.9100"))
        assertTrue(row, row.contains("\"score\":0.4000"))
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
    }

    @Test
    fun longQueriesTextAndCountsAreCapped() {
        val hits = (1..80).map { msg("نص $it") }
        val row = RecallLog.row("س".repeat(900), hits, null, "fts")
        val q = Regex("\"q\":\"([^\"]*)\"").find(row)!!.groupValues[1]
        assertEquals("الاستعلام اتقص", RecallLog.MAX_QUERY, q.length)
        assertEquals("السقف ٥٠ نتيجة", RecallLog.MAX_HITS, Regex("\"score\"").findAll(row).count())
        val long = RecallLog.row("س", listOf(msg("ط".repeat(500))), null, "fts")
        assertTrue("النص اتقص", long.contains("ط".repeat(120)) && !long.contains("ط".repeat(121)))
    }

    @Test
    fun quotesAndNewlinesDoNotBreakTheJson() {
        val row = RecallLog.row("قال \"إيه\"", listOf(msg("سطر\nتاني")), null, "fts")
        assertTrue(row, row.contains("\\\"إيه\\\""))
        assertTrue(row, row.contains("سطر\\nتاني"))
    }
}

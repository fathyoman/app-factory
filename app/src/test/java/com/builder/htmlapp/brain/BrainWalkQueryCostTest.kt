package com.builder.htmlapp.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * كلفة السؤال: الفهرس بيتقرا؟ مش «كام صف فيه». والكلمة بتتسأل مرة واحدة في اللفة.
 *
 * اللي حصل قبل كده: كل رفض كان بيعدّ ٥٧٠ ألف مقطع (٣.٧ ثانية مقاسة) عشان يقول رقم محدش بيستخدمه،
 * وكل كلمة كانت بتتسأل مرتين. الاتنين بيتقاسوا هنا من غير قاعدة بيانات: [BrainWalk.Rows] بيتنفّذ
 * بسجل بيسجّل كل استعلام.
 */
class BrainWalkQueryCostTest {

    /** فهرس فاضي: كل سؤال بيرجع «مش في الكتب»، وده مسار الرفض اللي كان بيدفع التمن. */
    private class EmptyIndex : BrainWalk.Rows {
        /** الاستعلام + وسيطه: نفس SQL بوسيطين مختلفين سؤالين، مش سؤال واحد. */
        val sql = ArrayList<String>()
        val calls = ArrayList<Pair<String, String>>()

        override fun query(sql: String, args: Array<String>): List<Array<String?>> {
            this.sql.add(sql)
            calls.add(sql to (args.firstOrNull() ?: ""))
            return emptyList()
        }

        fun bareCountOfIndex(): Int = sql.count { it.trim() == "select count(*) from passages_fts" }

        fun countQueries(): List<Pair<String, String>> =
            calls.filter { it.first.contains("count(*) from passages_fts") }
    }

    @Test
    fun theIndexProbeDoesNotCountTheWholeIndex() {
        val corpus = EmptyIndex()
        BrainWalk.walk(corpus, null, "سؤال مش في الكتب")
        assertEquals(
            "الفحص بيسأل «الفهرس يتقرا؟» بصف واحد، مش بعدّ كل المقاطع: " + corpus.sql,
            0,
            corpus.bareCountOfIndex()
        )
        assertTrue("الفحص لازم يسأل الفهرس لو يتقرا", corpus.sql.any { it.contains("passages_fts") })
    }

    @Test
    fun eachTermIsCountedOncePerWalk() {
        val corpus = EmptyIndex()
        BrainWalk.walk(corpus, null, "التوبة والصبر")
        val counts = corpus.countQueries()
        assertEquals("نفس الكلمة بتتسأل مرة واحدة في اللفة: " + counts, counts.size, counts.distinct().size)
    }

    @Test
    fun theCacheDoesNotLeakBetweenWalks() {
        val corpus = EmptyIndex()
        BrainWalk.walk(corpus, null, "التوبة")
        val first = corpus.sql.size
        BrainWalk.walk(corpus, null, "التوبة")
        assertTrue("اللفة التانية بتسأل من جديد مش بتعتمد على كاش اللي قبلها", corpus.sql.size > first)
    }
}

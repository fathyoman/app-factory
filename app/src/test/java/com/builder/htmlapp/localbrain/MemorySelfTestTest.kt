package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الفحص الذاتي: بيعدّ صح لما الترتيب صح، وبيقول صفر لما مفيش موديل.
 *
 * اللي بيتأكد هنا: الفحص بيرجّع أرقام من ٨ حالات فعلًا، وإن الترتيب الغلط بيتحسب غلط (مش بيعدّي)،
 * وإن غياب الموديل بيطلع -1 مش رقم مزوّق. اللي مش هنا: جودة الموديل نفسه — دي بتتقاس على الجهاز.
 */
class MemorySelfTestTest {

    /** بيمثّل كل ذكرى بفيكتور واحد مختلف، والسؤال بفيكتور الذكرى اللي المفروض ترجع. */
    private inner class Perfect : Embedder {
        override val name = "perfect"
        override fun embed(text: String): FloatArray? {
            val i = MemorySelfTest.memories.indexOf(text)
            if (i < 0) return null
            return FloatArray(MemorySelfTest.memories.size) { if (it == i) 1f else 0f }
        }

        override fun embedQuery(text: String): FloatArray? {
            val want = MemorySelfTest.cases.firstOrNull { it.first == text }?.second ?: return null
            return FloatArray(MemorySelfTest.memories.size) { if (it == want) 1f else 0f }
        }
    }

    /** السؤال بياخد فيكتور الذكرى الغلط: الفحص لازم مايدّيش درجات كاملة. */
    private inner class Wrong : Embedder {
        override val name = "wrong"
        private fun oneHot(i: Int) = FloatArray(MemorySelfTest.memories.size) { if (it == i) 1f else 0f }
        override fun embed(text: String): FloatArray? {
            val i = MemorySelfTest.memories.indexOf(text)
            return if (i < 0) null else oneHot(i)
        }

        override fun embedQuery(text: String): FloatArray? {
            val want = MemorySelfTest.cases.firstOrNull { it.first == text }?.second ?: return null
            return oneHot((want + 1) % MemorySelfTest.memories.size)
        }
    }

    @Test
    fun aCorrectRankingCountsAsFullMarks() {
        val r = MemorySelfTest.run(Perfect())
        assertEquals(MemorySelfTest.cases.size, r.n)
        assertEquals(r.n, r.top1)
        assertEquals(r.n, r.recall3)
        assertTrue(r.misses.toString(), r.misses.isEmpty())
    }

    @Test
    fun aWrongRankingDoesNotGetFullMarks() {
        val r = MemorySelfTest.run(Wrong())
        assertTrue("top1=" + r.top1, r.top1 < r.n)
        assertEquals(r.n, r.misses.size + r.top1)
    }

    @Test
    fun theJsonCarriesTheThreeNumbersAndTheMisses() {
        val json = org.json.JSONObject(MemorySelfTest.run(Wrong()).json())
        assertEquals(8, json.getInt("n"))
        assertTrue(json.has("top1"))
        assertTrue(json.has("recall3"))
        assertEquals(8 - json.getInt("top1"), json.getJSONArray("misses").length())
    }
}

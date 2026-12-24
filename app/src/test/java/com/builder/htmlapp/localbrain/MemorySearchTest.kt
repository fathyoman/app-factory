package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * طبقة الذاكرة المستقلة: الفهرس، والبحث، والحالة.
 *
 * اللي بيتأكد هنا: إن الترتيب محلي → سحابة → نص، وإن الـstatus بيقول الحقيقة بدل ما الميزة تبان
 * شغالة وهي مش شغالة، وإن الترجيح اللفظي بيرفع الصف الصح، وإن صف من غير فيكتور بيتفهرس في النص
 * وبيتكمّل بعدين من غير أي مسح. اللي مش هنا: ORT نفسه وتنزيل الموديل (بيتقاسوا على الجهاز).
 */
class MemorySearchTest {

    private class Fake(override val name: String, private val map: Map<String, FloatArray>?) : Embedder {
        var calls = 0
            private set
        override fun embed(text: String): FloatArray? {
            calls++
            if (map == null) return null
            return map[text] ?: map["*"]
        }
    }

    private fun v(vararg x: Double) = FloatArray(x.size) { x[it].toFloat() }

    private fun fts(vararg rows: String) = TextSearch { _, n -> rows.take(n).map { StoredMessage("user", it, 1L) } }

    @Test
    fun articleAndLetterFoldingMakeTheSameWordMeet() {
        assertEquals(1.0, ArabicText.overlap("الجيم", "جيم"), 0.001)
        assertEquals(1.0, ArabicText.overlap("على الشغل", "علي شغل"), 0.001)
        assertEquals(0.0, ArabicText.overlap("الجيم", "الكشري"), 0.001)
        assertEquals(0.0, ArabicText.overlap("", "أي حاجة"), 0.001)
    }

    @Test
    fun shortWordsAreDroppedAndNothingElse() {
        val t = ArabicText.tokens("زهقان من الشغل")
        assertTrue(t.toString(), t.contains("زهقان"))
        assertTrue("ال التعريف بتتشال", t.contains("شغل"))
        assertFalse("حرف واحد مش كلمة", t.contains("م"))
    }

    @Test
    fun cosineAndUnitAreThePlainMaths() {
        assertEquals(1.0, EmbeddingMath.cosine(v(1.0, 0.0), v(1.0, 0.0)), 0.0001)
        assertEquals(0.0, EmbeddingMath.cosine(v(1.0, 0.0), v(0.0, 1.0)), 0.0001)
        assertEquals(0.0, EmbeddingMath.cosine(v(0.0, 0.0), v(1.0, 1.0)), 0.0001)
        assertEquals(0.0, EmbeddingMath.cosine(v(1.0), v(1.0, 2.0)), 0.0001)
        val u = EmbeddingMath.unit(v(3.0, 4.0))
        assertEquals(1.0, Math.sqrt(u[0] * u[0] + u[1] * u[1].toDouble()).toDouble(), 0.0001)
    }

    @Test
    fun meanPoolIgnoresPaddingTokens() {
        /* صفّين: الأول نص حقيقي (١،١)، التاني حشو أصفار. المتوسط لازم يطلع (١،١) مش (٠٫٥،٠٫٥). */
        val flat = floatArrayOf(1f, 1f, 0f, 0f)
        val pooled = EmbeddingMath.meanPool(flat, 2, 2, intArrayOf(1, 0))
        assertEquals(1.0, pooled[0].toDouble(), 0.0001)
        assertEquals(1.0, pooled[1].toDouble(), 0.0001)
    }

    @Test
    fun localBackendWinsAndItsNameIsReported() {
        val store = InMemoryVecStore()
        val local = Fake("e5-local", mapOf("شغل" to v(1.0, 0.0), "*" to v(0.0, 1.0)))
        val cloud = Fake("cloud", mapOf("شغل" to v(0.0, 1.0)))
        val s = NovaMemorySearch(store, local, cloud, fts("من النص"))
        s.index("m1", "الشغل على التطبيق واقف")
        s.index("m2", "جعان وعايز آكل كشري")
        val hits = s.search("شغل")
        assertEquals(NovaMemorySearch.LOCAL, hits.first().source)
        assertEquals("m1", hits.first().ref)
        assertEquals(0, cloud.calls)
        assertEquals(NovaMemorySearch.LOCAL, s.status().backend)
        assertTrue(s.status().ready)
    }

    @Test
    fun cloudServesWhenLocalIsNotReady() {
        val store = InMemoryVecStore()
        val local = Fake("e5-local", null)
        val cloud = Fake("cloud", mapOf("شغل" to v(1.0, 0.0), "*" to v(0.0, 1.0)))
        val s = NovaMemorySearch(store, local, cloud, fts())
        s.index("m1", "الشغل على التطبيق واقف")
        s.index("m2", "جعان وعايز آكل كشري")
        val hits = s.search("شغل")
        assertEquals(NovaMemorySearch.CLOUD, hits.first().source)
        assertEquals("m1", hits.first().ref)
    }

    @Test
    fun textIndexServesWhenNoEmbedderIsReadyAndSaysSo() {
        val store = InMemoryVecStore()
        val s = NovaMemorySearch(store, Fake("e5-local", null), null, fts("رسالة من النص"))
        s.index("m1", "رسالة من النص")
        val hits = s.search("النص")
        assertEquals(NovaMemorySearch.FTS, hits.first().source)
        assertEquals("رسالة من النص", hits.first().text)
        val st = s.status()
        assertEquals(NovaMemorySearch.FTS, st.backend)
        assertFalse(st.ready)
        assertEquals("no-vectors-yet", st.why)
    }

    @Test
    fun aRowIndexedBeforeTheModelLandsIsStillFoundAndLaterCompleted() {
        val store = InMemoryVecStore()
        val later = Fake("e5-local", mapOf("شغل" to v(1.0, 0.0), "*" to v(0.0, 1.0)))
        val before = NovaMemorySearch(store, null, null, fts("الشغل على التطبيق"))
        assertTrue(before.index("m1", "الشغل على التطبيق واقف"))
        assertEquals("no-embedder", before.status().why)

        val after = NovaMemorySearch(store, later, null, fts())
        assertEquals(1, after.reindex())
        assertEquals(0, after.reindex())
        val hits = after.search("شغل")
        assertEquals(NovaMemorySearch.LOCAL, hits.first().source)
        assertEquals("m1", hits.first().ref)
        assertTrue("الحالة بتقول الصف اتكمّل", after.status().ready)
    }

    @Test
    fun theLexicalTermLiftsTheRowTheEmbedderRankedLower() {
        /* فيكتورين متساويين في التشابه: اللي بيشارك كلمة مع السؤال لازم يطلع الأول. */
        val store = InMemoryVecStore()
        val same = v(1.0, 0.0)
        val e = Fake("e5-local", mapOf("الجيم" to same, "*" to same))
        val s = NovaMemorySearch(store, e, null, fts())
        s.index("gym", "بيتمرن في الجيم كل يوم الصبح")
        s.index("food", "جعان وعايز آكل كشري النهاردة")
        assertEquals("food", s.search("حاجة").first().ref)
        assertEquals("gym", s.search("الجيم").first().ref)
    }

    @Test
    fun nothingIsDeletedAndTheStoreOnlyGrows() {
        val store = InMemoryVecStore()
        val s = NovaMemorySearch(store, null, null, fts())
        for (i in 1..50) s.index("m" + i, "رسالة رقم " + i)
        assertEquals(50, store.count())
        s.index("m50", "رسالة رقم 50 بعد التعديل")
        assertEquals("نفس الـref بيتحدّث مش بيتكرر", 50, store.count())
        assertEquals(50, s.status().rows)
    }

    @Test
    fun emptyInputIsRefusedRatherThanStored() {
        val store = InMemoryVecStore()
        val s = NovaMemorySearch(store, null, null, fts())
        assertFalse(s.index("", "نص"))
        assertFalse(s.index("m1", "   "))
        assertEquals(0, store.count())
        assertTrue(s.search("   ").isEmpty())
    }
}

package com.builder.htmlapp.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.GZIPInputStream

/**
 * The walk, driven by the real books. These are the four cases that were checked by hand when the
 * graph was built, now asserted so nobody can regress the refusal by accident.
 *
 * The refusal is the part that matters: an app that answers from the books when it can and says so
 * when it cannot is the whole request. A test that only proved the happy path would let the refusal
 * rot silently.
 */
class BrainWalkCorpusTest {

    companion object {
        private var corpus: BrainWalk.Rows? = null
        private var graph: BrainWalk.Rows? = null

        private fun root(): File {
            var d = File("").absoluteFile
            while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
            return d
        }

        private fun unpack(asset: String, name: String): File? {
            /* الحزم بقت في packs/ باسم الملف بس، مش بنفس مجلدات الأصول. */
            val src = File(root(), "packs/" + asset.substringAfterLast('/'))
            if (!src.isFile) return null
            val out = File(System.getProperty("java.io.tmpdir"), "nova-brain-test-$name")
            if (out.isFile && out.length() > 0) return out
            GZIPInputStream(src.inputStream().buffered(1 shl 16)).use { gz ->
                out.outputStream().buffered(1 shl 16).use { os -> gz.copyTo(os) }
            }
            return if (out.length() > 0) out else null
        }

        private class JdbcRows(private val c: Connection) : BrainWalk.Rows {
            override fun query(sql: String, args: Array<String>): List<Array<String?>> {
                val out = ArrayList<Array<String?>>()
                c.prepareStatement(sql).use { st ->
                    args.forEachIndexed { i, a -> st.setString(i + 1, a) }
                    st.executeQuery().use { rs ->
                        val n = rs.metaData.columnCount
                        while (rs.next()) {
                            val row = arrayOfNulls<String>(n)
                            for (i in 1..n) row[i - 1] = rs.getString(i)
                            out.add(row)
                        }
                    }
                }
                return out
            }
        }

        private fun open(asset: String, name: String): BrainWalk.Rows? {
            val f = unpack(asset, name) ?: return null
            val c = DriverManager.getConnection("jdbc:sqlite:" + f.absolutePath)
            return JdbcRows(c)
        }

        private fun corpus(): BrainWalk.Rows? {
            if (corpus == null) corpus = open("sufi/sufi_corpus.db.gz", "corpus.db")
            return corpus
        }

        private fun graph(): BrainWalk.Rows? {
            if (graph == null) graph = open("brain/brain_graph.db.gz", "graph.db")
            return graph
        }
    }

    private fun walk(q: String): BrainWalk.Walk {
        val c = corpus()
        assertTrue("the real corpus must be in the tree for this test", c != null)
        return BrainWalk.walk(c!!, graph(), q)
    }

    @Test
    fun findsAnExactQuoteThatOnlyDiffersInHamza() {
        // "الرؤية" in the question, "الرؤية" in the book; before normalising this returned nothing.
        val w = walk("الفتوة إسقاط الرؤية")
        assertFalse("an exact quote must not come back as not-in-books", w.notInBooks)
        assertTrue("expected at least one passage", w.hits.isNotEmpty())
        val top = w.hits.first()
        assertTrue("top hit should carry the quoted words: " + top.text.take(80),
            BrainWalk.norm(top.text).contains(BrainWalk.norm("الفتوة إسقاط الرؤية")))
    }

    @Test
    fun findsAPersonAcrossTheBooks() {
        val w = walk("من هو الجنيد")
        assertFalse(w.notInBooks)
        assertTrue("expected several passages about him, got " + w.hits.size, w.hits.size >= 2)
        assertTrue("expected a book name on every hit", w.hits.all { it.book.isNotBlank() })
    }

    @Test
    fun refusesAQuestionTheBooksDoNotDiscuss() {
        val w = walk("كيف أغير زيت محرك السيارة")
        assertTrue("the books do not discuss car maintenance", w.notInBooks)
        assertTrue("no passages may be offered when refusing", w.hits.isEmpty())
        assertEquals("not-in-books", w.reason)
        assertTrue("the refusal must have a line to show", BrainWalk.NOT_IN_BOOKS_AR.isNotBlank())
    }

    @Test
    fun refusesACookingQuestionThatSharesAGenericWord() {
        // "البيت" موجود في الكتب، و"كشري" لأ. قبل تصفية كلمات السؤال كان ده بيرجع ١٣ مقطع.
        val w = walk("ازاي أعمل كشري في البيت")
        assertTrue("the books do not contain recipes", w.notInBooks)
        assertTrue(w.hits.isEmpty())
    }

    @Test
    fun refusesASoftwareQuestionToo() {
        val w = walk("كيف أبرمج تطبيق أندرويد")
        assertTrue(w.notInBooks)
        assertTrue(w.hits.isEmpty())
    }

    @Test
    fun everyWalkedHitCarriesThePathThatLedToIt() {
        val w = walk("ما معنى الفناء في التصوف")
        assertFalse(w.notInBooks)
        for (h in w.hits) {
            assertTrue("a hit must say how it was reached", h.how.isNotBlank())
            if (h.how != "seed") {
                assertTrue("a bridged hit must name the words that justify the link", h.via.isNotBlank())
            }
        }
    }

    @Test
    fun thePromptCarriesOnlyTheEvidence() {
        val w = walk("من هو الجنيد")
        val prompt = BrainAnswer.userPrompt(w)
        assertTrue(prompt.contains("السؤال: من هو الجنيد"))
        assertTrue("the passages must be in the prompt", prompt.contains(w.hits.first().text.take(60)))
        assertTrue("the model must be told to stay inside them", prompt.contains("من المقاطع دي بس"))
    }
}

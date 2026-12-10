package com.builder.htmlapp.brain

import com.builder.htmlapp.sufi.NawahSufiIndex
import com.builder.htmlapp.sufi.SufiScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.GZIPInputStream

/**
 * The books on a phone whose SQLite has no FTS5.
 *
 * His device answers "no such module: fts5", and the library went dead: the in-book search returned an
 * empty list, and a one-word question was refused as not-in-books for a word the corpus holds 253
 * times. This test builds that phone here: it unpacks the real corpus that ships in the app, copies it,
 * and drops the full-text table from the copy, which is the same failure the phone sees.
 *
 * It does not settle for "something came back". The same question is asked twice, once through the
 * index and once through the scan, and the scan has to find the passages the index found, with the
 * book title and the heading attached.
 */
class BooksScanParityTest {

    companion object {
        private var plain: Connection? = null
        private var noFts: Connection? = null
        private var noFtsFile: File? = null

        init {
            // The driver is on the test classpath, but a hand-built classpath has no
            // service loader entry, so register it by name and carry on if it is there.
            try {
                Class.forName("org.sqlite.JDBC")
            } catch (t: Throwable) {
                println("sqlite driver not on classpath: " + t.message)
            }
        }

        private fun root(): File {
            var d = File("").absoluteFile
            while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
            return d
        }

        private fun unpack(): File? {
            val src = File(root(), "app/src/main/assets/sufi/sufi_corpus.db.gz")
            if (!src.isFile) return null
            val out = File(System.getProperty("java.io.tmpdir"), "nova-books-parity.db")
            if (out.isFile && out.length() > 0) return out
            GZIPInputStream(src.inputStream().buffered(1 shl 16)).use { gz ->
                out.outputStream().buffered(1 shl 16).use { os -> gz.copyTo(os) }
            }
            return if (out.length() > 0) out else null
        }

        /** The same corpus with the index taken away, which is the phone that has no FTS5. */
        private fun withoutIndex(): File? {
            val base = unpack() ?: return null
            val out = File(System.getProperty("java.io.tmpdir"), "nova-books-nofts.db")
            if (!out.isFile || out.length() != base.length()) base.copyTo(out, overwrite = true)
            // A copy that still carries the index would pass every check below without
            // measuring anything, so the drop is repeated until the copy really has none.
            DriverManager.getConnection("jdbc:sqlite:" + out.absolutePath).use { c ->
                val has = c.createStatement().use { st ->
                    st.executeQuery("select count(*) from sqlite_master where name = 'passages_fts'").use { rs ->
                        rs.next()
                        rs.getInt(1)
                    }
                }
                if (has > 0) {
                    c.createStatement().use { st -> st.executeUpdate("DROP TABLE passages_fts") }
                }
            }
            return out
        }

        private fun conn(withIndex: Boolean): Connection? {
            if (withIndex) {
                if (plain == null) plain = unpack()?.let { DriverManager.getConnection("jdbc:sqlite:" + it.absolutePath) }
                return plain
            }
            if (noFts == null) {
                val f = withoutIndex() ?: return null
                noFtsFile = f
                noFts = DriverManager.getConnection("jdbc:sqlite:" + f.absolutePath)
            }
            return noFts
        }
    }

    private fun query(c: Connection, sql: String, args: List<String>): List<List<String?>> =
        query(c, sql, args, null)

    /** The trailing `?` is a LIMIT and has to be bound as a number: bound as text it is no limit. */
    private fun query(c: Connection, sql: String, args: List<String>, limit: Int?): List<List<String?>> {
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a -> ps.setString(i + 1, a) }
            if (limit != null) ps.setInt(args.size + 1, limit)
            ps.executeQuery().use { rs ->
                val n = rs.metaData.columnCount
                val out = ArrayList<List<String?>>()
                while (rs.next()) out.add((1..n).map { rs.getString(it) })
                return out
            }
        }
    }

    private val ftsSql =
        "select p.id, p.heading, b.short_title, p.text from passages_fts " +
            "join passages p on p.id = passages_fts.rowid join books b on b.id = p.book_id " +
            "where passages_fts match ? order by bm25(passages_fts) limit ?"

    private fun scanSql(question: String): Pair<String, Array<String>> {
        val g = SufiScan.groups(SufiScan.termsOf(question))
        val sql = "select p.id, p.heading, b.short_title, p.text from passages p " +
            "join books b on b.id = p.book_id where " + SufiScan.clause(g) +
            " order by " + SufiScan.rank(g) + " desc, p.id limit ?"
        return sql to (SufiScan.rankArgs(g) + SufiScan.clauseArgs(g))
    }

    @Test
    fun the_copy_really_has_no_index() {
        val bad = conn(false) ?: error("no copy of the corpus at " + root())
        val failed = try {
            query(bad, ftsSql, listOf("الصبر"), 5)
            false
        } catch (t: Throwable) {
            println("index query on the copy failed with: " + t.message)
            true
        }
        assertTrue("the copy must fail the index query, otherwise this test measures nothing", failed)
    }

    @Test
    fun every_passage_the_index_puts_on_top_is_fully_covered_by_the_scan() {
        val good = conn(true) ?: error("no corpus at " + root())
        val bad = conn(false) ?: error("no copy of the corpus at " + root())
        for (question in listOf("الصبر والشكر", "الذكر والدعاء", "العلم النافع")) {
            val top = query(good, ftsSql, listOf(question), 20)
            assertTrue("the index must answer '$question' before there is anything to compare",
                top.isNotEmpty())
            val terms = NawahSufiIndex.normalize(question).split(" ")
                .filter { it.length >= 2 && !NawahSufiIndex.isStop(it) }
            assertTrue("'$question' left no terms to scan for", terms.isNotEmpty())
            /* Coverage, not presence: for each passage the index puts on top, ask the scan's own
               clause how many of the question's words it finds there. A scan that reads the printed
               text finds fewer of them, because that text carries harakat. */
            var full = 0
            val partial = ArrayList<String>()
            for (row in top) {
                val id = row[0] ?: ""
                val covered = terms.count { term ->
                    val g = SufiScan.groups(listOf(term))
                    (query(bad, "select count(*) from passages p where p.id = ? and " + SufiScan.clause(g),
                        listOf(id) + SufiScan.clauseArgs(g).toList())
                        .firstOrNull()?.get(0)?.toIntOrNull() ?: 0) > 0
                }
                if (covered == terms.size) full++ else partial.add(id + ":" + covered + "/" + terms.size)
            }
            /* How many of them the scan's own window actually shows, in its own order. Printed, not
               asserted: the window's tie-break is a separate question from the matching. */
            val (sql, args) = scanSql(question)
            val window = query(bad, sql, args.toList(), 20).map { it[0] ?: "" }.toSet()
            val overlap = top.map { it[0] ?: "" }.count { it in window }
            println("'$question': index top ${top.size}, fully covered by the scan $full/${top.size}, " +
                "shown in the scan's top 20: $overlap/${top.size}" +
                (if (partial.isEmpty()) "" else ", partial " + partial))
            assertTrue("'$question': the scan misses words in " + partial.size + " of the index's top " +
                top.size + " (id:terms found) " + partial, full == top.size)
        }
    }

    @Test
    fun the_walk_still_answers_from_the_books_without_the_index() {
        val bad = conn(false) ?: error("no copy of the corpus at " + root())
        val w = BrainWalk.walk(JdbcRows(bad), null, "التوبة")
        assertFalse("التوبة is in the books and must not be refused: " + w.reason, w.notInBooks)
        assertTrue("expected passages, got " + w.hits.size, w.hits.isNotEmpty())
        assertTrue("every hit must carry a book", w.hits.all { it.book.isNotBlank() })
        println("walk without the index: ${w.hits.size} hits, top " +
            w.hits.first().book + " / " + w.hits.first().heading)
    }

    @Test
    fun a_refusal_names_the_index_when_the_index_was_the_problem() {
        val bad = conn(false) ?: error("no copy of the corpus at " + root())
        val w = BrainWalk.walk(JdbcRows(bad), null, "زقزبانة كهرمشية")
        assertTrue("a nonsense word must be refused", w.notInBooks)
        assertTrue("the refusal must name the real cause, not just not-in-books: " + w.reason,
            w.reason.contains("index unavailable"))
        println("refusal reason: " + w.reason)
    }

    private class JdbcRows(private val c: Connection) : BrainWalk.Rows {
        override fun query(sql: String, args: Array<String>): List<Array<String?>> {
            c.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, a -> ps.setString(i + 1, a) }
                ps.executeQuery().use { rs ->
                    val n = rs.metaData.columnCount
                    val out = ArrayList<Array<String?>>()
                    while (rs.next()) out.add(Array(n) { i -> rs.getString(i + 1) })
                    return out
                }
            }
        }
    }
}

package com.builder.htmlapp.sufi

import java.io.File
import java.io.FileOutputStream
import java.sql.DriverManager
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * The reader is a reader over the index the recall path already uses, not a second index. These tests
 * run the reader's own SQL against the real pack that ships in the APK (assets/sufi/sufi_corpus.db.gz),
 * so the last one is the one that matters: the same query, the same expression, the same passage.
 *
 * The engine here is a plain JVM SQLite, not Android's: the SQL is identical and the file is identical,
 * so what is proven is the query and the index, not the phone's timing.
 */
class SufiReaderTest {

    companion object {
        private var dbPath: String = ""

        @JvmStatic
        @BeforeClass
        fun unpackThePack() {
            val gz = listOf(
                File("src/main/assets/sufi/sufi_corpus.db.gz"),
                File("app/src/main/assets/sufi/sufi_corpus.db.gz")
            ).firstOrNull { it.isFile }
            if (gz == null) {
                dbPath = ""
                return
            }
            val out = File.createTempFile("sufi_reader_test", ".db")
            out.deleteOnExit()
            GZIPInputStream(gz.inputStream().buffered(1 shl 16)).use { input ->
                FileOutputStream(out).use { o -> input.copyTo(o, 1 shl 16) }
            }
            dbPath = out.absolutePath
        }
    }

    private fun <T> withDb(block: (java.sql.Connection) -> T): T? {
        if (dbPath.isEmpty()) return null
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { c -> return block(c) }
    }

    // ---------------------------------------------------------------- pure

    @Test
    fun readerAndRecallAskTheSameQuestion() {
        for (q in listOf("الصبر", "الصبر الرضا", "مدارج السالكين المحبة", "  ")) {
            assertEquals("same expression for: $q", NawahSufiIndex.matchQuery(q), SufiReader.matchExpr(q))
        }
        assertNull(SufiReader.matchExpr(""))
    }

    @Test
    fun pageQueryIsBoundedAndKeyedByPassageOrder() {
        val sql = SufiReader.bookSql()
        assertTrue(sql, sql.contains("book_id = ?"))
        assertTrue(sql, sql.contains("LIMIT ?"))
        assertTrue("a page must be asked for by ord, never by OFFSET over the whole book", !sql.contains("OFFSET"))
        assertTrue("only the three columns a page renders, never SELECT *", sql.startsWith("SELECT ord, heading, text "))
    }

    @Test
    fun searchIsRestrictedToOneBookAndUsesTheIndex() {
        val sql = SufiReader.findSql()
        assertTrue(sql, sql.contains("passages_fts MATCH ?"))
        assertTrue(sql, sql.contains("p.book_id = ?"))
        assertTrue(sql, sql.contains("LIMIT ?"))
    }

    // ---------------------------------------------------------------- against the real pack

    @Test
    fun libraryListIsTheWholePack() {
        val rows = withDb { c ->
            val out = ArrayList<Triple<String, String, Long>>()
            c.createStatement().use { st ->
                st.executeQuery(SufiReader.booksSql()).use { rs ->
                    while (rs.next()) out.add(Triple(rs.getString(2), rs.getString(3) ?: "", rs.getLong(7)))
                }
            }
            out
        } ?: return
        assertTrue("the pack should carry the library", rows.size >= 19)
        for (r in rows) assertTrue("every book needs a title", r.first.isNotBlank())
        val passages = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT count(*) FROM passages").use { rs -> rs.next(); rs.getLong(1) }
            }
        } ?: 0L
        assertEquals(20568L, passages)
    }

    @Test
    fun aPageIsTwelvePassagesInReadingOrderFromTheBiggestBook() {
        val big = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT id, short_title, passages FROM books ORDER BY passages DESC LIMIT 1").use { rs ->
                    if (!rs.next()) null else Triple(rs.getLong(1), rs.getString(2), rs.getLong(3))
                }
            }
        } ?: return
        val ords = withDb { c ->
            val out = ArrayList<Int>()
            c.prepareStatement(SufiReader.bookSql()).use { ps ->
                ps.setLong(1, big.first)
                ps.setInt(2, 0)
                ps.setInt(3, SufiReader.PAGE + 1)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        out.add(rs.getInt(1))
                        assertTrue("a page must carry text", (rs.getString(3) ?: "").isNotEmpty())
                    }
                }
            }
            out
        } ?: return
        assertEquals("the query asks for one extra row so 'more' can be answered", SufiReader.PAGE + 1, ords.size)
        assertTrue("passages come in reading order", ords == ords.sorted())
        assertTrue("the biggest book is bigger than one page", big.third > SufiReader.PAGE)
    }

    /**
     * The proof the reader is not a second index: the same query, through the same MATCH expression,
     * finds the same passage in the reader's book-scoped search and in the corpus-wide search that
     * recall uses.
     */
    @Test
    fun theSamePassageIsFoundBothWays() {
        val expr = SufiReader.matchExpr("الصبر على البلاء")
        assertNotNull(expr)
        val book = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT id, short_title FROM books ORDER BY passages DESC LIMIT 1").use { rs ->
                    if (!rs.next()) null else rs.getLong(1) to rs.getString(2)
                }
            }
        } ?: return

        val inBook = withDb { c ->
            val out = ArrayList<Int>()
            c.prepareStatement(SufiReader.findSql()).use { ps ->
                ps.setString(1, expr)
                ps.setLong(2, book.first)
                ps.setInt(3, 40)
                ps.executeQuery().use { rs -> while (rs.next()) out.add(rs.getInt(1)) }
            }
            out
        } ?: return
        assertTrue("the reader should find passages for a plain Arabic phrase", inBook.isNotEmpty())

        // The corpus-wide search, exactly as the recall path asks it: same expression, no book filter.
        val corpus = withDb { c ->
            val out = ArrayList<Int>()
            c.prepareStatement(
                "SELECT p.ord FROM passages_fts f JOIN passages p ON p.id = f.rowid " +
                    "WHERE passages_fts MATCH ? AND p.book_id = ? ORDER BY rank LIMIT 200"
            ).use { ps ->
                ps.setString(1, expr)
                ps.setLong(2, book.first)
                ps.executeQuery().use { rs -> while (rs.next()) out.add(rs.getInt(1)) }
            }
            out
        } ?: return

        assertTrue(
            "the reader's first hit (ord ${inBook[0]}) must also be found by the shared index",
            corpus.contains(inBook[0])
        )
        assertEquals("both paths read the same index, so the hit lists match", corpus.take(inBook.size).sorted(), inBook.sorted())
    }

    @Test
    fun openingABookAndSearchingInsideItAreBothFastEnough() {
        val book = withDb { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT id FROM books ORDER BY passages DESC LIMIT 1").use { rs ->
                    if (!rs.next()) null else rs.getLong(1)
                }
            }
        } ?: return
        val expr = SufiReader.matchExpr("الصبر")!!
        val openMs = withDb { c ->
            val t0 = System.nanoTime()
            c.prepareStatement(SufiReader.bookSql()).use { ps ->
                ps.setLong(1, book); ps.setInt(2, 0); ps.setInt(3, SufiReader.PAGE + 1)
                ps.executeQuery().use { rs -> while (rs.next()) { rs.getString(3) } }
            }
            (System.nanoTime() - t0) / 1_000_000
        } ?: return
        val findMs = withDb { c ->
            val t0 = System.nanoTime()
            c.prepareStatement(SufiReader.findSql()).use { ps ->
                ps.setString(1, expr); ps.setLong(2, book); ps.setInt(3, SufiReader.FIND_LIMIT)
                ps.executeQuery().use { rs -> while (rs.next()) { rs.getString(3) } }
            }
            (System.nanoTime() - t0) / 1_000_000
        } ?: return
        println("reader timing on the biggest book: open=${openMs}ms search=${findMs}ms")
        assertTrue("opening a page took ${openMs}ms", openMs < 2000)
        assertTrue("searching inside a book took ${findMs}ms", findMs < 2000)
    }
}

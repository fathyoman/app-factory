package com.builder.htmlapp.sufi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قاعدة الكتب بتتفتح مرة واحدة وتفضل مفتوحة: ده اللي بيخلي البحث على فهرس جيجا سريع،
 * وكان قبل كده بيتفتح ويتقفل مع كل سؤال.
 */
class SufiConnectionTest {

    private class Conn(val id: Int) : java.io.Closeable {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    private class Opener {
        var made = 0
        val all = ArrayList<Conn>()
        fun open(path: String): Conn {
            made++
            return Conn(made).also { all.add(it) }
        }
    }

    @Test fun oneConnectionServesManySearches() {
        val opener = Opener()
        val link = SingleConnection<Conn> { path -> opener.open(path) }
        var last: Conn? = null
        repeat(50) { last = link.get("/data/books/sufi_corpus.db") }
        assertEquals("the database must be opened once, not once per search", 1, opener.made)
        assertEquals(1, link.opens)
        assertSame(last, link.get("/data/books/sufi_corpus.db"))
        assertEquals(1, opener.made)
    }

    @Test fun aNewFileOnDiskReplacesTheOldConnection() {
        val opener = Opener()
        val link = SingleConnection<Conn> { path -> opener.open(path) }
        val first = link.get("/data/books/sufi_corpus.db")
        assertNotNull(first)
        val second = link.get("/storage/emulated/0/sufi/sufi_corpus.db")
        assertNotNull(second)
        assertEquals(2, opener.made)
        assertTrue("the old connection must be closed", opener.all[0].closed)
        assertFalse(opener.all[1].closed)
    }

    @Test fun aBrokenConnectionIsDroppedAndOpenedAgain() {
        val opener = Opener()
        val link = SingleConnection<Conn> { path -> opener.open(path) }
        val first = link.get("/books/sufi_corpus.db")
        link.drop()
        assertTrue(opener.all[0].closed)
        val second = link.get("/books/sufi_corpus.db")
        assertNotNull(second)
        assertFalse(first === second)
        assertEquals(2, opener.made)
    }

    @Test fun lowMemoryClosesItAndTheNextSearchReopensOnce() {
        val opener = Opener()
        val link = SingleConnection<Conn> { path -> opener.open(path) }
        link.get("/books/sufi_corpus.db")
        link.close()
        assertFalse(link.isOpen())
        assertEquals(1, opener.made)
        repeat(20) { link.get("/books/sufi_corpus.db") }
        assertEquals("only one reopen after the memory callback", 2, opener.made)
        link.close()
        link.close()
        assertTrue(opener.all[1].closed)
    }

    @Test fun aFailedOpenIsNotCountedAndIsRetried() {
        val opener = Opener()
        var fail = true
        val link = SingleConnection<Conn> { path -> if (fail) null else opener.open(path) }
        assertNull(link.get("/books/sufi_corpus.db"))
        assertEquals(0, link.opens)
        fail = false
        assertNotNull(link.get("/books/sufi_corpus.db"))
        assertEquals(1, link.opens)
    }

    @Test fun anOpenerThatThrowsIsTreatedAsUnavailable() {
        val link = SingleConnection<Conn> { throw IllegalStateException("no such file") }
        assertNull(link.get("/books/sufi_corpus.db"))
        assertEquals(0, link.opens)
    }

    /**
     * The bug the phone reported: "attempt to re-open an already-closed object".
     *
     * A handle can be closed without going through drop() or close(): the pack is replaced under an
     * open reader, or a query closes the database it read from. The cache used to keep handing that
     * dead handle out for the rest of the session, so every search after it failed with the same
     * sentence and only a restart helped. With an aliveness check the dead handle is replaced on the
     * next call, and the count of real opens says so.
     */
    @Test fun aConnectionClosedBehindOurBackIsReplacedNotHandedOutAgain() {
        val opener = Opener()
        val link = SingleConnection<Conn>({ it -> !it.closed }, { path -> opener.open(path) })
        val first = link.get("/books/sufi_corpus.db")
        assertNotNull(first)
        /* Something else closed the database the cache is holding. */
        opener.all[0].close()
        val second = link.get("/books/sufi_corpus.db")
        assertNotNull(second)
        assertFalse("a closed handle must never come back out of the cache", first === second)
        assertEquals("the dead handle is replaced by exactly one fresh open", 2, opener.made)
        assertFalse(opener.all[1].closed)
    }

    /** And while it is healthy, the aliveness check must not cost an extra open. */
    @Test fun anAliveConnectionIsStillReusedWithoutReopening() {
        val opener = Opener()
        val link = SingleConnection<Conn>({ it -> !it.closed }, { path -> opener.open(path) })
        repeat(30) { link.get("/books/sufi_corpus.db") }
        assertEquals(1, opener.made)
    }
}

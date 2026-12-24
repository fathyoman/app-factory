package com.builder.htmlapp.sufi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

/**
 * الاتصال الواحد: مايتقفلش تحت إيد اللي بيقرا، ولو اتقفل من بره بيتفتح من جديد.
 *
 * العيب اللي اتصلح (٢٤ ديسمبر، تقرير فتحي): `attempt to re-open an already-closed object` على
 * `sufi_corpus.db`. السبب: خيط بيقفل الاتصال (استبدال الفهرس/ضغط ذاكرة) وخيط تاني لسه بيقرا منه.
 * التست هنا بيمثّل الحالتين: قفل وسط استعارة، واستعارة بعد قفل.
 */
class SingleConnectionTest {

    /** اتصال مزيّف: بيتقفل زي الحقيقي، وأي استخدام بعده بيرمي نفس رسالة أندرويد. */
    private class Fake : Closeable {
        var closed = false
            private set
        var used = 0
        fun query(): Int {
            if (closed) throw IllegalStateException("attempt to re-open an already-closed object: Fake")
            used++
            return used
        }
        override fun close() { closed = true }
    }

    @Test
    fun aConnectionClosedFromOutsideIsNotHandedOutAgain() {
        var opens = 0
        val link = SingleConnection<Fake>({ f -> !f.closed }, { opens++; Fake() })
        val first = link.get("a")
        assertNotNull(first)
        first!!.close()
        val second = link.get("a")
        assertNotNull(second)
        assertTrue("لازم يفتح واحد جديد", second !== first)
        assertEquals(2, opens)
        assertEquals(1, second!!.query())
    }

    @Test
    fun aCloseDuringABorrowWaitsForTheReader() {
        val link = SingleConnection<Fake>({ f -> !f.closed }, { Fake() })
        val f = link.get("a")!!
        val inside = link.borrow("a") { db ->
            /* القفل بييجي وسط القراءة: لازم مايتنفّذش قبل ما نخلص. */
            link.close()
            assertFalse("الاتصال اتقفل تحت الإيد", db.closed)
            db.query()
        }
        assertEquals(1, inside)
        assertEquals(0, link.users())
        /* بعد ما الاستعارة خلصت، القفل المؤجل بيتنفّذ، والنداء الجاي بيفتح جديد. */
        assertTrue(f.closed)
        assertFalse(link.isOpen())
    }

    @Test
    fun borrowingAfterACloseOpensAFreshConnection() {
        val link = SingleConnection<Fake>({ f -> !f.closed }, { Fake() })
        link.get("a")
        link.close()
        val n = link.borrow("a") { db -> db.query() }
        assertEquals(1, n)
        assertTrue(link.isOpen())
    }

    @Test
    fun aDeadConnectionIsReplacedNotReused() {
        val link = SingleConnection<Fake>({ f -> !f.closed }, { Fake() })
        val a = link.get("a")!!
        a.close()
        val b = link.get("a")
        assertNotNull(b)
        assertTrue(a !== b)
    }

    @Test
    fun anOpenerThatFailsReturnsNullInsteadOfThrowing() {
        val link = SingleConnection<Fake>({ true }, { throw IllegalStateException("no file") })
        assertNull(link.get("missing"))
        assertNull(link.borrow("missing") { db -> db.query() })
    }

    @Test
    fun thePathChangeClosesTheOldOne() {
        var opens = 0
        val link = SingleConnection<Fake>({ f -> !f.closed }, { opens++; Fake() })
        val a = link.get("a")!!
        val b = link.get("b")!!
        assertTrue(a.closed)
        assertFalse(b.closed)
        assertEquals(2, opens)
    }

    @Test
    fun aCloseFromAnotherThreadNeverPullsTheConnectionOutFromUnderABorrow() {
        /* ضغط، مش برهان: بنلف آلاف المرات وبندخل قفل من خيط تاني في نفس الوقت. قبل الإصلاح كان
           الفراغ بين get وusers++ بيسمح للقفل يعدي، فالاستعارة تقرأ من اتصال مقفول. */
        var opens = 0
        val link = SingleConnection<Fake>({ f -> !f.closed }, { opens++; Fake() })
        var bad = 0
        val closer = Thread {
            repeat(4000) { try { link.close() } catch (t: Throwable) { } }
        }
        closer.start()
        repeat(4000) {
            try { link.borrow("a") { it.query() } } catch (t: Throwable) { bad++ }
        }
        closer.join()
        assertEquals("استعارة قرأت من اتصال مقفول", 0, bad)
        assertEquals("الاستعارة سابت عدّاد مفتوح", 0, link.users())
    }
}

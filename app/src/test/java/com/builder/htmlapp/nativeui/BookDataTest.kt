package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قراءة ردود القارئ: `null` مش نص، وآخر الكتاب مش زر.
 *
 * العيب اللي بيمنعه: `optString` على `JSONObject.NULL` بترجّع النص «null»، فالقايمة كانت هتطلع
 * «null — ت nullهـ» تحت كل كتاب مش ليه مؤلف أو سنة وفاة. والحالة التانية: لو `nextOrd` اتقري
 * غلط، زر «كمّل القراءة» بيفضل موجود في آخر صفحة ومش بيعمل حاجة.
 */
class BookDataTest {

    private val booksJson = """
        {"ready":true,"books":[
          {"id":7,"title":"الرسالة القشيرية","full":"الرسالة القشيرية","author":"القشيري","death":465,"note":null,"passages":312,"chars":90000},
          {"id":9,"title":"مجموع بلا مؤلف","full":"مجموع","author":null,"death":null,"note":null,"passages":12,"chars":800}
        ]}
    """.trimIndent()

    @Test
    fun aMissingAuthorOrDeathIsEmptyNotTheWordNull() {
        val lib = BookData.parseLibrary(booksJson)
        assertTrue(lib.ready)
        assertEquals(2, lib.books.size)
        assertEquals("القشيري", lib.books[0].author)
        assertEquals("465", lib.books[0].death)
        assertEquals("", lib.books[1].author)
        assertEquals("", lib.books[1].death)
        assertEquals("", BookData.rowSubtitle(lib.books[1]))
        assertEquals("القشيري — ت 465هـ", BookData.rowSubtitle(lib.books[0]))
    }

    @Test
    fun aReaderThatIsNotReadySaysSo() {
        val lib = BookData.parseLibrary("{\"ready\":false,\"books\":[]}")
        assertFalse(lib.ready)
        assertTrue(lib.books.isEmpty())
        assertFalse(BookData.parseLibrary("").ready)
        assertFalse(BookData.parseLibrary("not json").ready)
        assertFalse(BookData.parseLibrary(null).ready)
    }

    @Test
    fun thePageCarriesItsPassagesAndTheNextOrdinal() {
        val page = BookData.parsePage(
            """
            {"ready":true,"book":{"id":7,"title":"الرسالة","full":"الرسالة","author":"القشيري","death":465,"passages":312},
             "fromOrd":0,
             "items":[{"ord":1,"heading":"باب التوبة","text":"اول مقطع"},{"ord":2,"heading":null,"text":"تاني مقطع"}],
             "nextOrd":3}
            """.trimIndent()
        )
        assertTrue(page.ready)
        assertEquals("الرسالة", page.book?.title)
        assertEquals(2, page.items.size)
        assertEquals(1, page.items[0].ord)
        assertEquals("باب التوبة", page.items[0].heading)
        assertEquals("", page.items[1].heading)
        assertEquals(3, page.nextOrd)
    }

    @Test
    fun theLastPageHasNoNextOrdinal() {
        val page = BookData.parsePage(
            """
            {"ready":true,"book":{"id":7,"title":"الرسالة","author":null,"death":null,"passages":312},
             "fromOrd":300,"items":[{"ord":312,"heading":null,"text":"آخر مقطع"}],"nextOrd":null}
            """.trimIndent()
        )
        assertTrue(page.ready)
        assertNull("آخر الكتاب مالوش مقطع بعده", page.nextOrd)
        assertEquals(1, page.items.size)
    }

    @Test
    fun aFailedOpenIsNotAnEmptyBook() {
        val page = BookData.parsePage("{\"ready\":false}")
        assertFalse(page.ready)
        assertNull(page.book)
        assertEquals("مش قادر أفتح الكتاب ده.", BookData.openFailedNote(""))
    }

    @Test
    fun hitsAreReadWithTheirOrdinal() {
        val hits = BookData.parseHits(
            """{"ready":true,"mode":"fts","hits":[{"ord":44,"heading":"باب","text":"فيه الصلاة"},{"ord":90,"heading":null,"text":"الصلاة تاني"}]}"""
        )
        assertEquals(2, hits.size)
        assertEquals(44, hits[0].ord)
        assertEquals("باب", hits[0].heading)
        assertEquals("", hits[1].heading)
        assertTrue(BookData.parseHits("{\"ready\":false,\"hits\":[]}").isEmpty())
        assertTrue(BookData.parseHits("garbage").isEmpty())
    }

    @Test
    fun theListFilterUsesTheSameFoldingAsTheBookSearch() {
        val books = BookData.parseLibrary(booksJson).books
        assertEquals(2, BookData.filter(books, "").size)
        assertEquals(1, BookData.filter(books, "قشيري").size)
        assertEquals(1, BookData.filter(books, "الرسالة").size)
        assertEquals("التطبيع لازم يلاقي «القشيرية» بـ«قشيري»", 1, BookData.filter(books, "القشيريه").size)
        assertTrue(BookData.filter(books, "مالوش وجود").isEmpty())
    }

    @Test
    fun thePackNoteDistinguishesPreparingFromMissing() {
        assertTrue(BookData.packNote("ready", 100).isEmpty())
        assertTrue(BookData.packNote("", 0).isEmpty())
        assertEquals(
            "الكتب لسه بتتجهز على الموبايل — 40%. أول مرة بتنزل مرة واحدة وبعدها بتفضل.",
            BookData.packNote("DOWNLOADING", 40)
        )
        assertEquals(
            "الكتب لسه بتتجهز على الموبايل. أول مرة بتنزل مرة واحدة وبعدها بتفضل.",
            BookData.packNote("DOWNLOADING", 0)
        )
        assertEquals("مكتبة الكتب مش جاهزة على الموبايل لسه.", BookData.notReadyNote(""))
    }

    @Test
    fun theNotesSayTheCountAndWhatToDoNext() {
        assertEquals("2 كتاب في مكتبتك. دوس على أي كتاب تقراه، وفيه بحث جوه الكتاب نفسه.", BookData.listNote(2, ""))
        assertEquals("1 كتاب. دوس على أي كتاب تقراه، وفيه بحث جوه الكتاب نفسه.", BookData.listNote(1, "قشيري"))
        assertEquals("مفيش نتيجة لـ«صلاة» جوه الكتاب ده.", BookData.hitNote(0, " صلاة "))
        assertEquals("3 نتيجة جوه الكتاب — دوس على أي واحدة تروح لمكانها.", BookData.hitNote(3, "صلاة"))
        assertEquals("آخر الكتاب.", BookData.lastPageNote())
        assertEquals("مفيش كتب في المكتبة.", BookData.emptyNote())
    }
}

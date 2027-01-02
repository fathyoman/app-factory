package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تطبيع النص وبحثه: نفس قواعد الصفحة بالحرف.
 *
 * العيب اللي بيمنعه: الواحد بيدوّر «صلاة» في كتاب مكتوب فيه «الصلاة» بالتشكيل، فالقارئ يقول
 * «مفيش نتيجة» — وهو فيه. القواعد دي كانت في الجافاسكريبت ومكانتش مقيسة، وأي اختلاف بينها
 * وبين فلتر القايمة بيخلّي كتاب موجود يختفي من البحث.
 */
class BookTextTest {

    @Test
    fun diacriticsAndTatweelAreDropped() {
        // التشكيل والتطويل بيتشالوا، والة بتتوحّد لهاء — فالمقارنة بتبقى على «صلاه».
        assertEquals("صلاه", BookText.norm("صَلَاة"))
        assertEquals("كتاب", BookText.norm("كتـــاب"))
        assertEquals("", BookText.norm("ًٌٍَُِّْ"))
    }

    @Test
    fun alefYaAndTaMarbutaFold() {
        assertEquals("احمد", BookText.norm("أحمد"))
        assertEquals("ابراهيم", BookText.norm("إبراهيم"))
        assertEquals("ايات", BookText.norm("آيات"))
        assertEquals("مصطفي", BookText.norm("مصطفى"))
        assertEquals("مكتبه", BookText.norm("مكتبة"))
        assertEquals("مومن", BookText.norm("مؤمن"))
        assertEquals("سيل", BookText.norm("سئل"))
    }

    @Test
    fun arabicDigitsBecomeAsciiAndCaseFolds() {
        assertEquals("1995", BookText.norm("١٩٩٥"))
        assertEquals("abc", BookText.norm("ABC"))
    }

    @Test
    fun spansPointAtTheOriginalTextNotTheNormalisedCopy() {
        // «الصَّلَاة» فيها تشكيل، فالكلمة المطبعة أقصر من الأصل. المواضع لازم تكون في الأصل،
        // واللي بيتظلل هو الحروف الأصلية بالتشكيل — مش نسخة مطبعة.
        val text = "والصَّلَاة على النبي"
        val spans = BookText.spans(text, "الصلاة")
        assertEquals(1, spans.size)
        val cut = text.substring(spans[0].start, spans[0].end)
        assertEquals("الصلاه", BookText.norm(cut))
        assertTrue("التظليل بيغطي التشكيل اللي جوه الكلمة", cut.length > BookText.norm(cut).length)
    }

    @Test
    fun everyWordOfTheQueryGetsItsOwnSpan() {
        val text = "لا إله إلا الله"
        val spans = BookText.spans(text, "لا اله")
        // «لا» في أول النص، و«اله» في «إله»، و«لا» جوه «إلا» — تلات مواضع.
        assertEquals(3, spans.size)
        val terms = setOf("لا", "اله")
        for (s in spans) {
            assertTrue("كل موضع لازم يكون كلمة من الاستعلام", BookText.norm(text.substring(s.start, s.end)) in terms)
        }
    }

    @Test
    fun overlappingWordsMergeIntoOneSpan() {
        // «ال» و«لا» في «الا» بيتداخلوا، فبيبقوا موضع واحد من أوله لآخره.
        val spans = BookText.spans("الا", "ال لا")
        assertEquals(1, spans.size)
        assertEquals(0, spans[0].start)
        assertEquals(3, spans[0].end)
    }

    @Test
    fun anEmptyQueryMarksNothing() {
        assertTrue(BookText.spans("كتاب", "").isEmpty())
        assertTrue(BookText.spans("كتاب", "   ").isEmpty())
        assertTrue(BookText.spans("", "كتاب").isEmpty())
    }

    @Test
    fun theContextWindowKeepsTheHitAndSaysWhenItCut() {
        val filler = "ا".repeat(400)
        val text = filler + "الصلاة" + filler
        val w = BookText.window(text, "صلاة")
        assertTrue("الكلمة لازم تكون جوه النافذة", BookText.norm(w.text).contains("صلاه"))
        assertEquals(1, w.marks.size)
        assertEquals("صلاه", BookText.norm(w.text.substring(w.marks[0].start, w.marks[0].end)))
        assertTrue("اتقص من الأول", w.head)
        assertTrue("اتقص من الآخر", w.tail)
        assertTrue("النافذة أقصر من النص", w.text.length < text.length)
    }

    @Test
    fun aHitAtTheStartDoesNotClaimItWasCut() {
        val w = BookText.window("الصلاة نور", "صلاة")
        assertFalse(w.head)
        assertFalse(w.tail)
        assertEquals("الصلاة نور", w.text)
        assertEquals("صلاه", BookText.norm(w.text.substring(w.marks[0].start, w.marks[0].end)))
    }

    @Test
    fun noHitStillGivesAReadableLine() {
        val w = BookText.window("ا".repeat(500), "مفيش")
        assertTrue(w.marks.isEmpty())
        assertEquals(160, w.text.length)
        assertTrue(w.tail)
    }
}

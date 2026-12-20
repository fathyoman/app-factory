package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الحقائق: المفتاح، والاستبدال.
 *
 * اللي بيتأكد هنا: إن نفس الحقيقة بصياغة فيها تشكيل أو تطويل بتطلع نفس المفتاح، وإن الحقيقة
 * القديمة بتتعلّم superseded لما القيمة تتغيّر، وإن القيمة نفسها مش بتستبدل نفسها، وإن الحقيقة
 * الفاضية مابتتكتبش. اللي مش هنا: الكتابة في SQLite على الجهاز.
 */
class FactsTest {

    @Test
    fun theSameFactWithDiacriticsOrTatweelGetsTheSameKey() {
        val a = Facts.key("pref", "العربية الزرقا")
        val b = Facts.key("pref", "العربيــة  الزرقا")
        val c = Facts.key("pref", "العَرَبِيَّة الزرقا")
        assertEquals(a, b)
        assertEquals(a, c)
        assertTrue(a, a.startsWith("pref:"))
    }

    @Test
    fun alefAndYaaFormsFoldTogether() {
        assertEquals(Facts.key("k", "أحمد"), Facts.key("k", "احمد"))
        assertEquals(Facts.key("k", "مصطفى"), Facts.key("k", "مصطفي"))
    }

    @Test
    fun aDifferentValueSupersedesTheActiveFact() {
        val old = Facts.of("decision", "السرعة", "0.7", 5, 100L)!!
        val incoming = Facts.of("decision", "السرعة", "0.9", 5, 200L)!!
        assertEquals(listOf(old.id), Facts.supersededBy(listOf(old), incoming))
    }

    @Test
    fun theSameValueDoesNotSupersedeItself() {
        val old = Facts.of("decision", "السرعة", "0.9", 5, 100L)!!
        val same = Facts.of("decision", "السرعة", "0.9", 5, 200L)!!
        assertTrue(Facts.supersededBy(listOf(old), same).isEmpty())
    }

    @Test
    fun anAlreadySupersededFactIsNotSupersededTwice() {
        val old = Facts.of("decision", "السرعة", "0.7", 5, 100L)!!.copy(status = Facts.SUPERSEDED, supersededBy = "x")
        val incoming = Facts.of("decision", "السرعة", "0.9", 5, 200L)!!
        assertTrue(Facts.supersededBy(listOf(old), incoming).isEmpty())
    }

    @Test
    fun anEmptyFactIsNotStoredAndImportanceIsClamped() {
        assertNull(Facts.of("pref", "x", "   ", 3, 1L))
        val f = Facts.of("pref", "x", "قيمة", 99, 1L)
        assertNotNull(f)
        assertEquals(10, f!!.importance)
        assertEquals(0, Facts.of("pref", "x", "قيمة", -4, 1L)!!.importance)
    }

    @Test
    fun theIdIsStableForTheSameFactAndDiffersForAnother() {
        val a = Facts.of("pref", "x", "قيمة", 1, 10L)!!
        val b = Facts.of("pref", "x", "قيمة", 1, 10L)!!
        val c = Facts.of("pref", "x", "قيمة تانية", 1, 10L)!!
        assertEquals(a.id, b.id)
        assertNotEquals(a.id, c.id)
    }

    @Test
    fun sayingTheSameFactLaterIsTheSameRowAndNotASecondOne() {
        val first = Facts.of("pref", "القهوة", "من غير سكر", 5, 100L)!!
        val later = Facts.of("pref", "القهوة", "من غير سكر", 5, 900L)!!
        assertEquals("same fact, same row", first.id, later.id)
        assertTrue("the newer time is what the store refreshes", later.lastSeen > first.lastSeen)
    }
}

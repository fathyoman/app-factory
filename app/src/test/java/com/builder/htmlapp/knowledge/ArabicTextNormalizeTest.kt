package com.builder.htmlapp.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تطبيع النص اللي البحث بيقارن بيه (٢٤ ديسمبر).
 *
 * العيب: المسافة غير الفاصلة U+00A0 كانت بتلزق الكلمتين في بعض، لأن `\s+` في جافا
 * ASCII فمش بتفصلها، ومكانتش في قايمة اللي بيتشال. الحل: تتوحّد لمسافة عادية —
 * مش تتشال، لأن شيلها بيلزق الكلمتين.
 */
class ArabicTextNormalizeTest {

    @Test fun aNonBreakingSpaceSeparatesLikeANormalSpace() {
        val nbsp = ArabicText.normalize("الصبر\u00A0والشكر")
        assertEquals("الصبر والشكر", nbsp)
        assertTrue("الكلمتين لزقوا في بعض", nbsp.contains(" "))
        assertEquals(ArabicText.normalize("الصبر والشكر"), nbsp)
    }

    @Test fun otherUnicodeSpacesBehaveTheSame() {
        assertEquals(ArabicText.normalize("الصبر والشكر"), ArabicText.normalize("الصبر\u202Fوالشكر"))
        assertEquals(ArabicText.normalize("الصبر والشكر"), ArabicText.normalize("الصبر\u2009والشكر"))
    }

    @Test fun theNbspIsNotDroppedFromTheText() {
        /* لو اتشالت بدل ما تتوحّد، «الصبروالشكر» تبقى كلمة واحدة — ودي عيب تاني. */
        assertTrue("المسافة اتشالت", ArabicText.normalize("الصبر\u00A0والشكر") != "الصبروالشكر")
    }

    @Test fun normalTextIsUnchanged() {
        assertEquals("الصبر والشكر", ArabicText.normalize("الصبر والشكر"))
        assertEquals("", ArabicText.normalize(""))
    }
}

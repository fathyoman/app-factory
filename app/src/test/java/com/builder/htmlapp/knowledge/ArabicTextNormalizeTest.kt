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

/**
 * فلتر الكلمات الوظيفية (٢٤ ديسمبر).
 *
 * العيب: STOP كانت مكتوبة بـ«على» و«إلى» (بألف مقصورة 0649)، وnormalize بيحوّل
 * 0649→064A، فالكلمتين عمروا ما طابقوا «علي» و«الي» اللي tokens() بتطلعهم،
 * وفضلوا في الاستعلام كأنهم دلاليين.
 */
class ArabicTextStopwordsTest {

    /* ٢٤ ديسمبر: الفلتر بيتطبّق في groups() مش في tokens() — tokens() فاصل بس،
       وCannedBank بيستخدمه كده. التست القديم كان بيقيس على tokens() فوقع. */
    @Test fun alefMaksuraStopwordsAreRecognised() {
        val g = ArabicText.groups("الصبر على البلاء وإلى الله المصير")
        val flat = g.flatten()
        assertTrue("«علي» فضلت في المجموعات: $flat", flat.none { it == "علي" })
        assertTrue("«الي» فضلت في المجموعات: $flat", flat.none { it == "الي" })
        assertTrue("الكلمة الدلالية اتشالت: $flat", flat.any { it == "الصبر" })
    }

    @Test fun theStopSetItselfIsNormalised() {
        /* أي كلمة في STOP لازم تكون بنفس الشكل اللي groups() بتقارن بيه. */
        val g = ArabicText.groups("على إلى في من عن")
        assertTrue("كلها وظيفية، المفروض تختفي: $g", g.isEmpty())
    }

    @Test fun groupsDoNotCarryTheStopwords() {
        val g = ArabicText.groups("ايه اللي على الصبر")
        val flat = g.flatten()
        assertTrue("المجموعات فيها «علي»: $flat", flat.none { it == "علي" })
    }
}

package com.builder.htmlapp.sufi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجزء النقي من recall(): بناء استعلام "أي كلمة"، وعدّ كلمات السؤال اللي ظهرت في المقطع،
 * والحد اللي تحته المقطع مايتقبلش. ده اللي بيقرر إذا كان الرد هيقول "من كتبك" ولا "مش من الكتب"،
 * فبيتختبر على الـJVM من غير قاعدة ولا أندرويد.
 */
class SufiRecallTest {

    @Test fun needRisesWithTheNumberOfWords() {
        assertEquals(1, NawahSufiIndex.needFor(0))
        assertEquals(1, NawahSufiIndex.needFor(1))
        assertEquals(2, NawahSufiIndex.needFor(2))
        assertEquals(2, NawahSufiIndex.needFor(3))
        assertEquals(3, NawahSufiIndex.needFor(4))
        assertEquals(3, NawahSufiIndex.needFor(5))
        assertEquals(4, NawahSufiIndex.needFor(6))
        assertEquals(6, NawahSufiIndex.needFor(10))
    }

    @Test fun matchQueryIsStillAllOfTheSameTermExpressions() {
        val terms = listOf("الصبر", "الرضا")
        assertEquals(NawahSufiIndex.allQuery(terms), NawahSufiIndex.matchQuery("الصبر الرضا"))
        assertEquals(
            NawahSufiIndex.termExpr("الصبر") + " AND " + NawahSufiIndex.termExpr("الرضا"),
            NawahSufiIndex.matchQuery("الصبر الرضا")
        )
    }

    @Test fun anyQueryOrsTheSameExpressions() {
        val terms = listOf("الصبر", "الرضا")
        val q = NawahSufiIndex.anyQuery(terms)!!
        assertEquals(NawahSufiIndex.termExpr("الصبر") + " OR " + NawahSufiIndex.termExpr("الرضا"), q)
        assertTrue(q, q.contains("stem_norm"))
        assertTrue(q, q.contains("heading_norm"))
        assertTrue(q, q.contains("body_norm"))
    }

    /**
     * النجمة لازم تكون برة علامة التنصيص: "صبر"* بتبحث بالسابقة، أما "صبر*" فبتتقرأ كلمة واحدة
     * فيها نجمة فما بتلاقي حاجة. ده كان في الكود قبل كده وبيسقّط نص النتايج من غير ما يبان.
     */
    @Test fun stemPrefixIsARealPrefixQuery() {
        val q = NawahSufiIndex.termExpr("الصبر")
        assertTrue(q, q.contains("\"صبر\"*"))
        assertFalse(q, q.contains("\"صبر*\""))
    }

    @Test fun shortAndStopWordsAreAskedInBodyAndHeadingOnly() {
        val q = NawahSufiIndex.termExpr("في")
        assertTrue(q, q.contains("body_norm"))
        assertTrue(q, q.contains("heading_norm"))
        assertFalse(q, q.contains("stem_norm"))
    }

    @Test fun emptyQuestionHasNoQuery() {
        assertEquals(null, NawahSufiIndex.allQuery(emptyList()))
        assertEquals(null, NawahSufiIndex.anyQuery(emptyList()))
    }

    @Test fun coverageCountsWordsThatAppearedThroughTheirStem() {
        val terms = listOf("الصبر", "الرضا", "الصوفيه")
        assertEquals(1, NawahSufiIndex.coverage(terms, "باب في الصبر على البلاء", null))
        assertEquals(2, NawahSufiIndex.coverage(terms, "نص", "الرضا والصوفيه"))
        assertEquals(0, NawahSufiIndex.coverage(terms, "", null))
    }

    @Test fun coverageSeesAPluralInTheText() {
        val terms = listOf("الذكر", "المريد")
        assertEquals(2, NawahSufiIndex.coverage(terms, "فصل في الذكر وأحوال المريدين", null))
    }

    @Test fun coverageOfTheEmptyQuestionIsZero() {
        assertEquals(0, NawahSufiIndex.coverage(emptyList(), "أي نص", "أي عنوان"))
    }
}

package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المقطّع: النص بيتحوّل لنفس الأرقام اللي الموديل اتدرّب عليها.
 *
 * اللي بيتأكد هنا: المسافة بتبقى علامة البداية، والحروف اللي مش في القاموس بتبقى <unk> مش بتتشال،
 * وأطول مقطع بيفوز لو درجته أعلى، وحد التوكنز بيتقص. اللي مش هنا: قاموس الموديل الحقيقي
 * (١٧ ميجا بينزل مع الموديل)، والفحص الحقيقي هو selfTest على الجهاز.
 */
class UnigramTokenizerTest {

    /* قاموس صغير بالشكل اللي الموديل بيجيبه: [token, score]. */
    private fun tok(): UnigramTokenizer {
        val vocab = linkedMapOf(
            "<pad>" to 0, "<s>" to 1, "</s>" to 2, "<unk>" to 3,
            "\u2581" to 4, "\u2581شغل" to 5, "شغل" to 6, "\u2581ال" to 7, "جيم" to 8, "\u2581في" to 9
        )
        val scores = floatArrayOf(0f, 0f, 0f, -6f, -1f, -0.5f, -2f, -1.5f, -1.2f, -1.4f)
        return UnigramTokenizer(vocab, scores, 3, -6f, 1, 2)
    }

    @Test
    fun spacesBecomeTheMetaspaceMarkerAndTheTextStartsWithOne() {
        assertEquals("\u2581شغل", tok().normalize("شغل"))
        assertEquals("\u2581في\u2581ال\u2581شغل", tok().normalize("في  ال شغل"))
        assertTrue("النص الفاضي بيبقى علامة واحدة", tok().normalize("   ").startsWith("\u2581"))
    }

    @Test
    fun theWholeWordWinsWhenItsScoreIsHigherThanItsParts() {
        /* «▁شغل» درجته أعلى من «▁» + «شغل»، فلازم يتاخد مقطع واحد. */
        val ids = tok().encode("شغل")
        assertEquals(3, ids.size)
        assertEquals(1, ids[0])
        assertEquals(5, ids[1])
        assertEquals(2, ids[2])
    }

    @Test
    fun unknownCharactersBecomeOneUnknownTokenEach() {
        /* «▁» مقطوع معروف، و«ز» مش في القاموس فبيبقى توكن واحد <unk> — مش بيتشال. */
        val ids = tok().encode("ز")
        assertEquals(4, ids.size)
        assertEquals(4, ids[1])
        assertEquals(3, ids[2])
        assertEquals(2, ids[3])
    }

    @Test
    fun theCapIsRespectedAndTheEndTokenIsNotLostWhenItFits() {
        val ids = tok().encode("شغل جيم شغل", 4)
        assertEquals(4, ids.size)
        assertEquals(1, ids[0])
    }

    @Test
    fun anEmptyVocabularyIsRefusedInsteadOfGuessed() {
        assertNull(UnigramTokenizer.parse("{}"))
        assertNull(UnigramTokenizer.parse("not json at all"))
    }

    @Test
    fun parsingTheRealShapeGivesTheSameIds() {
        val json = """
            {"model":{"type":"Unigram","unk_id":3,"vocab":[["<pad>",0.0],["<s>",0.0],["</s>",0.0],["<unk>",-6.0],
            ["\u2581",-1.0],["\u2581شغل",-0.5],["شغل",-2.0]]},
            "added_tokens":[{"id":1,"content":"<s>","special":true},{"id":2,"content":"</s>","special":true}]}
        """.trimIndent()
        val t = UnigramTokenizer.parse(json)
        assertNotNull(t)
        val ids = t!!.encode("شغل")
        assertEquals(listOf(1, 5, 2), ids.toList())
    }
}

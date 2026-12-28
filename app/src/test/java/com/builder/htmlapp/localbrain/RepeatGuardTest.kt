package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * كاشف التكرار على مراحله: كل مرحلة بتتمسك لوحدها، والإجابة السليمة بتعدي.
 * من غير موديل ومن غير إنجن.
 */
class RepeatGuardTest {

    private val question = "ايه هو الإخلاص عند الجنيد؟"

    @Test fun a_real_answer_passes_every_stage() {
        val answer = "الإخلاص عند الجنيد تصفية القلب من كل ما سوى الله. " +
            "وقال إنه إفراد الله بالقصد في كل حركة وسكون. " +
            "ومنازله أولها التوبة وآخرها الرضا."
        val v = RepeatGuard.inspect(question, answer)
        assertEquals(RepeatGuard.Stage.NONE, v.stage)
        assertFalse(v.repeated)
    }

    @Test fun the_same_answer_as_the_question_is_an_echo() {
        val v = RepeatGuard.inspect(question, question)
        assertEquals(RepeatGuard.Stage.ECHO, v.stage)
        assertTrue(v.repeated)
    }

    @Test fun the_same_sentence_twice_inside_the_reply_is_caught() {
        val sentence = "الإخلاص هو تصفية القلب من كل ما سوى الله"
        val v = RepeatGuard.inspect(question, sentence + ". " + sentence + ".")
        assertEquals(RepeatGuard.Stage.SENTENCE, v.stage)
        assertTrue(v.detail.contains("twice"))
    }

    @Test fun a_refrain_returning_in_a_later_verse_is_not_mistaken_for_a_loop() {
        val refrain = "يا رب صل على النبي واغفر لنا وارحمنا"
        val answer = refrain + ". " +
            "والقلب يرجو رحمة الرحمن في كل حين. " +
            "نسأل الله سترًا وعفوًا ورضوانًا. " +
            refrain + "."
        assertEquals(RepeatGuard.Stage.NONE, RepeatGuard.inspect(question, answer).stage)
    }

    @Test fun a_repeated_segment_that_is_not_a_whole_sentence_is_caught() {
        /* نفس الـ٨ كلمات مرتين جوّه جملة طويلة، من غير ما تتكرر جملة كاملة. */
        val segment = "ثم قال الشيخ في كتابه إن القلب يصفو بذكر الله وحده"
        val answer = "الكلام طويل شوية عن الإخلاص. " + segment + " وبعدين كمل كلامه. " + segment + " وبعدين سكت."
        val v = RepeatGuard.inspect(question, answer)
        assertEquals(RepeatGuard.Stage.SEGMENT, v.stage)
    }

    @Test fun a_reply_that_ran_past_its_turn_is_caught() {
        val v = RepeatGuard.inspect(question, "الإخلاص تصفية القلب.<|im_start|>user\nسؤال تاني")
        assertEquals(RepeatGuard.Stage.TURN_MARKER, v.stage)
    }

    @Test fun a_short_reply_is_never_flagged() {
        for (short in listOf("تمام", "الجواب", "مش عارف", "الإخلاص تصفية القلب."))
            assertEquals(short, RepeatGuard.Stage.NONE, RepeatGuard.inspect(question, short).stage)
    }

    @Test fun an_empty_reply_is_not_a_repetition() {
        assertEquals(RepeatGuard.Stage.NONE, RepeatGuard.inspect(question, null).stage)
        assertEquals(RepeatGuard.Stage.NONE, RepeatGuard.inspect(question, "   ").stage)
    }
}

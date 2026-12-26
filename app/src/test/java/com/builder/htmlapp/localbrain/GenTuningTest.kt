package com.builder.htmlapp.localbrain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * عقوبة التكرار من الإعدادات: الافتراضي، واللي المستخدم بيختاره، واللي بيترفض.
 *
 * القاعدة اللي الملف ده بيحرسها: القيمة اللي بتتحفظ هي القيمة اللي بيشتغل بيها المحرك فعلًا —
 * مش قيمة في الشاشة وقيمة في الكود.
 */
class GenTuningTest {

    @After fun backToDefault() { GenTuning.reset() }

    @Test fun the_default_is_the_number_measured_on_the_phone_model() {
        GenTuning.reset()
        assertEquals(1.3, GenTuning.penalty, 0.0001)
        assertEquals(64, GenTuning.lastN)
        val p = GenParams.tuned()
        assertEquals(1.3, p.repeatPenalty!!, 0.0001)
        assertEquals(64, p.repeatLastN)
    }

    @Test fun a_value_picked_in_the_settings_reaches_the_generation() {
        assertTrue(GenTuning.apply(1.15, 32))
        val p = GenParams.tuned()
        assertEquals(1.15, p.repeatPenalty!!, 0.0001)
        assertEquals(32, p.repeatLastN)
        val s = p.sampling()
        assertEquals(1.15f, s.repeatPenalty, 0.0001f)
        assertEquals(32, s.repeatLastN)
    }

    @Test fun a_value_the_loop_cannot_honour_is_refused_and_nothing_changes() {
        GenTuning.reset()
        assertFalse(GenTuning.apply(0.9, 64))
        assertFalse(GenTuning.apply(2.5, 64))
        assertFalse(GenTuning.apply(1.3, -1))
        assertFalse(GenTuning.apply(1.3, 999))
        assertFalse(GenTuning.apply(Double.NaN, 64))
        assertEquals(1.3, GenTuning.penalty, 0.0001)
        assertEquals(64, GenTuning.lastN)
        assertNotNull(GenTuning.valid(0.9, 64))
        assertNotNull(GenTuning.valid(1.3, 999))
        assertNull(GenTuning.valid(1.0, 0))
        assertNull(GenTuning.valid(2.0, 256))
    }

    @Test fun off_is_a_real_setting() {
        assertTrue(GenTuning.apply(1.0, 0))
        val s = GenParams.tuned().sampling()
        assertEquals(1.0f, s.repeatPenalty, 0.0001f)
        assertEquals(0, s.repeatLastN)
    }

    /* ===== سحبة اللف (٢٦ ديسمبر) =====
     * التوليد العادي ما اتغيّرش: ١.٣ على ٦٤ زي ما هو. اللي بيتغيّر هو السحبة التانية لما الرد يلف. */

    @Test fun a_looping_reply_is_retried_with_a_higher_penalty() {
        GenTuning.reset()
        val first = GenParams.tuned()
        assertEquals(1.3, first.repeatPenalty!!, 0.0001)
        /* سحبة اللف: عقوبة المستخدم + ٠.١٥، وعلى ٦٤ توكن على الأقل. */
        assertEquals(1.45, GenTuning.retryPenalty(first.repeatPenalty), 0.0001)
        assertEquals(64, GenTuning.retryLastN(first.repeatLastN))
        /* والتوليد العادي لسه ١.٣ — السحبة التانية مابتعيّرش الإعداد. */
        assertEquals(1.3, GenTuning.penalty, 0.0001)
        assertEquals(1.3, GenParams.tuned().repeatPenalty!!, 0.0001)
    }

    @Test fun when_the_owner_turned_the_penalty_off_the_looping_draw_still_gets_one() {
        assertTrue(GenTuning.apply(1.0, 0))
        assertEquals(1.0, GenParams.tuned().repeatPenalty!!, 0.0001) /* التوليد العادي مقفول زي ما هو */
        assertEquals(1.15, GenTuning.retryPenalty(1.0), 0.0001)     /* لكن رد بيلف بياخد ١.١٥ */
        assertEquals(64, GenTuning.retryLastN(0))
        /* القيمة الغايبة (معامل مش متحدد) بتاخد ١.١٥ كمان. */
        assertEquals(1.15, GenTuning.retryPenalty(null), 0.0001)
        assertEquals(64, GenTuning.retryLastN(null))
    }

    @Test fun the_looping_draw_never_goes_past_the_ceiling_and_keeps_a_wider_window() {
        assertEquals(2.0, GenTuning.retryPenalty(1.95), 0.0001)
        assertEquals(2.0, GenTuning.retryPenalty(2.0), 0.0001)
        assertEquals(128, GenTuning.retryLastN(128))
        assertEquals(256, GenTuning.retryLastN(256))
    }

    @Test fun going_back_to_the_default_is_one_call() {
        assertTrue(GenTuning.apply(1.5, 128))
        GenTuning.reset()
        assertEquals(1.3, GenTuning.penalty, 0.0001)
        assertEquals(64, GenTuning.lastN)
    }
}

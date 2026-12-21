package com.builder.htmlapp.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * القاعدة اللي فتحي طلبها: مفيش مكالمة بتطلع من غير دوسة منه. الاختبار ده بيثبت إن ACTION_CALL
 * مستحيل من غير التلاتة مع بعض: طلب صريح + صلاحية + موافقة البوابة، وأي واحدة ناقصة بترجّع
 * شاشة الاتصال.
 */
public class CallPlanTest {

    @Test public void theDefaultIsAlwaysTheDialer() {
        assertEquals(CallPlan.DIAL, CallPlan.mode(false, false, false));
        assertEquals(CallPlan.DIAL, CallPlan.mode(false, true, true));
    }

    @Test public void askingToCallWithoutThePermissionStillDials() {
        assertEquals(CallPlan.DIAL, CallPlan.mode(true, false, true));
        assertFalse(CallPlan.wantsCall(true, false));
    }

    @Test public void thePermissionWithoutAGateAnswerStillDials() {
        assertEquals(CallPlan.DIAL, CallPlan.mode(true, true, false));
    }

    @Test public void aRealCallNeedsAllThree() {
        assertEquals(CallPlan.CALL, CallPlan.mode(true, true, true));
        assertTrue(CallPlan.wantsCall(true, true));
    }
}

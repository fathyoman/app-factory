package com.builder.htmlapp.engine;

/**
 * شاشة الاتصال ولا مكالمة فعلية؟
 *
 * القاعدة اللي فتحي طلبها: هو اللي يدوس «اتصال» بنفسه. فـACTION_DIAL هو الافتراضي دايمًا،
 * وACTION_CALL مسموح بس لما التلاتة يكونوا مع بعض:
 *
 *   1. هو طلب مكالمة على طول (call_now في الأداة)؛
 *   2. صلاحية الاتصال (CALL_PHONE) ممنوحة للتطبيق؛
 *   3. البوابة سألته ووافق (place_call تصنيف «أوامر» = سؤال كل مرة).
 *
 * أي واحدة ناقصة → شاشة الاتصال. مفيش حالة خامسة، ومفيش طريق تاني للمكالمة.
 * المنطق هنا نقي عشان الاختبار يشتغل على الـJVM: CallPlanTest.
 */
public final class CallPlan {

    public static final String DIAL = "dial";
    public static final String CALL = "call";

    private CallPlan() { }

    /** يستاهل نحاول مكالمة فعلية؟ (اتنين من التلاتة؛ التالت — البوابة — بيتقرر وقت النداء). */
    public static boolean wantsCall(boolean askedToCall, boolean hasCallPermission) {
        return askedToCall && hasCallPermission;
    }

    /** القرار النهائي بعد البوابة. */
    public static String mode(boolean askedToCall, boolean hasCallPermission, boolean gateAllowed) {
        return (askedToCall && hasCallPermission && gateAllowed) ? CALL : DIAL;
    }
}

package com.builder.htmlapp.localbrain

/**
 * اختيار التير بعد فشل ذاكرة — منطق نقي، عشان يتقاس بسلوك مش بفحص نص.
 *
 * كل تير فشل بالذاكرة في الجلسة بيتستبعد، والنزول بيكون لأصغر تير **موجود ومكتمل ومش مستبعد**.
 * لو مفيش خيار أصغر، النتيجة null — مفيش طلوع لتير أكبر، والنداء بيرجّع رفض واضح بدل حلقة.
 */
internal object TierAfterOom {
    /**
     * @param all كل الموديلات اللي ممكن تشتغل، مرتّبة من الأكبر للأصغر: المثبتين **وموديل الكتالوج
     *   المختار** — موديل الكتالوج مش من التلاتة المثبتين، وكان غيابه هنا بيرجّع رفض بيوحي إن كل
     *   التيرات فشلت وهي ما اتجربتش (بيان، ٣١ ديسمبر).
     * @param from التير اللي وقع بالذاكرة.
     */
    fun pick(all: List<String>, excluded: Set<String>, from: String, present: (String) -> Boolean): String? {
        val candidates = all.filter { tier -> !excluded.contains(tier) && present(tier) }
        if (candidates.isEmpty()) return null
        val at = all.indexOf(from)
        /* تير مش في القايمة (موديل كتالوج): نبدأ من أول تير متاح ومكتمل ومش مستبعد. */
        if (at < 0) return candidates.first()
        /* غير كده: النزول لأقرب تير أصغر منه، وممنوع الطلوع لتير أكبر. لو مفيش أصغر متاح ومكتمل
           ومش مستبعد، النتيجة null — والنداء بيرجّع سبب حقيقي. `candidates.first()` هنا كانت
           بتطلّع تير **أكبر** لما التير الصغير هو اللي وقع (بيان، ٣١ ديسمبر). */
        return all.drop(at + 1).firstOrNull { candidates.contains(it) }
    }
}

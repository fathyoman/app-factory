package com.builder.htmlapp.localbrain

/**
 * اختيار التير بعد فشل ذاكرة — منطق نقي، عشان يتقاس بسلوك مش بفحص نص.
 *
 * كل تير فشل بالذاكرة في الجلسة بيتستبعد، والنزول بيكون لأصغر تير **موجود ومكتمل ومش مستبعد**.
 * لو مفيش خيار، النتيجة null — والنداء بيرجّع رفض واضح بدل حلقة إعادة تحميل.
 */
internal object TierAfterOom {
    fun pick(all: List<String>, excluded: Set<String>, from: String, present: (String) -> Boolean): String? {
        val at = all.indexOf(from)
        if (at < 0) return null
        return all.drop(at + 1).firstOrNull { tier -> !excluded.contains(tier) && present(tier) }
    }
}

package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.EngineKind

/**
 * كلام وإشارات زراير الشات الزيادة — من غير أندرويد، عشان التست يقيسه.
 *
 * القاعدة: الزرار لازم يقول الحقيقة اللي بعد الدوسة. «بدون نت» مش شكل، هو نفس المفتاح اللي
 * المسار السحابي بيقراه قبل ما ينادي أي حاجة.
 */
object ChatExtras {

    fun engineLabel(kind: EngineKind): String = when (kind) {
        EngineKind.GGUF -> "الموديل: llama.cpp"
        EngineKind.LITERTLM -> "الموديل: LiteRT-LM"
    }

    fun nextEngine(kind: EngineKind): EngineKind = when (kind) {
        EngineKind.GGUF -> EngineKind.LITERTLM
        EngineKind.LITERTLM -> EngineKind.GGUF
    }

    fun offlineLabel(on: Boolean): String = if (on) "بدون نت ✓" else "بدون نت"

    fun offlineNote(on: Boolean): String =
        if (on) "الوضع بدون نت شغال: الردود من الموبايل والكتب، ومفيش سحابة."
        else "النت رجع شغال: الترتيب زي ما هو."

    /** الخدمة مش مفعّلة: بنقول إيه بالظبط، مش بنقفز لإعدادات من غير إذنه. */
    fun seeNeedsAccessibility(): String = "«شوف معايا» محتاج خدمة إمكانية الوصول تتفتح الأول من إعدادات أندرويد."

    fun seeStarted(): String = "«شوف معايا» شغال — هيسألني عن اللي على الشاشة."

    fun seeStopped(): String = "«شوف معايا» وقف."

    fun seeButton(on: Boolean): String = if (on) "شوف معايا ✓" else "شوف معايا"

    /** أول ما الشل يبقى الافتراضي: مفاتيح المهارات لسه في الصفحة، والطريق الوحيد إنه يفتحها مرة. */
    fun handoffNote(): String =
        "مفاتيح المهارات لسه على الافتراضي. افتح «الواجهة القديمة» مرة واحدة وهتتنقل لوحدها، وبعدها اقفلها."

    /* ---------- المرفق والمذاكرة ---------- */

    fun attachRef(study: Boolean): String = if (study) "مرجع مذاكرة" else "ملف"

    fun attachBubble(name: String, study: Boolean): String =
        "\n\n📎 " + name + (if (study) " (مرجع مذاكرة)" else "")

    fun attachButton(has: Boolean): String = if (has) "إرفاق ✓" else "إرفاق"

    fun studyButton(on: Boolean): String = if (on) "مذاكرة ✓" else "مذاكرة"

    fun attachPickerFailed(): String = "مش قادر أفتح ملفات الجهاز."

    /** الملف اللي مش نص: بنقول اسمه وسببه، مش بنبعت حاجة فاضية للنموذج. */
    fun attachNotText(name: String): String = "الملف «" + name + "» مش نص أقدر أقراه."

    fun attached(name: String, chars: Int, study: Boolean): String =
        "اترفق: " + name + " — " + chars + " حرف." + (if (study) " هيتحفظ كمرجع مذاكرة." else "")

    fun studyNote(on: Boolean): String =
        if (on) "وضع المذاكرة شغال: الملف اللي هترفقه هيفضل مرجع، وأي سؤال هيتقرا منه."
        else "وضع المذاكرة وقف."
}

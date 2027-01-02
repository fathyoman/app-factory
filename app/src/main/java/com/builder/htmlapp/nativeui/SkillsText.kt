package com.builder.htmlapp.nativeui

/**
 * كلام شاشة المهارات — من غير أندرويد.
 *
 * السطر المهم هنا هو [defaultNote]: لو مفاتيحه من الصفحة مااتنقلتش لسه، الشاشة بتقول كده،
 * عشان مايفتكرش إن ده اختياره.
 */
object SkillsText {

    const val ALL = "الكل"
    const val MINE = "مهاراتي"

    fun searchHint(): String = "دوّر باسم المهارة"

    fun countLine(on: Int, total: Int): String = "$on مسموحة من $total مهارة."

    /**
     * بعد ما الشل بقى هو الافتراضي، الصفحة مابتتفتحش لوحدها — فالنقل مابيحصلش غير لما هو يفتحها
     * مرة واحدة. السطر بيقوله ده بالظبط، بدل ما يقول «هتتنقل لوحدها» وهي مش هتتنقل.
     */
    fun defaultNote(): String =
        "دي المفاتيح الافتراضية. افتح «الواجهة القديمة» مرة واحدة من الشل، ومفاتيحك اللي في الصفحة هتتنقل لوحدها."

    fun importedNote(): String = "دي مفاتيحك اللي جاية من الصفحة."

    fun staleTag(): String = "قديمة — مش بتوصل للموديل"

    fun onLabel(): String = "شغالة ✓"

    fun offLabel(): String = "مقفولة"

    fun emptyCatalog(): String = "كتالوج المهارات فاضي — مفيش صف اتقري."

    fun emptyFilter(): String = "مفيش مهارة بالاسم ده."

    fun customHeader(): String = "مهاراتك"

    fun emptyCustom(): String = "لسه ما عملتش مهارة. اكتب اسمها ووصفها تحت."

    fun nameHint(): String = "اسم المهارة"

    fun textHint(): String = "المهارة نفسها: بتعمل إيه خطوة بخطوة"

    fun whenHint(): String = "امتى تتشغّل (مثال: لما أقولك لخّصلي مقال)"

    fun addLabel(): String = "أضف"

    fun deleteLabel(): String = "امسح"

    fun armedLabel(): String = "متأكد؟ دوس تاني"

    fun badName(): String = "اكتب اسم من ١ لـ٤٠ حرف."

    fun badText(): String = "اكتب المهارة نفسها."

    fun badWhen(): String = "اكتب امتى تتشغّل المهارة (سطر واحد)."

    fun added(): String = "اتحفظت المهارة وهي شغالة."

    fun fullCustom(): String = "المهارات الخاصة وصلت ٣٠ — امسح واحدة الأول."
}

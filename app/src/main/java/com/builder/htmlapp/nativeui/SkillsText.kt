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

    fun defaultNote(): String =
        "دي المفاتيح الافتراضية. مفاتيحك اللي في الصفحة بتتنقل لما الشات يتنقل — مفيش حاجة اتغيرت هناك."

    fun importedNote(): String = "دي مفاتيحك اللي جاية من الصفحة."

    fun staleTag(): String = "قديمة — مش بتوصل للموديل"

    fun onLabel(): String = "شغالة ✓"

    fun offLabel(): String = "مقفولة"

    fun emptyCatalog(): String = "كتالوج المهارات فاضي — مفيش صف اتقري."

    fun emptyFilter(): String = "مفيش مهارة بالاسم ده."

    fun customHeader(): String = "مهاراتك"

    fun emptyCustom(): String = "لسه ما عملتش مهارة. اكتب اسمها ووصفها تحت."

    fun nameHint(): String = "اسم المهارة"

    fun textHint(): String = "المهارة: امتى تتشغّل وبتعمل إيه"

    fun addLabel(): String = "أضف"

    fun deleteLabel(): String = "امسح"

    fun armedLabel(): String = "متأكد؟ دوس تاني"

    fun badName(): String = "اكتب اسم من ١ لـ٤٠ حرف."

    fun badText(): String = "اكتب المهارة نفسها."

    fun added(): String = "اتحفظت المهارة وهي شغالة."

    fun fullCustom(): String = "المهارات الخاصة وصلت ٣٠ — امسح واحدة الأول."
}

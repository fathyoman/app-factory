package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.PersonalMemory

/**
 * كلام شاشة الذاكرة — من غير أندرويد، عشان التست يقيسه على الكمبيوتر.
 *
 * القاعدة اللي بتحمي من الكدب: الحقيقة اللي حفظها النموذج لوحده مش زي اللي فا قالها. التانية
 * «مش متأكد» وبتتكتب بالنص، عشان مايتقالش لحد إن حاجة مؤكدة وهي مش كده.
 */
object MemoryText {

    fun kind(k: PersonalMemory.Kind): String = when (k) {
        PersonalMemory.Kind.PREFERENCE -> "تفضيل"
        PersonalMemory.Kind.TASK -> "مهمة"
        PersonalMemory.Kind.LESSON -> "درس"
    }

    /** السطر: النوع، والنص، والعلامة لو مش متأكد. */
    fun line(e: PersonalMemory.Entry): String =
        kind(e.kind) + " · " + e.text + (if (e.confirmed) "" else " " + PersonalMemory.UNCONFIRMED_TAG)

    /** الزر اللي بيلزم على السطر: «أكّد» للحقيقة اللي النموذج حفظها لوحده بس. */
    fun confirmLabel(): String = "أكّد"

    fun deleteLabel(): String = "امسح"

    fun emptyNote(): String = "لسه مفيش حاجة محفوظة. اكتب تحت، أو قول لنوفا «افتكر إن…»."

    /** الذاكرة نفسها متوقفة (مفتاح التشفير مش موجود): ده مش «فاضي»، ده «مقدرتش أقرا». */
    fun offNote(): String = "الذاكرة متوقفة على الجهاز ده: مفيش مفتاح تشفير. مفيش حاجة بتتكتب ولا بتتقري."

    fun addHint(): String = "حاجة تحب نوفا تفتكرها"

    fun addButton(): String = "أضف"

    fun clearLabel(): String = "امسح كل الذاكرة"

    /** عنوان قسم فهرس الاسترجاع: نفس الحقائق اللي الصفحة كانت بتعرضها، للقراية بس. */
    fun recallHeader(): String = "فهرس الاسترجاع (للقراية)"

    fun recallEmpty(): String = "مفيش حقائق في الفهرس."

    fun factLine(k: String, v: String): String = k + ": " + v

    fun clearArmedLabel(): String = "متأكد؟ دوس تاني"

    /** تحت القايمة: العدد، وكام واحد مش متأكد. */
    fun countNote(total: Int, unconfirmed: Int): String {
        if (total == 0) return ""
        val base = "$total حاجة محفوظة"
        return if (unconfirmed > 0) "$base، منهم $unconfirmed مش متأكد" else base
    }

    /** نص الأمر اللي بيتنادى بيه [com.builder.htmlapp.NovaMemory]: نفس أوامر /memory. */
    fun addCommand(kind: PersonalMemory.Kind, text: String): String = when (kind) {
        PersonalMemory.Kind.PREFERENCE -> "add " + text
        PersonalMemory.Kind.TASK -> "task " + text
        PersonalMemory.Kind.LESSON -> "lesson " + text
    }

    fun confirmCommand(id: Int): String = "confirm " + id

    fun deleteCommand(id: Int): String = "delete " + id

    fun clearCommand(): String = "clear yes"
}

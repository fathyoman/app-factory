package com.builder.htmlapp.nativeui

/**
 * سطر الملاحظة في شاشة الحزم: الأعداد، وفوقها آخر حاجة حصلت (بينزّل / النتيجة).
 *
 * العيب اللي كان: `start()` كان بيكتب «بينزّل …» وبعدين بينادي `render()`، و`render()` بيحط سطر
 * الأعداد في نفس الـTextView — فالنص بيتمسح قبل ما يبان. ولما التنزيل يخلص، النتيجة كانت بتتكتب
 * وبعدها `render()` بيمسحها هي كمان، فاللي بيشوفه صاحب الموبايل هو الأعداد بس، ومش عارف الحزمة
 * نزلت ولا لأ.
 *
 * القاعدة هنا: النتيجة هي اللي تبان فوق، والأعداد تحتها. مفيش حالة، مفيش مسح.
 */
object PackNote {

    /** سطر الأعداد. سجل فاضي = سطر فاضي، مش «٠». */
    fun counts(items: Int, installed: Int): String =
        if (items <= 0) "" else "المتاح: " + items + " · المتسطّب: " + installed

    /** اللي بيتكتب في الملاحظة: الحالة (لو فيه)، وتحتها الأعداد (لو فيه). */
    fun text(counts: String, status: String?): String = when {
        status.isNullOrBlank() -> counts
        counts.isBlank() -> status
        else -> status + "\n" + counts
    }
}

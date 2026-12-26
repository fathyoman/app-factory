package com.builder.htmlapp.localbrain

/**
 * القرار الوحيد اللي خدمة التنزيل بتاخده قبل ما تشتغل: نكمّل ولا نستنى؟
 *
 * السبب إنه ملف لوحده: القرار ده هو اللي كان بيضيع. التنزيل كان ثريد جوه الـActivity، فأول ما
 * التليفون يقفل الشاشة أو يقفل التطبيق الثريد بيموت، والـ.part بيفضل ناقص من غير حد يكمّله.
 * الخدمة الأمامية بتفضل عايشة، ودي القاعدة اللي بتقول امتى تبدأ تكمّل تاني.
 *
 * الحالات:
 * - خلص خلاص (part >= expected): مفيش حاجة تتعمل، الملف موجود والفحص هو اللي يقول مقبول ولا لأ.
 * - ناقص والنت موجود: كمّل من [partBytes] (Range)، مش من الصفر.
 * - ناقص والنت مقطوع: استنى — الشبكة هي اللي هتصحّي الخدمة لما ترجع.
 */
object ModelDownloadRule {

    /** هل نبدأ (أو نكمّل) تنزيل دلوقتي؟ */
    fun shouldStart(partBytes: Long, expectedBytes: Long, workerAlive: Boolean, online: Boolean): Boolean {
        if (workerAlive) return false
        if (!online) return false
        if (expectedBytes <= 0L) return false
        return partBytes < expectedBytes
    }

    /** من فين نبدأ: نفس رقم الـ.part، عشان الاستكمال يبقى Range مش من الأول. */
    fun startFrom(partBytes: Long): Long = if (partBytes > 0L) partBytes else 0L
}

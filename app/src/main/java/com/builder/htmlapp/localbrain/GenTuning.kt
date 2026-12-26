package com.builder.htmlapp.localbrain

/**
 * معاملات التكرار اللي المستخدم بيختارها من الإعدادات.
 *
 * السبب: عقوبة التكرار كانت رقم مدفون في [GenParams.tuned] (1.12 على آخر 64 توكن)، فتغييرها كان
 * محتاج بناء APK كامل. سلمى قاست على Qwen3-0.6B — نفس الموديل اللي على تليفون فتحي — إن 1.3 على
 * آخر 64 توكن نزّلت تكرار تتابعات الأربع كلمات من 3.4% لصفر في العينة (قياس تجربة واحدة، مش ضمان).
 * فالرقم ده بقى الافتراضي، والباقي بيتغيّر من الشاشة من غير بناء.
 *
 * الملف ده **نقي** بقصد: مفيش فيه أي حاجة من أندرويد، عشان تست JVM تشيل القاعدة على قيم حقيقية.
 * التخزين (SharedPreferences) في [NovaBrain]، والقراءة وقت التوليد في [GenParams.tuned].
 */
object GenTuning {
    /** الافتراضي المقاس على 0.6B. */
    const val DEFAULT_PENALTY = 1.3

    /** آخر كام توكن بتبص عليهم العقوبة. */
    const val DEFAULT_LAST_N = 64

    /** أوسع مدى مقبول: أقل من 1.0 بيقلب العقوبة لمكافأة، وأكبر من 2.0 بيهدّ الرد. */
    const val MIN_PENALTY = 1.0
    const val MAX_PENALTY = 2.0

    /** 0 = مقفولة. فوق 256 مفيش معنى عملي على نافذة الموبايل. */
    const val MAX_LAST_N = 256

    /* ===== السحبة التانية لما الرد بيلف =====
     * فتحي (٢٣ ديسمبر): «بتلف وتكرر نفس الكلام». التوليد العادي بيشتغل بعقوبة ١.٣ على آخر ٦٤ توكن
     * (الافتراضي المقاس)، وده مش بيتغيّر هنا. اللي بيتغيّر هو **السحبة التانية بس**: لما
     * RepeatGuard يمسك لف، السحبة اللي بعدها بتيجي بعقوبة أعلى وبزرع تاني، عشان تكسر اللف.
     * لو المستخدم قافل العقوبة (١.٠) التوليد العادي بيفضل مقفول زي ما هو — لكن سحبة اللف
     * بتبقى ١.١٥ (طلب فتحي: «لو ١.٠ طبّق ١.١٥»)، لأن رد بيلف مش رد. */

    /** أقل عقوبة لسحبة اللف. */
    const val RETRY_PENALTY = 1.15

    /** الزيادة فوق عقوبة المستخدم في سحبة اللف. */
    const val RETRY_BUMP = 0.15

    /** آخر كام توكن في سحبة اللف: ٦٤ على الأقل. */
    const val RETRY_LAST_N = 64

    /** عقوبة سحبة اللف: ١.١٥ لو مقفولة، وإلا عقوبة المستخدم + ٠.١٥، وبسقف ٢.٠. */
    fun retryPenalty(current: Double?): Double {
        val c = current ?: 0.0
        val base = if (c <= MIN_PENALTY) RETRY_PENALTY else c + RETRY_BUMP
        return if (base > MAX_PENALTY) MAX_PENALTY else base
    }

    /** آخر كام توكن في سحبة اللف: ٦٤ على الأقل، ومش أقل من اختيار المستخدم لو أوسع. */
    fun retryLastN(current: Int?): Int {
        val c = current ?: 0
        return if (c > RETRY_LAST_N) c else RETRY_LAST_N
    }

    @Volatile var penalty: Double = DEFAULT_PENALTY
        private set

    @Volatile var lastN: Int = DEFAULT_LAST_N
        private set

    /** سبب الرفض، أو null لو القيم مقبولة. بيترجع نص عشان الشاشة تقوله زي ما هو. */
    fun valid(p: Double, n: Int): String? = when {
        p.isNaN() || p < MIN_PENALTY || p > MAX_PENALTY ->
            "عقوبة التكرار لازم تكون بين $MIN_PENALTY و $MAX_PENALTY (1.0 بيقفلها). القيمة دي: $p"
        n < 0 || n > MAX_LAST_N ->
            "آخر كام توكن لازم تكون بين 0 و $MAX_LAST_N (0 بيقفلها). القيمة دي: $n"
        else -> null
    }

    /** بيطبّق القيم لو مقبولة. false معناها إنها اترفضت وماحصلش أي تغيير. */
    fun apply(p: Double, n: Int): Boolean {
        if (valid(p, n) != null) return false
        penalty = p
        lastN = n
        return true
    }

    /** بيرجّع الافتراضي المقاس. */
    fun reset() {
        penalty = DEFAULT_PENALTY
        lastN = DEFAULT_LAST_N
    }
}

package com.builder.htmlapp.localbrain

/**
 * «نزّل موديل أصغر» — بالحساب، مش بالكلام.
 *
 * القاعدة (٢٧ ديسمبر، بعد مراجعة سلمى): الاقتراح لازم يكون **رقم من جدول/ملف مقاس**، ومينفعش
 * نرشّح موديل رقمه `null` كأنه «هيشتغل». فالتلات حالات:
 *  - فيه pin مقاس ورامه ≤ المتاحة → **أكبر واحد فيهم** (أحسن موديل بيدخل فعلًا).
 *  - مفيش ولا واحد بيدخل → **أصغر pin مقاس**، والنص يقول صريح إن **حتى ده ممكن ما يدخلش**.
 *  - مفيش ولا pin مقاس خالص → مفيش ترشيح «هيشتغل»؛ نقول إن الأرقام مش مقاسة.
 */
object SmallerModel {

    /** مرشّح واحد: الاسم اللي التطبيق بيعرضه، الحجم، ورامه لو مقاسة. */
    data class Candidate(
        val tier: String,
        val name: String,
        val sizeBytes: Long,
        /** null = الرقم مش مقاس (جدول بلا ملف)، ومينفعش يترشح كـ«هيشتغل». */
        val needRamBytes: Long?
    )

    data class Pick(
        val candidate: Candidate?,
        /** هل الرقم اللي اترشح بيه هو رقم مقاس؟ */
        val measured: Boolean,
        /** هل اللي رشحناه بيدخل الرام المتاحة فعلًا؟ */
        val fits: Boolean
    )

    fun pick(availableRamBytes: Long, candidates: List<Candidate>): Pick {
        val measured = candidates.filter { it.needRamBytes != null }
        if (measured.isEmpty()) return Pick(null, measured = false, fits = false)
        val fits = measured.filter { (it.needRamBytes ?: 0L) <= availableRamBytes }
        if (fits.isNotEmpty()) {
            /* الأكبر اللي بيدخل: أحسن موديل على الرام المتاحة، مش الأصغر. */
            return Pick(fits.maxByOrNull { it.needRamBytes ?: 0L }, measured = true, fits = true)
        }
        /* مفيش ولا واحد بيدخل: أصغر مقاس، ومقولش إنه هيدخل. */
        return Pick(measured.minByOrNull { it.needRamBytes ?: 0L }, measured = true, fits = false)
    }

    /** النص اللي بيتقال للمستخدم. اسم حقيقي وحجم بالميجا، والحقيقة عن اللي بيدخل. */
    fun line(pick: Pick): String {
        val c = pick.candidate
        if (c == null) return "مفيش موديل بأرقام مقاسة أرشّحه — أرقام الموديلات هنا تقديرية"
        val mb = c.sizeBytes / (1024 * 1024)
        return when {
            pick.fits -> "أكبر موديل مقاس بيدخل رامك دلوقت: ${c.name} ($mb ميجا)"
            else -> "مفيش موديل مقاس بيدخل رامك دلوقت — أصغر واحد مقاس هو ${c.name} ($mb ميجا)، " +
                "وممكن حتى ده ما يدخلش"
        }
    }
}

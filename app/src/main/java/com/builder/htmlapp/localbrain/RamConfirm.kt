package com.builder.htmlapp.localbrain

/**
 * تأكيد «نزّل برضه» لما الرام مشغولة — مربوط بالموديل والطلب، ومش بيتورّث.
 *
 * العيب (٢٧ ديسمبر، مراجعة سلمى): فلاج boolean دايم في prefs بيخص موديل وطلب واحد، لكنه بيبقى
 * صالح لأي موديل بعد كده — فأول ما المستخدم يأكد موديل صغير، موديل أكبر يعدّي من غير تأكيد.
 *
 * القواعد هنا:
 *  - التأكيد صالح لـ**نفس** [Request] بالحرف: نفس الموديل، نفس نوع الطلب (بداية/استكمال)، نفس
 *    الحجم المتوقع، ونفس بايتات الجزء. أي اختلاف = تأكيد جديد.
 *  - **بيفضل مربوط بالتنزيل:** التأكيد مش بيتاكل أول ما التنزيل يبدأ، عشان الاستكمال بعد إعادة
 *    تشغيل الخدمة أو بعد رجوع الشبكة يعدّي من غير دوسة تانية. العيب اللي البوابة لقيته (٢٧ ديسمبر):
 *    النظام بيرجّع الخدمة بـintent = null، فالدوسة false، وdecide كانت بترفض قبل ما توصل
 *    لفرع الاستكمال — يعني تنزيل مؤكَّد وصحيح بيتقفل للأبد.
 *  - **الاستكمال** بياخد تأكيده من نفس الطلب الجاري: بيتأكد إن الطلب اللي اتأكد هو الطلب اللي
 *    بيكمّل، مش بيفترضه. وطلب جديد (موديل تاني أو حجم تاني) مش مغطّى بأي تأكيد قديم.
 *  - التخزين خارجي (get/put/remove) عشان المنطق يتقاس من غير Android.
 */
object RamConfirm {

    /** الطلب اللي بيتأكد: الموديل ونوعه وحجمه والجزء النازل منه. */
    data class Request(
        val modelId: String,
        val kind: String,          // "start" | "resume"
        val expectedBytes: Long,
        val partBytes: Long
    ) {
        /** مفتاح واحد بيمثّل الطلب بالحرف. */
        fun key(): String = modelId + "|" + kind + "|" + expectedBytes + "|" + partBytes

        /** نفس الموديل ونفس الحجم = نفس التنزيل؛ النوع والجزء بيتغيروا مع الاستكمال. */
        fun sameDownload(other: Request): Boolean =
            modelId == other.modelId && expectedBytes == other.expectedBytes
    }

    /** المنطق كله هنا: بياخد الطلب واللي مخزّن، وبيرجّع القرار واللي يتخزن بعده. */
    data class Decision(val allowed: Boolean, val store: String?)

    /**
     * [stored] هو آخر طلب اتأكد (فاضي = مفيش)، و[consumed] علامة إن ده الطلب اللي اتأكد وبيبدأ
     * دلوقت (بداية أو استكمال لنفس التنزيل).
     */
    fun decide(request: Request, stored: String, userTap: Boolean): Decision {
        val previous = if (stored.isEmpty()) null else parse(stored)
        /* نفس التنزيل اللي المستخدم أكّده قبل كده (نفس الموديل ونفس الحجم) وبيعمل **استكمال**:
           مش طلب جديد، فبيعدّي من غير دوسة تانية. لازم قبل فحص [userTap]، لأن إعادة التشغيل
           ورجوع الشبكة بيوصلوا هنا بدوسة false — ولو الفحص جه الأول، التنزيل المؤكَّد بيتقفل للأبد. */
        /* ولازم يكون **استكمال**: الطلب الجديد (`start`) بيتسأل دايمًا حتى لو نفس الموديل ونفس
           الحجم — التأكيد بتاع طلب واحد، مش إذن دائم للموديل (سلمى، ٢٧ ديسمبر). */
        if (previous != null && request.kind == "resume" && previous.sameDownload(request)) {
            return Decision(true, request.key())
        }
        /* مفيش تأكيد مطابق: الخدمة لوحدها ما تقدرش تأذن. رجوع شبكة أو retry تلقائي مش دوسة،
           وما بيكتبوش تأكيد ولا بياكلوه. ده اللي البوابة لقت: الخدمة كانت بتعلّم «المستخدم أكّد»
           وهي اللي وقفت نفسها — يعني عدّاد محاولات، مش موافقة. */
        /* دوسة وإيصال مطابق: يبدأ — الطلب الجديد محتاج دوسة، ومش بينفع من غيرها. */
        if (userTap && previous != null && previous.sameDownload(request)) return Decision(true, request.key())
        if (!userTap) return Decision(false, null)
        /* دوسة على طلب مالوش تأكيد مطابق: بنسجّل الطلب ونرجّع للمستخدم بالكلام، والدوسة الجاية
           بتلاقيه مطابق فتبدأ. (التأكيد بيفضل بعد كده عشان الاستكمال.) */
        return Decision(false, remember(request))
    }

    /**
     * الإيصال بعد نهاية التنزيل: **بيتشال عند النجاح بس**. المسح عند البداية كان هيرجّع عيب
     * الاستكمال (إعادة تشغيل الخدمة أو رجوع الشبكة مالاقيش إيصال → تنزيل مؤكَّد بيتقفل)، والفشل
     * بيسيبه عشان الاستكمال اللي بعده يعدّي. راجع (البوابة، ٢٧ ديسمبر).
     */
    fun afterFinish(ok: Boolean, stored: String): String = if (ok) "" else stored

    /** بيسجّل تأكيد لطلب لسه ما بدأش (المرة اللي بتشرح للمستخدم). */
    fun remember(request: Request): String = request.key()

    fun parse(key: String): Request? {
        val parts = key.split("|")
        if (parts.size != 4) return null
        val expected = parts[2].toLongOrNull() ?: return null
        val part = parts[3].toLongOrNull() ?: return null
        return Request(parts[0], parts[1], expected, part)
    }
}

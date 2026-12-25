package com.builder.htmlapp.localbrain

/**
 * تقدير الرام من رأس الـGGUF نفسه، مش من رقم في جدول.
 *
 * ليه: الكتالوج بيقول «رام تقديرية»، وده رقم اتكتب بإيد. الملف اللي بينزل فعلًا فيه كل اللي
 * محتاجينه: عدد الطبقات، عدد رؤوس الانتباه (والمخزّن منها)، طول المتجه، وطول السياق. من دول
 * الرام اللي الموديل هيحجزها بتتحسب، والرقم بيتقال للمستخدم على الملف اللي هو نازّله بالظبط.
 *
 * الفورمولا (llama.cpp بتعملها كده):
 *   أوزان   = حجم الملف (مقروء من القرص)
 *   KV      = طبقات × (رؤوس_kv × طول_المفتاح + رؤوس_kv × طول_القيمة) × توكنات_السياق × ٢ بايت × ٢
 *   هامش    = ٥٪ على الأوزان (محاذاة، محمّل، جداول)
 *   الإجمالي = أوزان + KV + هامش + بفر الإخراج
 *
 * اللي مش هنا: رام الصور (mmproj) بيتحسب لوحده، والمحرك بيرجّع أرقام حقيقية بعد التحميل.
 * الأرقام دي **تقدير من الملف**، مش قياس على الجهاز — وبتتقال كده في الشاشة.
 */
object GgufRam {

    /** الحقول اللي بنقراها من الرأس. أي واحد ناقص = التقدير مايتقالش. */
    data class Meta(
        val arch: String,
        val blocks: Int,
        val heads: Int,
        val headsKv: Int,
        val embedding: Int,
        val keyLength: Int,
        val valueLength: Int,
        val contextTrain: Int,
        val fileBytes: Long
    )

    /** سياق التشغيل اللي بنحسب عليه: نفس اللي المحرك بيفتحه، مش أقصى حاجة في الملف. */
    const val RUN_CONTEXT = 2048

    /** البايت لكل عنصر في KV: f16. المحرك بيفتح f16 افتراضيًا. */
    const val KV_BYTES_PER_ELEMENT = 2

    /** هامش الأوزان: محاذاة + محمّل + جداول. */
    const val WEIGHT_MARGIN = 1.05

    /** مخزن الحساب المؤقت + بفر الإخراج، تقدير صغير ثابت. */
    const val COMPUTE_BUFFER = 192L * 1024L * 1024L

    /** طول المفتاح/القيمة: من الرأس لو موجود، وإلا من التضمين ÷ الرؤوس. */
    fun headDim(meta: Meta): Int {
        if (meta.keyLength > 0) return meta.keyLength
        if (meta.heads > 0 && meta.embedding > 0) return meta.embedding / meta.heads
        return 0
    }

    /** KV cache بالبايت للسياق المطلوب. صفر = معلومات ناقصة، مش صفر استهلاك. */
    fun kvBytes(meta: Meta, contextTokens: Int): Long {
        val dim = headDim(meta)
        val kvHeads = if (meta.headsKv > 0) meta.headsKv else meta.heads
        if (meta.blocks <= 0 || kvHeads <= 0 || dim <= 0 || contextTokens <= 0) return 0L
        /* مفتاح + قيمة، والاتنين بنفس الطول. */
        return meta.blocks.toLong() * kvHeads.toLong() * dim.toLong() * 2L *
            contextTokens.toLong() * KV_BYTES_PER_ELEMENT
    }

    /** أقصى سياق نقدر نحسب عليه: طول تدريب الملف، وبحد أقصى سياق التشغيل. */
    fun contextFor(meta: Meta): Int {
        val train = if (meta.contextTrain > 0) meta.contextTrain else RUN_CONTEXT
        return if (train < RUN_CONTEXT) train else RUN_CONTEXT
    }

    data class Estimate(
        val weightsBytes: Long,
        val kvBytes: Long,
        val totalBytes: Long,
        val contextTokens: Int,
        /** فين الرقم ده من الرام الكلية للجهاز: ينفع / محتاج يفضّي / مش هينفع. */
        val verdict: String
    )

    /**
     * التقدير. بيرجع null لو الرأس ناقص حقل بيغيّر النتيجة (طبقات أو رؤوس أو طول متجه) —
     * التخمين في الحالة دي أسوأ من «مش عارف».
     */
    fun estimate(meta: Meta, freeRamBytes: Long = 0L, totalRamBytes: Long = 0L): Estimate? {
        if (meta.fileBytes <= 0L || meta.blocks <= 0 || headDim(meta) <= 0) return null
        val kvHeads = if (meta.headsKv > 0) meta.headsKv else meta.heads
        if (kvHeads <= 0) return null
        val ctx = contextFor(meta)
        val kv = kvBytes(meta, ctx)
        val weights = (meta.fileBytes * WEIGHT_MARGIN).toLong()
        val total = weights + kv + COMPUTE_BUFFER
        val verdict = when {
            totalRamBytes > 0L && total >= totalRamBytes -> BrainPins.RAM_NEVER
            freeRamBytes > 0L && total > freeRamBytes -> BrainPins.RAM_SHORT
            freeRamBytes > 0L -> BrainPins.RAM_FITS
            else -> ""
        }
        return Estimate(weights, kv, total, ctx, verdict)
    }

    /** سطر واحد للشاشة: الرقم ومصدره، ومن غير ما يدّعي إنه قياس. */
    fun line(e: Estimate?): String {
        if (e == null) return "مش قادر أحسب الرام من رأس الملف — الرقم التقديري في الجدول هو اللي متاح."
        val total = BrainPins.sizeLabel(e.totalBytes)
        val kv = BrainPins.sizeLabel(e.kvBytes)
        return "محتاج حوالي $total رام على الموبايل (منهم $kv ذاكرة سياق ${e.contextTokens} توكن) — " +
            "محسوبة من رأس الملف نفسه، مش من الجدول."
    }
}

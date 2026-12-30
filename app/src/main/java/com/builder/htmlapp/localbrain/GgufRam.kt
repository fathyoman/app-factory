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

    /**
     * Qwen3.5-4B is a hybrid model: 24 of its 32 layers use linear attention and only
     * every fourth layer uses full attention (8 KV-cache layers). Treating all 32 as
     * full-attention overstates its runtime KV cache; if a GGUF header omits the standard
     * KV fields, the old fallback charged the entire 2.74 GB mmap file to free RAM and
     * refused a phone with 2 GB free even though the working set fits.
     *
     * This override is deliberately pinned to the exact catalog model family. It uses
     * the published config dimensions (4 KV heads, head_dim 256, 8 full-attention layers),
     * 2K context, the normal compute buffer, 512 MiB runtime headroom, and a 1 GiB floor.
     * It does NOT claim the 2.74 GB weights disappear: llama.cpp maps them from storage
     * and Android may page them in/out. Generation can be slower under memory pressure.
     */
    fun qwen35MmapRequirement(pin: GgufPin, contextTokens: Int): Long? {
        val isQwen35 = pin.tier == CatalogPin.TIER_PREFIX + "qwen3-5-4b" &&
            pin.repo.equals("unsloth/Qwen3.5-4B-GGUF", ignoreCase = true) &&
            pin.revision == "e87f176479d0855a907a41277aca2f8ee7a09523" &&
            pin.file.equals("Qwen3.5-4B-Q4_K_M.gguf", ignoreCase = true)
        if (!isQwen35) return null
        val ctx = contextTokens.coerceIn(512, RUN_CONTEXT)
        val fullAttentionLayers = 8L
        val kvHeads = 4L
        val headDim = 256L
        val kv = fullAttentionLayers * kvHeads * headDim * 2L * ctx.toLong() * KV_BYTES_PER_ELEMENT
        val hybridStateReserve = 64L * 1024L * 1024L
        return maxOf(
            1L shl 30,
            kv + COMPUTE_BUFFER + MMAP_RUNTIME_HEADROOM + hybridStateReserve
        )
    }

    /**
     * Jais 3 0.9B Q6_K is pinned to the official K2 Horizon GGUF file. The 887 MB weights
     * are mmap-backed, so the hard gate is the runtime working set, not the entire file.
     * Keep a 1.25 GB floor for the 2K phone context, compute buffers and Android headroom.
     */
    fun jais3MmapRequirement(pin: GgufPin, contextTokens: Int): Long? {
        val exact = pin.tier == BrainPins.TIER_JAIS &&
            pin.repo.equals("IFM/Jais-3-0.9B-GGUF", ignoreCase = true) &&
            pin.revision == "00efa11f5eafe697d5b148cc9365b40745f4a68d" &&
            pin.file.equals("Jais-3-0.9B-Q6_K.gguf", ignoreCase = true) &&
            pin.bytes == 887_496_192L &&
            pin.sha256 == "429457c691b8a3c7b1dcdfb611e5c589bfe8786a81c2a1e9af1e1d85c3afee25"
        if (!exact) return null
        val ctx = contextTokens.coerceIn(512, RUN_CONTEXT)
        val contextReserve = 64L * 1024L * 1024L * (ctx.toLong() / 2048L).coerceAtLeast(1L)
        return maxOf(1_250_000_000L, COMPUTE_BUFFER + MMAP_RUNTIME_HEADROOM + contextReserve)
    }

    /** Exact architecture overrides for models whose GGUF metadata omits ordinary KV fields. */
    fun pinnedMmapRequirement(pin: GgufPin, contextTokens: Int): Long? =
        qwen35MmapRequirement(pin, contextTokens) ?: jais3MmapRequirement(pin, contextTokens)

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

    /**
     * Minimum free RAM for a GGUF opened with llama.cpp mmap.
     *
     * The mapped weight file is backed by storage and its clean pages can be reclaimed by Android;
     * requiring the whole file to fit in currently-free RAM contradicts LLAMA_LOAD_MODE_MMAP and
     * rejects models that the tier selector explicitly permits to page from disk. Keep KV, compute
     * buffers and a conservative runtime reserve in the hard gate. If the header is incomplete,
     * return null so callers retain the conservative resident-weight fallback.
     */
    const val MMAP_RUNTIME_HEADROOM = 512L * 1024L * 1024L

    fun mmapRequirement(meta: Meta, contextTokens: Int = RUN_CONTEXT): Long? {
        if (meta.fileBytes <= 0L || meta.blocks <= 0 || headDim(meta) <= 0) return null
        val kvHeads = if (meta.headsKv > 0) meta.headsKv else meta.heads
        if (kvHeads <= 0) return null
        val kv = kvBytes(meta, contextTokens)
        if (kv <= 0L) return null
        return kv + COMPUTE_BUFFER + MMAP_RUNTIME_HEADROOM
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

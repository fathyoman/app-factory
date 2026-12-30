package com.builder.htmlapp.localbrain

/** Same shape as the ASR install states, so the app shows one kind of progress, not two. */
enum class BrainModelState { NOT_CONFIGURED, ABSENT, DOWNLOADING, PARTIAL, READY, FAILED, LEGACY }

/** هوية الملف القديم: معروف بالبصمة، أو مش معروف، أو فشل متحقق. */
enum class LegacyIdentity { NONE, KNOWN, UNKNOWN, FAILED }

data class BrainInstall(
    val state: BrainModelState,
    val expectedBytes: Long = BrainModelPin.BYTES,
    val finalBytes: Long = 0L,
    val partialBytes: Long = 0L,
    val reason: String = "",
    /** The file name this state is about, so one screen can speak for more than one model. */
    val fileName: String = BrainModelPin.FILE,
    /** Bytes of a model file from the previous pin, when one is on disk. 0 = none. */
    val legacyBytes: Long = 0L,
    /** هل الملف القديم اتحقق منه فعلًا (صيغة LITERTLM + بصمة sha256)؟ الاسم والحجم لوحدهم مش دليل. */
    val legacyVerified: Boolean = false,
    /** تلات حالات للقديم: معروف (بصمة موثّقة) / مش معروف (هيدر سليم) / فشل متحقق. */
    val legacyIdentity: LegacyIdentity = LegacyIdentity.NONE
) {
    val haveBytes: Long get() = maxOf(finalBytes, partialBytes)

    val percent: Int
        get() = if (expectedBytes <= 0L) 0 else ((haveBytes * 100) / expectedBytes).toInt().coerceIn(0, 100)

    val ready: Boolean get() = state == BrainModelState.READY

    val canResume: Boolean
        get() = state != BrainModelState.READY && partialBytes > BrainInstaller.MIN_RESUME_BYTES

    /** Old model on disk, in whole megabytes — 0 when there is none. */
    val legacyMb: Long get() = if (state == BrainModelState.LEGACY) legacyBytes / (1024 * 1024) else 0L

    /** What the screen says. Plain words, no codes. */
    val label: String
        get() = when (state) {
            BrainModelState.NOT_CONFIGURED -> "مش متظبط: مفيش ملف موديل ولا مسار"
            BrainModelState.ABSENT -> "الموديل مش منزّل: دوس زرار تنزيل LiteRT-LM"
            BrainModelState.DOWNLOADING -> "بينزل… $percent٪"
            BrainModelState.PARTIAL -> "نازل جزء ($percent٪) وينفع نكمل"
            BrainModelState.READY -> "جاهز"
            /* مش «الملف مش موجود»: عنده موديل حقيقي، بس مش الموديل المثبّت. الرد لازم يقول
               اللي عنده واللي محتاجه، مش يطلب ٢.٣٩ جيجا كأن مفيش حاجة. */
            /* تلات حالات مش اتنين (سلمى): معروف / مش معروف / فشل متحقق. الهيدر لوحده مش دليل على
               إن الملف سليم بالكامل، و«مش معروف» مش «تالف». وفي التلاتة الملف بيفضل. */
            BrainModelState.LEGACY -> when (legacyIdentity) {
                LegacyIdentity.KNOWN ->
                    "عندك الموديل القديم ($legacyMb ميجا) — معروف: بصمته مطابقة للبصمة الموثّقة " +
                        "(فحص كامل للملف، أقوى من فحص الصيغة). " +
                        "ده مش ضمان إنه بيشتغل على النسخة دي. مش بيتمسح، " +
                        "والجديد محتاج ${expectedBytes / (1024 * 1024)} ميجا"
                LegacyIdentity.UNKNOWN ->
                    "عندك ملف موديل قديم ($legacyMb ميجا) — هيدره سليم، لكن بصمته غير متحققة من القائمة " +
                        "الموثّقة، فمش معروف مش تالف. مش بيتمسح، " +
                        "والجديد محتاج ${expectedBytes / (1024 * 1024)} ميجا"
                else -> "ملف موديل قديم ($legacyMb ميجا) فشل فحصه — مش بيتمسح، ومفيش تنزيل تلقائي"
            }
            BrainModelState.FAILED -> if (reason.isBlank()) "فشل" else "فشل: $reason"
        }
}

object BrainInstaller {
    /** Below this a partial file is more likely a truncated copy than a real start. */
    const val MIN_RESUME_BYTES = 64L * 1024

    /**
     * [check] is the verdict from ModelFileCheck on the finished file, or null when there is no
     * finished file. Nothing here trusts that a file exists: it trusts the check.
     */
    fun inspect(
        configured: Boolean,
        finalBytes: Long,
        partialBytes: Long,
        check: ModelFileCheck.Result?,
        downloading: Boolean,
        lastError: String = "",
        expectedBytes: Long = BrainModelPin.BYTES,
        fileName: String = BrainModelPin.FILE,
        /* موديل من البصمة القديمة موجود على القرص وصالح: مش فشل ومش «مش موجود».
           العيب (٢٧ ديسمبر): isLegacy كان مستدعى من التست بس، فصاحب الموديل القديم كان بيتقال
           له «الملف مش موجود» ويتطلب منه ٢.٣٩ جيجا تاني والـ٩٧٧ ميجا بتاعته قاعدة. */
        legacyBytes: Long = 0L,
        legacyVerified: Boolean = false,
        legacyIdentity: LegacyIdentity = LegacyIdentity.NONE
    ): BrainInstall {
        val sizeOk = finalBytes == expectedBytes
        val state = when {
            !configured -> BrainModelState.NOT_CONFIGURED
            check?.ok == true && sizeOk -> BrainModelState.READY
            downloading -> BrainModelState.DOWNLOADING
            /* التحميل الجاري والجزء النازل أولًا: لو نزّل جزء من الجديد، الشاشة تقول تقدّمه
               مش «عندك القديم». */
            partialBytes > 0L -> BrainModelState.PARTIAL
            /* خطأ حقيقي في تنزيل الجديد بيبان قبل «عندك القديم» — الرسالة اللي فيها سبب أوضح. */
            lastError.isNotBlank() -> BrainModelState.FAILED
            legacyBytes > 0L && legacyIdentity != LegacyIdentity.NONE -> BrainModelState.LEGACY
            finalBytes > 0L && (check?.ok != true || !sizeOk) -> BrainModelState.FAILED
            else -> BrainModelState.ABSENT
        }
        val reason = when {
            state == BrainModelState.FAILED && lastError.isNotBlank() -> lastError
            state == BrainModelState.FAILED && check?.ok != true -> check?.reason ?: "الملف مش سليم"
            state == BrainModelState.FAILED -> "حجم الملف مش زي المتوقع ($finalBytes بدل $expectedBytes)"
            else -> ""
        }
        return BrainInstall(state, expectedBytes, finalBytes, partialBytes, reason, fileName,
            legacyBytes, legacyVerified, legacyIdentity)
    }
}


/** An old offline refusal is not a current model failure after the owner turns networking back on. */
object BrainInstallError {
    fun current(lastError: String, offline: Boolean, offlineRefusal: String): String =
        if (!offline && lastError == offlineRefusal) "" else lastError
}

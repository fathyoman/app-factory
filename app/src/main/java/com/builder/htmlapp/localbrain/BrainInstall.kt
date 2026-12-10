package com.builder.htmlapp.localbrain

/** Same shape as the ASR install states, so the app shows one kind of progress, not two. */
enum class BrainModelState { NOT_CONFIGURED, ABSENT, DOWNLOADING, PARTIAL, READY, FAILED }

data class BrainInstall(
    val state: BrainModelState,
    val expectedBytes: Long = BrainModelPin.BYTES,
    val finalBytes: Long = 0L,
    val partialBytes: Long = 0L,
    val reason: String = "",
    /** The file name this state is about, so one screen can speak for more than one model. */
    val fileName: String = BrainModelPin.FILE
) {
    val haveBytes: Long get() = maxOf(finalBytes, partialBytes)

    val percent: Int
        get() = if (expectedBytes <= 0L) 0 else ((haveBytes * 100) / expectedBytes).toInt().coerceIn(0, 100)

    val ready: Boolean get() = state == BrainModelState.READY

    val canResume: Boolean
        get() = state != BrainModelState.READY && partialBytes > BrainInstaller.MIN_RESUME_BYTES

    /** What the screen says. Plain words, no codes. */
    val label: String
        get() = when (state) {
            BrainModelState.NOT_CONFIGURED -> "مش متظبط: مفيش ملف موديل ولا مسار"
            BrainModelState.ABSENT -> "الملف مش موجود: محتاج تستورد $fileName"
            BrainModelState.DOWNLOADING -> "بينزل… $percent٪"
            BrainModelState.PARTIAL -> "نازل جزء ($percent٪) وينفع نكمل"
            BrainModelState.READY -> "جاهز"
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
        fileName: String = BrainModelPin.FILE
    ): BrainInstall {
        val sizeOk = finalBytes == expectedBytes
        val state = when {
            !configured -> BrainModelState.NOT_CONFIGURED
            check?.ok == true && sizeOk -> BrainModelState.READY
            downloading -> BrainModelState.DOWNLOADING
            lastError.isNotBlank() -> BrainModelState.FAILED
            partialBytes > 0L -> BrainModelState.PARTIAL
            finalBytes > 0L && (check?.ok != true || !sizeOk) -> BrainModelState.FAILED
            else -> BrainModelState.ABSENT
        }
        val reason = when {
            state == BrainModelState.FAILED && lastError.isNotBlank() -> lastError
            state == BrainModelState.FAILED && check?.ok != true -> check?.reason ?: "الملف مش سليم"
            state == BrainModelState.FAILED -> "حجم الملف مش زي المتوقع ($finalBytes بدل $expectedBytes)"
            else -> ""
        }
        return BrainInstall(state, expectedBytes, finalBytes, partialBytes, reason, fileName)
    }
}

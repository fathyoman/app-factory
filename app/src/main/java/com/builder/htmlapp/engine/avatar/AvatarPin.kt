package com.builder.htmlapp.engine.avatar

/**
 * The one avatar model Nova ships with: a CC0 VRM from the vrm-samples set, pinned by size and
 * hash the way the speech model is. It is not in the APK (17.25 MiB against a 92 MB app), so it
 * downloads once, on the owner's tap, and is never fetched again once it verifies.
 */
object AvatarPin {
    const val FILE = "nova-avatar.vrm"

    /** Vivi, the default character the app already offered. Served by GitHub's raw host. */
    const val URL = "https://raw.githubusercontent.com/madjin/vrm-samples/master/vroid/beta/Vivi.vrm"

    const val BYTES = 18_089_136L

    const val SHA256 = "eaf902e041a7a810f1423599ae75682f61184ab6ef0206da9a8ed9caa8ec3a9d"

    /** Where a redirect from the raw host is allowed to land. */
    val HOSTS = listOf("raw.githubusercontent.com", "objects.githubusercontent.com")

    /** Human size for the button: 17.25 MiB reads as "17 ميجا". */
    val MIB: Int get() = (BYTES / 1048576L).toInt()
}

/** What the phone holds right now. [haveBytes] is the best of the final file and the partial one. */
data class AvatarInstall(
    val state: String,
    val haveBytes: Long,
    val totalBytes: Long,
    val ready: Boolean,
    val reason: String
) {
    val percent: Int
        get() = if (totalBytes <= 0L) 0 else ((haveBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
}

/** The state machine, kept pure so it can be tested without a phone. */
object AvatarState {
    const val ABSENT = "ABSENT"
    const val PARTIAL = "PARTIAL"
    const val DOWNLOADING = "DOWNLOADING"
    const val READY = "READY"
    const val FAILED = "FAILED"

    /** A partial smaller than this is a truncated response, not a download worth resuming. */
    const val MIN_RESUME = 256L * 1024L

    fun of(finalBytes: Long, partBytes: Long, downloading: Boolean, lastError: String = ""): AvatarInstall {
        val total = AvatarPin.BYTES
        val have = maxOf(finalBytes.coerceIn(0L, total), partBytes.coerceIn(0L, total))
        val state = when {
            finalBytes == total -> READY
            downloading -> DOWNLOADING
            partBytes >= MIN_RESUME -> PARTIAL
            lastError.isNotBlank() -> FAILED
            else -> ABSENT
        }
        return AvatarInstall(state, have, total, state == READY, reasonOf(state, lastError))
    }

    fun reasonOf(state: String, lastError: String = ""): String = when (state) {
        READY -> ""
        DOWNLOADING -> "الأفاتار بينزل دلوقتي."
        PARTIAL -> "نزل جزء من الأفاتار؛ هنكمل من مكانه."
        FAILED -> if (lastError.isBlank()) "تنزيل الأفاتار فشل. جرب تاني." else lastError
        else -> "الأفاتار مش منزّل. محتاج " + AvatarPin.MIB + " ميجا مرة واحدة."
    }
}

/** Chunk arithmetic for handing the file to the page, kept pure so it can be tested. */
object AvatarChunks {
    fun len(offset: Long, requested: Int, size: Long, chunk: Int): Int {
        if (offset < 0L || requested <= 0 || chunk <= 0 || offset >= size) return 0
        return minOf(requested.toLong(), size - offset, chunk.toLong()).toInt()
    }

    fun count(size: Long, chunk: Int): Int {
        if (size <= 0L || chunk <= 0) return 0
        return ((size + chunk - 1) / chunk).toInt()
    }
}

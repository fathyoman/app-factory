package com.builder.htmlapp.engine.asr

/** State of the speech model on the phone. Fa chose "downloads on first use". */
enum class AsrState { NOT_CONFIGURED, ABSENT, DOWNLOADING, PARTIAL, READY, FAILED }

data class FileState(
    val name: String,
    val expectedBytes: Long,
    val finalBytes: Long,
    val partialBytes: Long,
    val verified: Boolean
)

/**
 * The install as a whole: five files, each with its own bytes and its own resume point.
 * The model is ready only when every file is verified against its own pin.
 */
data class AsrInstall(
    val state: AsrState,
    val files: List<FileState> = emptyList(),
    val reason: String = ""
) {
    val expectedBytes: Long get() = files.sumOf { it.expectedBytes }

    val haveBytes: Long get() = files.sumOf { maxOf(it.finalBytes, it.partialBytes) }

    val percent: Int
        get() {
            val total = expectedBytes
            return if (total <= 0L) 0 else ((haveBytes * 100) / total).toInt().coerceIn(0, 100)
        }

    val ready: Boolean get() = state == AsrState.READY

    /** The file the downloader should fetch next, in pin order. */
    val nextFile: FileState? get() = files.firstOrNull { !it.verified }

    val canResume: Boolean get() = state == AsrState.PARTIAL || state == AsrState.DOWNLOADING || (nextFile?.partialBytes ?: 0L) > 0L
}

object AsrInstaller {
    /** Below this a partial file is more likely a truncated redirect body than a download. */
    const val MIN_RESUME_BYTES = 64L * 1024L

    /**
     * [disk] is name -> (final bytes, partial bytes) found on the phone, [verified] the names whose
     * bytes already match their pin. Nothing here trusts "the file exists".
     */
    fun inspect(
        configured: Boolean,
        pins: List<AsrFile>,
        disk: Map<String, Pair<Long, Long>>,
        verified: Set<String>,
        downloading: Boolean,
        lastError: String = ""
    ): AsrInstall {
        val states = pins.map { pin ->
            val (final, partial) = disk[pin.name] ?: (0L to 0L)
            FileState(pin.name, pin.bytes, final, partial, pin.name in verified)
        }
        if (!configured || pins.isEmpty()) {
            return AsrInstall(AsrState.NOT_CONFIGURED, states, "no pinned files")
        }
        if (downloading) return AsrInstall(AsrState.DOWNLOADING, states)
        if (states.all { it.verified }) return AsrInstall(AsrState.READY, states)
        if (lastError.isNotEmpty()) return AsrInstall(AsrState.FAILED, states, lastError)
        if (states.any { it.finalBytes > 0L && !it.verified }) {
            return AsrInstall(AsrState.FAILED, states, "size or hash mismatch")
        }
        if (states.any { it.partialBytes > 0L }) return AsrInstall(AsrState.PARTIAL, states)
        return AsrInstall(AsrState.ABSENT, states)
    }

    /** Bytes to ask the server for, or 0 when starting this file from the top. */
    fun resumeFrom(partialBytes: Long, expectedBytes: Long): Long =
        if (partialBytes >= MIN_RESUME_BYTES && (expectedBytes <= 0L || partialBytes < expectedBytes)) partialBytes else 0L

    /**
     * The line the bubble shows while the model is not usable yet.
     *
     * [audioLeaves] is whether this path really sends the recording anyway. The share sheet does:
     * it still records and sends a voice note, so the line says so. Dictation does not: without a
     * transcript there is nothing sent, so the line must not claim otherwise. One sentence for both
     * paths told the user his voice was leaving when it was not, while the page said the opposite.
     */
    fun logLine(install: AsrInstall, audioLeaves: Boolean = false): String {
        val tail = if (audioLeaves) "؛ الصوت بيتبعت زي ما هو." else "؛ ومفيش صوت بيتبعت."
        return when (install.state) {
            AsrState.READY -> ""
            AsrState.NOT_CONFIGURED -> "التفريغ الصوتي مش متظبط" + tail
            AsrState.ABSENT -> "موديل التفريغ بينزل أول مرة؛ لحد ما يخلص" + tail
            AsrState.PARTIAL -> "نزّل " + install.percent + "٪ من الموديل، وبيكمّل" + tail
            AsrState.DOWNLOADING -> "موديل التفريغ بينزل " + install.percent + "٪" + tail
            AsrState.FAILED -> "تنزيل موديل التفريغ فشل" +
                (if (install.reason.isBlank()) "" else " (" + install.reason + ")") + tail
        }
    }
}

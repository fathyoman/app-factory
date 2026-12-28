
package com.builder.htmlapp.engine

import java.io.File
import java.io.InputStream

/** Where the default local model comes from. Pinned revision, size and sha256 (see docs/engineers/scout.md). */
object LlamaSource {
    /* Keep the fallback URL aligned with the actual pinned Qwen3 brain, not the retired Qwen2.5 repo. */
    val REPO: String = com.builder.htmlapp.localbrain.BrainPins.SMALL.repo
    val REVISION: String = com.builder.htmlapp.localbrain.BrainPins.SMALL.revision
    const val HOST = "huggingface.co"
    val URL: String = com.builder.htmlapp.localbrain.BrainPins.SMALL.url()
}

/**
 * Downloads the model into app-private storage. Rules, all in code:
 *  - Only after the owner taps (confirmed = true). Nothing downloads on its own.
 *  - Only from the pinned https host. Needs free space for the file plus 20%.
 *  - Writes to a .part file. The final file appears only when size and sha256 both match the pins;
 *    on any mismatch the partial file is deleted and the model is never loaded.
 *  - [open] and [freeBytes] are injected, so tests need no network.
 */
object ModelDownloader {
    /** The server answered 200 for a range request: it is sending the whole file, so start over. */
    class RangeIgnored : java.io.IOException("range ignored")

    sealed class Result {
        object Done : Result()
        data class Refused(val reason: String) : Result()
        data class Failed(val reason: String) : Result()
    }

    fun download(
        confirmed: Boolean,
        dest: File,
        open: (String) -> InputStream,
        freeBytes: () -> Long,
        url: String = LlamaSource.URL,
        size: Long = LlamaModel.SIZE_BYTES,
        sha256: String = LlamaModel.SHA256,
        onProgress: (Long) -> Unit = {},
        cancelled: () -> Boolean = { false },
        resumeFrom: Long = 0L,
        openAt: ((String, Long) -> InputStream)? = null,
        maxRetries: Int = 6,
        backoffMs: (Int) -> Long = { attempt -> (400L * attempt).coerceAtMost(3_000L) },
        verify: (File) -> Boolean = { LlamaModel.verify(it, size, sha256) },
        /* The write itself, injected for the same reason as the opener: a write that dies halfway
           (no space left) has to be producible in a test without filling a disk. */
        out: (File, Boolean) -> java.io.OutputStream = { f, append -> java.io.FileOutputStream(f, append) },
        /* Free space demanded before the first byte. The caller owns this because it owns the file:
           the downloader writes one .part, verifies it, then renames, so the peak is one copy plus a
           margin - not the old size + 20 percent. */
        needDiskBytes: Long = size + size / 5,
        /* المضيف المسموح. الافتراضي هو مضيف الموديل، فالسلوك القديم زي ما هو بالحرف.
           الحزم بتمرر مضيفها المثبّت في تعريفها (PackSpec.host): القاعدة واحدة — التنزيل
           مابيبدأش من غير مضيف مثبّت في الكود — والمضيف بس هو اللي بيتغيّر. */
        allowedHost: String = LlamaSource.HOST,
    ): Result {
        /* One writer per target, or none. A second tap is told so instead of fighting the first. */
        val held = DownloadLock.acquire(dest)
            ?: return Result.Refused("فيه تنزيل شغال بالفعل. استنى لما يخلص.")
        return try {
            downloadLocked(confirmed, dest, open, freeBytes, url, size, sha256, onProgress,
                cancelled, resumeFrom, openAt, maxRetries, backoffMs, verify, out, needDiskBytes, allowedHost)
        } finally {
            held.close()
        }
    }

    private fun downloadLocked(
        confirmed: Boolean,
        dest: File,
        open: (String) -> InputStream,
        freeBytes: () -> Long,
        url: String,
        size: Long,
        sha256: String,
        onProgress: (Long) -> Unit,
        cancelled: () -> Boolean,
        resumeFrom: Long,
        openAt: ((String, Long) -> InputStream)?,
        maxRetries: Int,
        backoffMs: (Int) -> Long,
        verify: (File) -> Boolean,
        out: (File, Boolean) -> java.io.OutputStream,
        needDiskBytes: Long,
        allowedHost: String,
    ): Result {
        if (!confirmed) return Result.Refused("محتاج موافقتك بالضغط على تنزيل")
        if (!url.startsWith("https://" + allowedHost + "/")) return Result.Refused("المصدر مش مسموح")
        try {
            if (verify(dest)) return Result.Done
        } catch (e: Exception) {
            return Result.Failed("فشل فحص الجهاز قبل التنزيل")
        }
        val part = File(dest.absolutePath + ".part")
        /* A part that is already the pinned size is not a resume point: it is either the answer or
           garbage. Resuming at its end asked the server for bytes that are not there, the check then
           failed, the part stayed, and every later tap repeated the same failure for ever. Decided
           here, before the free-space probe: promoting it needs no space and no network. */
        if (part.isFile && part.length() == size) {
            val whole = try { verify(part) } catch (e: Exception) { false }
            if (whole) return install(part, dest)
            part.delete()
            return Result.Failed(
                "الملف اللي نزل قبل كده طلعت بصمته غلط، فاتمسح. محتاج يبدأ من الأول، فدوس تنزيل تاني. " +
                    "الموديل الشغال زي ما هو، ومفيش حاجة اتنزّلت تاني من غير ما تدوس."
            )
        }
        try {
            if (freeBytes() < needDiskBytes) return Result.Refused("مساحة التخزين مش كفاية")
        } catch (e: Exception) {
            return Result.Failed("فشل فحص الجهاز قبل التنزيل")
        }
        var total = if (resumeFrom > 0L && part.isFile && part.length() == resumeFrom) resumeFrom else 0L
        // A part past the pinned size is not a resume point, it is garbage: truncate it and start over
        // instead of asking the server for bytes that are not there.
        if (total >= size) {
            part.delete()
            total = 0L
        }
        var attempt = 0
        /* Where the last attempt died. "The download stopped" is not actionable; "it died reading the
           body" and "it died opening the connection" are two different problems. */
        var phase = PHASE_OPEN
        try {
            dest.absoluteFile.parentFile?.mkdirs()
            while (true) {
                // Already whole on disk: nothing left to ask for. Asking for a range that starts at the
                // end of the file is answered 416, and the old code did that seven times per tap.
                if (total >= size) break
                try {
                    phase = PHASE_OPEN
                    val stream = if (total > 0L && openAt != null) openAt.invoke(url, total) else open(url)
                    stream.use { input ->
                        phase = PHASE_READ
                        out.invoke(part, total > 0L).use { sink ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                if (cancelled()) { part.delete(); return Result.Failed("اتلغى") }
                                val n = input.read(buf)
                                if (n < 0) break
                                /* Written first, counted after: a write that dies halfway used to leave
                                   the counter ahead of the file, and the retry then appended at the end
                                   of a shorter file, asking the server for a later offset. The bytes in
                                   the middle were lost and every later tap resumed from a hole. */
                                sink.write(buf, 0, n)
                                total += n
                                if (total > size) { part.delete(); return Result.Failed("الملف أكبر من المتوقع") }
                                onProgress(total)
                            }
                        }
                    }
                    break
                } catch (e: RangeIgnored) {
                    // السيرفر رجّع الملف كله من الأول بدل الجزء: بنمسح الجزء ونبدأ نضيف من الصفر.
                    part.delete()
                    total = 0L
                    attempt++
                    if (openAt == null || attempt > maxRetries) return Result.Failed("السيرفر مش بيدعم استكمال التنزيل")
                } catch (e: Exception) {
                    if (cancelled()) { part.delete(); return Result.Failed("اتلغى") }
                    /* The bytes on the disk are the only resume point. A write that died halfway
                       leaves fewer bytes than the counter counted, and asking the server for a later
                       offset would append past the gap and lose the middle of the file. */
                    total = if (part.isFile) part.length() else 0L
                    if (openAt == null) {
                        part.delete()
                        return Result.Failed(
                            "التنزيل وقف عند " + total + " بايت، وآخر محاولة وقعت في " + phase + ": " + describe(e)
                        )
                    }
                    attempt++
                    if (attempt > maxRetries) {
                        // الجزء اللي نزل بيتساب على الديسك، فأول ما يدوس تاني بيكمّل منه.
                        return Result.Failed(
                            "التنزيل وقف عند " + total + " بايت بعد " + attempt + " محاولات، " +
                                "وآخر محاولة وقعت في " + phase + ": " + describe(e)
                        )
                    }
                    try { Thread.sleep(backoffMs(attempt)) } catch (_: InterruptedException) {}
                }
            }
            // Checked while it is still the part file, so a file that fails never replaces the good one
            // that is already installed. The checkers look at the bytes and the pin, never the name.
            if (!verify(part)) {
                /* Two different failures, two different answers. A file that reached the pinned size
                   and still fails the check is garbage: keeping it is what made every later tap fail
                   the same way. A short file is a dropped connection, and its bytes are the expensive
                   part, so it stays and the next tap resumes from it. */
                val got = part.length()
                if (got >= size) {
                    part.delete()
                    return Result.Failed(
                        "التحقق فشل (حجم أو sha256). الملف اتمسح، ومحتاج يبدأ من الأول. الموديل الشغال زي ما هو."
                    )
                }
                return Result.Failed(
                    "التنزيل وقف عند " + got + " من " + size + " بايت. الجزء اللي نزل اتحفظ، ودوس تاني يكمّل."
                )
            }
            return install(part, dest)
        } catch (e: Exception) {
            part.delete()
            return Result.Failed(describe(e))
        }
    }

    /**
     * Puts a verified part in place. The working model is only replaced once the new file is actually
     * there, and a move that cannot land leaves both the old model and the new bytes where they were,
     * so the next tap can try the move again without spending a byte of network.
     */
    private fun install(part: File, dest: File): Result {
        val old = File(dest.absolutePath + ".old")
        val hadOld = dest.isFile
        if (hadOld) {
            old.delete()
            if (!dest.renameTo(old)) {
                return Result.Failed("مقدرتش أزح الملف القديم، والملف الجديد محفوظ زي ما هو.")
            }
        }
        if (!part.renameTo(dest)) {
            if (hadOld) old.renameTo(dest)
            return Result.Failed("مقدرتش أحط الملف الجديد مكانه. القديم رجع زي ما كان، والجديد محفوظ زي ما هو.")
        }
        if (hadOld) old.delete()
        return Result.Done
    }

    /**
     * The failure as the screen will show it. "IOException" alone names nothing, which is exactly how a
     * download can die six times without anyone learning why.
     *
     * The class name is the full one, because the platform's socket layer throws several different
     * IOExceptions and only the package says which. When the exception arrived with no message at all,
     * the line says so instead of leaving a bare class name; the first cause, when there is one, is
     * carried too, because the wrapping exception is often the least informative half.
     */
    fun describe(e: Throwable): String {
        val head = one(e)
        val cause = e.cause
        return if (cause == null || cause === e) head else head + " (السبب: " + one(cause) + ")"
    }

    private fun one(e: Throwable): String {
        val msg = e.message?.trim().orEmpty()
        // An HTTP status is the one thing the server actually told us, so it is said in plain Arabic
        // with the code kept beside it. Everything else keeps its class and message.
        val http = Regex("HTTP (\\d{3})").find(msg)
        if (http != null) {
            val code = http.groupValues[1].toInt()
            val why = when (code) {
                401, 403 -> "السيرفر رفض الصلاحية"
                404 -> "الملف مش موجود على السيرفر"
                416 -> "السيرفر رفض استكمال التنزيل"
                in 400..499 -> "السيرفر رفض الطلب"
                in 500..599 -> "السيرفر وقع"
                else -> "رد السيرفر"
            }
            return why + " (HTTP " + code + ")"
        }
        val cls = e.javaClass.name
        return if (msg.isEmpty()) cls + " " + NO_MESSAGE else cls + ": " + msg
    }

    private const val PHASE_OPEN = "الفتح"
    private const val PHASE_READ = "القراءة"
    private const val NO_MESSAGE = "من غير رسالة"

    /** True only when the model file passes the pinned size and hash. Use before loading. */
    fun readyToLoad(dest: File): Boolean = LlamaModel.verify(dest)
}

/**
 * Local model first, then the existing local backend (Ollama). A failure or blank answer from llama
 * moves on to the fallback. It never sends anything to Gemini: only ModelRouter's own routing does that.
 */
class LlamaFirstClient(private val llama: ModelClient, private val fallback: ModelClient) : ModelClient {
    override fun decide(system: String, user: String): String {
        val r = try { llama.decide(system, user) } catch (e: Exception) { null }
        return if (r.isNullOrBlank()) fallback.decide(system, user) else r
    }
}


package com.builder.htmlapp.engine

import java.io.File
import java.io.InputStream

/** Where the default local model comes from. Pinned revision, size and sha256 (see docs/engineers/scout.md). */
object LlamaSource {
    const val REPO = "Qwen/Qwen2.5-1.5B-Instruct-GGUF"
    const val REVISION = "91cad51170dc346986eccefdc2dd33a9da36ead9"
    const val HOST = "huggingface.co"
    val URL: String = "https://$HOST/$REPO/resolve/$REVISION/${LlamaModel.FILE_NAME}"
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
        /** Bytes already in the .part file to keep: the opener must honour it (Range request). */
        resumeFrom: Long = 0L,
        /**
         * The opener again, but asking for a byte offset. Given, a dropped connection, a stalled read or
         * a server that closes early is a retry that continues from what is already on disk, not a
         * failure the owner has to tap through. Absent, the download is one attempt as before, because
         * retrying from zero would only repeat the same failure.
         */
        openAt: ((String, Long) -> InputStream)? = null,
        maxRetries: Int = 6,
        backoffMs: (Int) -> Long = { attempt -> (400L * attempt).coerceAtMost(3_000L) },
        /** Override the pin check, e.g. a git sha1 for small non-LFS files. */
        verify: (File) -> Boolean = { LlamaModel.verify(it, size, sha256) },
    ): Result {
        if (!confirmed) return Result.Refused("محتاج موافقتك بالضغط على تنزيل")
        if (!url.startsWith("https://" + LlamaSource.HOST + "/")) return Result.Refused("المصدر مش مسموح")
        try {
            if (freeBytes() < size + size / 5) return Result.Refused("مساحة التخزين مش كفاية")
            if (verify(dest)) return Result.Done
        } catch (e: Exception) {
            return Result.Failed("فشل فحص الجهاز قبل التنزيل")
        }
        val part = File(dest.absolutePath + ".part")
        var total = if (resumeFrom > 0L && part.isFile && part.length() == resumeFrom) resumeFrom else 0L
        // A part past the pinned size is not a resume point, it is garbage: truncate it and start over
        // instead of asking the server for bytes that are not there.
        if (total > size) {
            part.delete()
            total = 0L
        }
        var attempt = 0
        try {
            dest.absoluteFile.parentFile?.mkdirs()
            while (true) {
                // Already whole on disk: nothing left to ask for. Asking for a range that starts at the
                // end of the file is answered 416, and the old code did that seven times per tap.
                if (total >= size) break
                try {
                    val stream = if (total > 0L && openAt != null) openAt.invoke(url, total) else open(url)
                    stream.use { input ->
                        java.io.FileOutputStream(part, total > 0L).use { out ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                if (cancelled()) { part.delete(); return Result.Failed("اتلغى") }
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > size) { part.delete(); return Result.Failed("الملف أكبر من المتوقع") }
                                out.write(buf, 0, n)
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
                    if (openAt == null) { part.delete(); return Result.Failed(describe(e)) }
                    attempt++
                    if (attempt > maxRetries) {
                        // الجزء اللي نزل بيتساب على الديسك، فأول ما يدوس تاني بيكمّل منه.
                        return Result.Failed(
                            "التنزيل وقف عند " + total + " بايت بعد " + attempt + " محاولات: " + describe(e)
                        )
                    }
                    try { Thread.sleep(backoffMs(attempt)) } catch (_: InterruptedException) {}
                }
            }
            // Checked while it is still the part file, so a file that fails never replaces the good one
            // that is already installed. The checkers look at the bytes and the pin, never the name.
            if (!verify(part)) { part.delete(); return Result.Failed("التحقق فشل (حجم أو sha256). مش هحمّله.") }
            if (dest.exists()) dest.delete()
            return if (part.renameTo(dest)) Result.Done else { part.delete(); Result.Failed("مقدرتش أحفظ الملف") }
        } catch (e: Exception) {
            part.delete()
            return Result.Failed(describe(e))
        }
    }

    /**
     * The failure as the screen will show it. "IOException" alone names nothing, which is exactly how a
     * download can die six times without anyone learning why.
     */
    fun describe(e: Throwable): String {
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
        return if (msg.isEmpty()) e.javaClass.simpleName else e.javaClass.simpleName + ": " + msg
    }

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

package com.builder.htmlapp.localbrain

import android.content.Context
import com.builder.htmlapp.engine.HttpModelOpener
import com.builder.htmlapp.engine.ModelDownloader
import com.builder.htmlapp.engine.asr.HashCheck
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * First-use download of the embedding pair: the quantised model and its tokenizer.
 *
 * Same rules as the speech model's installer, because the phone does not care which feature is
 * asking: https only, an allowlisted host on every hop, a `.part` file that becomes the real file
 * only when size and sha256 both match the pins, and a resume that starts where it stopped.
 *
 * Nothing downloads on its own. The page asks, the owner's tap is the confirmation.
 */
class EmbedInstall(private val ctx: Context) {

    companion object {
        private const val PREFS = "nova_embed"
        private const val KEY_ERROR = "embed_error"

        fun modelReady(ctx: Context): Boolean = matches(EmbedFiles.model(ctx), EmbedFiles.MODEL_BYTES, EmbedFiles.MODEL_SHA256)

        fun tokenizerReady(ctx: Context): Boolean =
            matches(EmbedFiles.tokenizer(ctx), EmbedFiles.TOKENIZER_BYTES, EmbedFiles.TOKENIZER_SHA256)

        fun ready(ctx: Context): Boolean = modelReady(ctx) && tokenizerReady(ctx)

        private fun matches(f: File, bytes: Long, sha: String): Boolean =
            f.isFile && f.length() == bytes && HashCheck.sha256(f).equals(sha, ignoreCase = true)
    }

    /** What is on disk, in the page's own JSON shape. Numbers, not a feeling. */
    fun stateJson(): String {
        val model = EmbedFiles.model(ctx)
        val tok = EmbedFiles.tokenizer(ctx)
        val mOk = modelReady(ctx)
        val tOk = tokenizerReady(ctx)
        val err = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ERROR, "") ?: ""
        return "{\"ready\":" + (mOk && tOk) + ",\"model\":{\"have\":" + len(model) + ",\"need\":" +
            EmbedFiles.MODEL_BYTES + ",\"ok\":" + mOk + "},\"tokenizer\":{\"have\":" + len(tok) +
            ",\"need\":" + EmbedFiles.TOKENIZER_BYTES + ",\"ok\":" + tOk + "},\"error\":\"" +
            err.replace("\\", "\\\\").replace("\"", "'") + "\"}"
    }

    /** Downloads what is missing. Returns true only when both files verify afterwards. */
    fun install(onProgress: (Int) -> Unit = {}): Boolean {
        if (ready(ctx)) { onProgress(100); return true }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_ERROR).apply()
        val total = EmbedFiles.MODEL_BYTES + EmbedFiles.TOKENIZER_BYTES
        var doneBefore = if (modelReady(ctx)) EmbedFiles.MODEL_BYTES else 0L
        if (tokenizerReady(ctx)) doneBefore += EmbedFiles.TOKENIZER_BYTES

        /* كل ملف له أكتر من مصدر، بالترتيب: جيت هاب الأول وبعدها huggingface. أول مصدر
           بيخلّص والملف بيتحقق منه (حجم + بصمة) هو اللي بيتحسب؛ ولو كله فشل، سبب كل محاولة
           بيتسجل عشان الرسالة تقول الحقيقة بدل «مفيش شبكة». */
        val jobs = listOf(
            Triple(EmbedFiles.modelUrls(), EmbedFiles.model(ctx), EmbedFiles.MODEL_BYTES to EmbedFiles.MODEL_SHA256),
            Triple(EmbedFiles.tokenizerUrls(), EmbedFiles.tokenizer(ctx), EmbedFiles.TOKENIZER_BYTES to EmbedFiles.TOKENIZER_SHA256)
        )
        for ((urls, dest, pin) in jobs) {
            val (bytes, sha) = pin
            if (matches(dest, bytes, sha)) continue
            val part = File(dest.absolutePath + ".part")
            val reasons = ArrayList<String>()
            var done = false
            for (url in urls) {
                val result = ModelDownloader.download(
                    confirmed = true, // the owner's tap on «نزّل الموديل» is the confirmation
                    dest = dest,
                    open = { u -> openRange(u, 0L) },
                    openAt = { u, from -> openRange(u, from) },
                    freeBytes = { EmbedFiles.dir(ctx).usableSpace },
                    url = url,
                    size = bytes,
                    sha256 = sha,
                    onProgress = { written ->
                        val pct = (((doneBefore + written) * 100) / total).toInt().coerceIn(0, 100)
                        onProgress(pct)
                    },
                    resumeFrom = if (part.isFile) part.length() else 0L,
                    verify = { candidate -> matches(candidate, bytes, sha) },
                    allowedHost = EmbedFiles.hostOf(url)
                )
                when (result) {
                    ModelDownloader.Result.Done -> { doneBefore += bytes; done = true }
                    is ModelDownloader.Result.Refused -> reasons.add(EmbedFiles.hostOf(url) + ": " + result.reason)
                    is ModelDownloader.Result.Failed -> reasons.add(EmbedFiles.hostOf(url) + ": " + result.reason)
                }
                if (done) break
            }
            if (!done) {
                prefs.edit().putString(KEY_ERROR, reasons.joinToString(" · ").take(300)).apply()
                return false
            }
        }
        onProgress(100)
        return ready(ctx)
    }

    /** https only, allowlisted host per hop, Range re-sent on every hop so a resume survives a redirect. */
    private fun openRange(url: String, from: Long): InputStream {
        var current = url
        for (hop in 0..5) {
            val u = URL(current)
            if (u.protocol != "https" || !HttpModelOpener.hostAllowed(u.host)) {
                throw java.io.IOException("host not allowed")
            }
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Nova")
            if (from > 0L) c.setRequestProperty("Range", "bytes=" + from + "-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw java.io.IOException("redirect without location")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                continue
            }
            if (code != 200 && code != 206) {
                c.disconnect()
                throw java.io.IOException("HTTP " + code)
            }
            if (from > 0L && code == 200) {
                c.disconnect()
                throw ModelDownloader.RangeIgnored()
            }
            return c.inputStream
        }
        throw java.io.IOException("too many redirects")
    }

    private fun len(f: File): Long = if (f.isFile) f.length() else 0L
}

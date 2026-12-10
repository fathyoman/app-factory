package com.builder.htmlapp.sufi

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * تنزيل حزمة الكتب من أصول الإصدارات، مع إكمال من اللي نزل قبل كده.
 *
 * كل حاجة هنا Java عادية بلا أندرويد، عشان تتجرّب على الجهاز من غير محاكي:
 * التنزيل، الإكمال بـRange، فك الضغط، والبصمة.
 *
 * قواعد الأمان اللي الكود بيمشي عليها:
 * - الطول المتوقع والبصمة بييجوا من البيان، وأي اختلاف معناه إن الملف وحش ومش بيتثبّت.
 * - ملف الـpart بيفضل مكانه لو التنزيل وقف، فالمرة الجاية بتكمل من نفس النقطة.
 * - لو السيرفر رد بالملف كله (200) بنبدأ من الأول، لو رد بجزء (206) بنكمل.
 */
object SufiFetch {

    const val MAX_REDIRECTS = 5

    private const val BUFFER = 1 shl 20
    private const val CONNECT_MS = 20000
    private const val READ_MS = 40000

    /** نتيجة تنزيل أو فك ضغط: نجاح، أو رسالة عربية للمستخدم. */
    data class Result(val ok: Boolean, val error: String, val bytes: Long, val resumedFrom: Long) {
        companion object {
            fun ok(bytes: Long, resumedFrom: Long) = Result(true, "", bytes, resumedFrom)
            fun fail(error: String, bytes: Long = 0L, resumedFrom: Long = 0L) = Result(false, error, bytes, resumedFrom)
        }
    }

    /**
     * من فين نبدأ. لو الـpart ناقص نكمل منه، ولو خلص أو أكتر من المتوقع نبدأ من الأول
     * (ملف أكتر من المتوقع معناه بايتات زيادة من محاولة سابقة، مش بنبني عليها).
     */
    fun resumeStart(partLen: Long, expectedBytes: Long): Long =
        if (partLen in 1 until expectedBytes) partLen else 0L

    /** بصمة SHA-256 للملف، حروف صغيرة. */
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val out = StringBuilder(64)
        for (b in md.digest()) {
            val v = b.toInt() and 0xff
            if (v < 0x10) out.append('0')
            out.append(Integer.toHexString(v))
        }
        return out.toString()
    }

    /** فحص ملف مقابل البيان: فاضي معناه سليم، وغير كده رسالة عربية. */
    fun verify(file: File, expectedBytes: Long, expectedSha: String): String {
        if (!file.exists()) return "الملف مش موجود"
        val len = file.length()
        if (len != expectedBytes) return "حجم الملف " + len + " بايت بدل " + expectedBytes
        val sha = sha256(file)
        if (!sha.equals(expectedSha, ignoreCase = true)) return "بصمة الملف مش مطابقة للبيان"
        return ""
    }

    /**
     * بينزّل الملف في [part] ويكمّل من اللي موجود فيه.
     * [onProgress] بينادى بالبايتات اللي نزلت والطول الكلي.
     */
    fun download(
        url: String,
        part: File,
        expectedBytes: Long,
        expectedSha: String,
        onProgress: (Long, Long) -> Unit
    ): Result {
        part.parentFile?.mkdirs()
        val start = resumeStart(if (part.exists()) part.length() else 0L, expectedBytes)
        if (start == 0L && part.exists() && part.length() > 0L) part.delete()

        // ١٠٠٪ معناها "خلص"، والملف لسه بيتحقق بعد النص. فبنقف عند ٩٩ لحد ما البصمة تطابق.
        val copying: (Long, Long) -> Unit = { have, total ->
            onProgress(if (total > 0L && have >= total) total - 1 else have, total)
        }
        var conn: HttpURLConnection? = null
        try {
            conn = open(url, start)
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                // السيرفر بعت الملف كله من الأول: نرمي اللي عندنا ونبدأ نضيف من الصفر.
                if (start > 0L) part.delete()
                conn.inputStream.use { copy(it, part, append = false, total = expectedBytes, onProgress = copying) }
            } else if (code == HttpURLConnection.HTTP_PARTIAL) {
                conn.inputStream.use { copy(it, part, append = true, total = expectedBytes, onProgress = copying) }
            } else if (code == 416) {
                // المدى اللي طلبناه مش موجود، يعني الـpart أطول من الملف. نبدأ من الأول.
                part.delete()
                return Result.fail("التنزيل محتاج يبدأ من الأول. جرّب تاني.", 0L, start)
            } else {
                return Result.fail("السيرفر رجّع " + code + " ومانزلش الكتب.", part.length(), start)
            }
        } catch (e: IOException) {
            val have = if (part.exists()) part.length() else 0L
            return Result.fail(
                "التنزيل وقف في النص (" + (have * 100 / maxOf(expectedBytes, 1L)) + "٪ نزل). " +
                    "هيكمّل من نفس النقطة لما تحاول تاني.",
                have,
                start
            )
        } finally {
            conn?.disconnect()
        }

        val have = if (part.exists()) part.length() else 0L
        if (have != expectedBytes) {
            if (have > expectedBytes) {
                part.delete()
                return Result.fail("الملف اللي نزل أكبر من المتوقع، فاتلغى.", 0L, start)
            }
            return Result.fail(
                "الملف نزل " + have + " بايت بدل " + expectedBytes + ". هيكمّل من نفس النقطة.",
                have,
                start
            )
        }
        val problem = verify(part, expectedBytes, expectedSha)
        if (problem.isNotEmpty()) {
            part.delete()
            return Result.fail("الملف نزل تالف (" + problem + "). هينزل من الأول.", 0L, start)
        }
        onProgress(expectedBytes, expectedBytes)
        return Result.ok(expectedBytes, start)
    }

    /** بيفك gzip من [src] لـ[out]، ويتأكد من الطول والبصمة قبل ما يسلّم. */
    fun gunzip(
        src: File,
        out: File,
        expectedBytes: Long,
        expectedSha: String,
        onProgress: (Long, Long) -> Unit
    ): Result {
        out.parentFile?.mkdirs()
        out.delete()
        var written = 0L
        try {
            val md = MessageDigest.getInstance("SHA-256")
            GZIPInputStream(src.inputStream(), BUFFER).use { input ->
                FileOutputStream(out).use { output ->
                    val buf = ByteArray(BUFFER)
                    var since = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        md.update(buf, 0, n)
                        written += n.toLong()
                        since += n
                        if (since >= BUFFER) {
                            since = 0
                            onProgress(if (written >= expectedBytes) expectedBytes - 1 else written, expectedBytes)
                        }
                    }
                }
            }
            if (written != expectedBytes) {
                out.delete()
                return Result.fail("الكتب اتفكت " + written + " بايت بدل " + expectedBytes + ".", written)
            }
            val sha = StringBuilder(64)
            for (b in md.digest()) {
                val v = b.toInt() and 0xff
                if (v < 0x10) sha.append('0')
                sha.append(Integer.toHexString(v))
            }
            if (!sha.toString().equals(expectedSha, ignoreCase = true)) {
                out.delete()
                return Result.fail("بصمة الكتب بعد فك الضغط مش مطابقة للبيان.", written)
            }
            onProgress(expectedBytes, expectedBytes)
            return Result.ok(expectedBytes, 0L)
        } catch (e: IOException) {
            out.delete()
            return Result.fail("فك ضغط الكتب وقف في النص. جرّب تاني.", written)
        }
    }

    /**
     * بيقرا نص صغير (زي بيان الحزمة) من الشبكة. بيرجع null لأي مشكلة،
     * لأن اللي بيستخدمه بيكمّل باللي عنده في الحالتين.
     */
    fun fetchText(url: String, maxBytes: Int, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", "nova-sufi-pack")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val buf = ByteArray(maxBytes)
                var n = 0
                while (n < maxBytes) {
                    val r = input.read(buf, n, maxBytes - n)
                    if (r <= 0) break
                    n += r
                }
                return String(buf, 0, n, Charsets.UTF_8)
            }
        } catch (t: Throwable) {
            return null
        } finally {
            conn?.disconnect()
        }
    }

    /** بيفتح الاتصال ويتابع التحويلات بنفسه عشان الـRange يفضل معاه. */
    private fun open(url: String, rangeFrom: Long): HttpURLConnection {
        var current = url
        var hops = 0
        while (true) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_MS
                readTimeout = READ_MS
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "nova-sufi-pack")
                if (rangeFrom > 0L) setRequestProperty("Range", "bytes=" + rangeFrom + "-")
            }
            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrEmpty() || hops >= MAX_REDIRECTS) {
                    throw IOException("too many redirects")
                }
                current = if (next.startsWith("http")) next else URL(URL(current), next).toString()
                hops++
                continue
            }
            return conn
        }
    }

    private fun copy(
        input: InputStream,
        part: File,
        append: Boolean,
        total: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        FileOutputStream(part, append).use { output ->
            val buf = ByteArray(BUFFER)
            var written = if (append && part.exists()) part.length() else 0L
            var since = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                written += n.toLong()
                since += n
                if (since >= BUFFER) {
                    since = 0
                    onProgress(written, total)
                }
            }
            output.flush()
        }
    }
}

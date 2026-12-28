package com.builder.htmlapp.engine

import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Real network opener for [ModelDownloader]. https only. Redirects are followed by hand and only
 * to an allowlisted host (huggingface.co, hf.co, and github for the memory models), so a redirect
 * can never move the download somewhere else.
 */
object HttpModelOpener {
    fun hostAllowed(host: String): Boolean {
        val h = host.lowercase()
        /* جيت هاب: مسار تاني للموديلات لما DNS بتاع huggingface.co يرفض على شبكة حد
           (حصل مع فتحي ٢٤ ديسمبر: UnknownHostException وجيت هاب شغال). الأصول بتيجي من
           release-assets.githubusercontent.com بعد 302، وobjects.githubusercontent.com
           لسه مستخدم في روابط قديمة. */
        if (h == "github.com" || h.endsWith(".github.com")) return true
        if (h == "githubusercontent.com" || h.endsWith(".githubusercontent.com")) return true
        return h == "huggingface.co" || h.endsWith(".huggingface.co") || h == "hf.co" || h.endsWith(".hf.co")
    }

    /** True only for an https URL on an allowed host. */
    fun urlAllowed(url: String): Boolean = try {
        val u = URL(url)
        u.protocol == "https" && hostAllowed(u.host)
    } catch (e: Exception) { false }

    /** The Range header a resume sends, in one place so a test can state it. */
    fun rangeHeader(from: Long): String = "bytes=" + from + "-"

    /** Only a partial response may be appended to a part file; a 200 carries the whole body. */
    fun isPartial(code: Int): Boolean = code == 206

    /**
     * What the server says it is about to send must be exactly what is missing. A mirror that answers
     * with a shorter body, or an error page, is refused before its bytes reach the part file.
     * A server that sends no Content-Length is allowed: -1 means "not stated", not "wrong".
     */
    fun lengthOk(declared: Long, expected: Long): Boolean = declared < 0L || declared == expected

    fun open(url: String): InputStream = openRange(url, 0L, null)

    /**
     * [open] for a resume: ask for the bytes after [from], and refuse a whole-file answer, because
     * appending a full body onto a part file produces a file that is neither. The downloader turns
     * [ModelDownloader.RangeIgnored] into "start over", which is the only safe thing to do then.
     */
    fun openAt(url: String, from: Long): InputStream = openRange(url, from, null)

    /** A resume that also checks the declared length against the pinned total. */
    fun openChecked(url: String, from: Long, expectedTotal: Long): InputStream = openRange(url, from, expectedTotal)

    private fun openRange(url: String, from: Long, expectedTotal: Long?): InputStream {
        var current = url
        for (hop in 0..5) {
            if (!urlAllowed(current)) throw java.io.IOException("redirect not allowed")
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Nova")
            if (from > 0L) c.setRequestProperty("Range", rangeHeader(from))
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw java.io.IOException("redirect without location")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                continue
            }
            if (code != 200 && code != 206) { c.disconnect(); throw java.io.IOException("HTTP $code") }
            if (from > 0L && !isPartial(code)) { c.disconnect(); throw ModelDownloader.RangeIgnored() }
            if (expectedTotal != null) {
                val declared = c.getHeaderField("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                val expected = expectedTotal - (if (from > 0L) from else 0L)
                if (!lengthOk(declared, expected)) {
                    c.disconnect()
                    throw java.io.IOException("حجم الرد " + declared + " مش " + expected)
                }
            }
            return c.inputStream
        }
        throw java.io.IOException("too many redirects")
    }
}

/**
 * Background download state for the `/model` command. One download at a time. The owner starts it
 * (start = the tap); nothing starts by itself. All network and disk access is injected for tests.
 */
object ModelDownloadController {
    @Volatile private var running = false
    @Volatile private var cancel = false
    @Volatile private var bytes = 0L
    @Volatile private var last = "لسه مفيش تنزيل."

    @JvmStatic fun isRunning(): Boolean = running

    @JvmStatic fun status(dest: File, size: Long = LlamaModel.SIZE_BYTES): String {
        if (running) return "بينزّل: " + (bytes * 100 / maxOf(size, 1)) + "% (" + (bytes / 1048576) + " MB)"
        if (ModelDownloader.readyToLoad(dest)) return "الموديل موجود ومتحقق منه."
        return last
    }

    @JvmStatic fun cancel(): String { cancel = true; return if (running) "بلغي التنزيل." else "مفيش تنزيل شغال." }

    /** Starts the download on a worker thread. [sync] runs it inline (tests). */
    @JvmStatic fun start(
        dest: File,
        open: (String) -> InputStream = { HttpModelOpener.open(it) },
        openAt: ((String, Long) -> InputStream)? = null,
        freeBytes: () -> Long = { (dest.absoluteFile.parentFile ?: dest).let { d -> d.mkdirs(); d.usableSpace } },
        size: Long = LlamaModel.SIZE_BYTES,
        sha256: String = LlamaModel.SHA256,
        url: String = LlamaSource.URL,
        sync: Boolean = false,
    ): String {
        if (running) return "فيه تنزيل شغال بالفعل."
        running = true; cancel = false; bytes = 0L
        val job = Runnable {
            try {
                val ranged = openAt ?: { u: String, from: Long -> HttpModelOpener.openChecked(u, from, size) }
                /* The first fetch uses the opener the caller gave (tests inject a stream); the length
                   check lives on the resume path, where a wrong body would corrupt the part file. */
                val whole = open
                val r = ModelDownloader.download(true, dest, whole, freeBytes, url = url, size = size, sha256 = sha256,
                    onProgress = { bytes = it }, cancelled = { cancel }, openAt = ranged)
                last = when (r) {
                    is ModelDownloader.Result.Done -> "تم. الموديل اتحقق منه."
                    is ModelDownloader.Result.Refused -> "اترفض: " + r.reason
                    is ModelDownloader.Result.Failed -> "فشل: " + r.reason
                }
            } finally { running = false }
        }
        if (sync) job.run() else Thread(job, "nova-model-dl").start()
        return if (sync) last else "بدأ التنزيل. اكتب /model status تشوف التقدم."
    }

    /**
     * The file the pinned brain actually loads.
     *
     * This used to build its own path under `filesDir` while the brain read
     * `getExternalFilesDir(null)/models`, so a finished download sat where nothing looked for it and
     * the engine still said the model was missing. There is one definition now, and it is the
     * brain's.
     */
    /**
     * The tier this path must use: the owner's choice when there is one, otherwise the automatic
     * pick. It used to be [com.builder.htmlapp.localbrain.BrainPins.SMALL] unconditionally, so after
     * choosing the 4B the `/model download` command fetched the 0.6B and called it "the model".
     */
    @JvmStatic fun target(ctx: android.content.Context): com.builder.htmlapp.localbrain.GgufPin =
        com.builder.htmlapp.localbrain.BrainPins.downloadTarget(
            com.builder.htmlapp.localbrain.GgufBrain.tierOverride(ctx),
            com.builder.htmlapp.localbrain.GgufBrain.pin(ctx)
        )

    @JvmStatic fun destFor(ctx: android.content.Context): File =
        com.builder.htmlapp.localbrain.GgufBrain.modelFile(ctx, target(ctx))

    /** The pinned size of the file [destFor] returns, so a guard cannot check the wrong number. */
    @JvmStatic fun sizeOf(ctx: android.content.Context): Long = target(ctx).bytes

    /** The pinned hash of the file [destFor] returns. */
    @JvmStatic fun shaOf(ctx: android.content.Context): String = target(ctx).sha256

    /** Text for the `/model` command. [ctx] is the app context. */
    @JvmStatic fun command(ctx: android.content.Context, arg: String?): String {
        val a = (arg ?: "").trim().lowercase()
        val d = destFor(ctx)
        if (a == "download" || a == "تنزيل") {
            /* الحجم والبصمة بتوع التير المختار، مش بتوع الـ٠.٦B: كان بينزّل ملف ٠.٦B ويسميه باسم
               التير التاني، يقول «اتحقق»، والشاشة تقول «مش منزّل» — وده كان بيحصل مع 4b مختار. */
            val pin = target(ctx)
            return start(
                d,
                size = pin.bytes,
                sha256 = pin.sha256,
                url = pin.url(),
                freeBytes = { com.builder.htmlapp.localbrain.BrainStorage.freeBytesFor(d) }
            )
        }
        if (a == "cancel") return cancel()
        val pin = target(ctx)
        return status(d) + "\nللتنزيل: /model download (" + pin.model + " · " + pin.sizeLabel() +
            "، من huggingface.co بس، بيتحقق من sha256)"
    }
}

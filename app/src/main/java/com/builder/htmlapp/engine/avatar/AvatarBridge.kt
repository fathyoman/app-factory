package com.builder.htmlapp.engine.avatar

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The avatar model on the phone: one pinned VRM in app-private storage, downloaded once with the
 * owner's tap, resumable, hashed before it is ever read, and handed to the page in chunks so the
 * page never needs the network and never needs one 17 MB string.
 *
 * Same rules as the speech model: nothing downloads on its own, a partial file is resumed rather
 * than restarted, a mismatch deletes what was written, and every failure has a plain Arabic line.
 * The page falls back to the 3D orb when this cannot produce a file, so a missing avatar never
 * leaves an empty box.
 */
object AvatarBridge {

    /** Bytes per chunk. 2 MiB is ~2.7 MB of base64, well inside what the bridge carries. */
    const val CHUNK = 2 * 1024 * 1024

    interface Cb {
        fun progress(percent: Int, have: Long, total: Long)
        fun done(ok: Boolean, note: String)
    }

    fun dir(ctx: Context): File = File(ctx.filesDir, "avatar")

    fun file(ctx: Context): File = File(dir(ctx), AvatarPin.FILE)

    fun part(ctx: Context): File = File(file(ctx).absolutePath + ".part")

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = s.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { b -> Integer.toHexString((b.toInt() and 0xff) + 0x100).substring(1) }
    }

    /** True only when the bytes on disk are exactly the pinned file. */
    fun ready(f: File): Boolean =
        f.isFile && f.length() == AvatarPin.BYTES && sha256(f).equals(AvatarPin.SHA256, ignoreCase = true)

    fun statusJson(ctx: Context): String {
        return try {
            val f = file(ctx)
            val p = part(ctx)
            val finalBytes = if (f.isFile) f.length() else 0L
            val partBytes = if (p.isFile) p.length() else 0L
            val downloading = Downloading.get()
            val inst = AvatarState.of(finalBytes, partBytes, downloading, LastError.get())
            JSONObject()
                .put("state", inst.state)
                .put("have", inst.haveBytes)
                .put("total", inst.totalBytes)
                .put("percent", inst.percent)
                .put("ready", inst.ready)
                .put("reason", inst.reason)
                .put("size", AvatarPin.BYTES)
                .put("mib", AvatarPin.MIB)
                .put("path", f.absolutePath)
                .put("internal", f.absolutePath.startsWith(ctx.filesDir.absolutePath))
                .toString()
        } catch (t: Throwable) {
            JSONObject().put("state", AvatarState.FAILED).put("percent", 0)
                .put("total", AvatarPin.BYTES).put("have", 0).put("ready", false)
                .put("size", AvatarPin.BYTES).put("mib", AvatarPin.MIB)
                .put("reason", "حالة الأفاتار مش معروفة").toString()
        }
    }

    private fun percentOf(have: Long): Int =
        if (AvatarPin.BYTES <= 0L) 0 else ((have * 100) / AvatarPin.BYTES).toInt().coerceIn(0, 100)

    /** Downloads or resumes the pinned file. Blocks; call it off the UI thread. */
    fun download(ctx: Context, cb: Cb) {
        if (!Downloading.compareAndSet(false, true)) {
            cb.done(false, "التنزيل شغال بالفعل.")
            return
        }
        val dest = file(ctx)
        val part = part(ctx)
        try {
            if (ready(dest)) { LastError.set(""); cb.done(true, ""); return }
            dest.absoluteFile.parentFile?.mkdirs()
            if (part.isFile && part.length() < AvatarState.MIN_RESUME) part.delete()
            var from = if (part.isFile) part.length() else 0L
            var input: InputStream
            try {
                input = open(AvatarPin.URL, from)
            } catch (e: ResumeUnsupported) {
                part.delete()
                from = 0L
                input = open(AvatarPin.URL, 0L)
            }
            input.use { stream ->
                FileOutputStream(part, from > 0L).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var total = from
                    var last = -1
                    cb.progress(percentOf(total), total, AvatarPin.BYTES)
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > AvatarPin.BYTES) {
                            part.delete()
                            LastError.set("الملف أكبر من المتوقع، مسحت اللي نزل.")
                            cb.done(false, LastError.get())
                            return
                        }
                        out.write(buf, 0, n)
                        val p = percentOf(total)
                        if (p != last) { last = p; cb.progress(p, total, AvatarPin.BYTES) }
                    }
                }
            }
            if (!ready(part)) {
                part.delete()
                LastError.set("التحقق فشل (الحجم أو البصمة). مش هحفظ الملف.")
                cb.done(false, LastError.get())
                return
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.delete()
                LastError.set("مقدرتش أحفظ الملف على الموبايل.")
                cb.done(false, LastError.get())
                return
            }
            LastError.set("")
            cb.done(true, "")
        } catch (t: Throwable) {
            LastError.set("التنزيل وقف: " + (t.message ?: t.javaClass.simpleName))
            cb.done(false, LastError.get())
        } finally {
            Downloading.set(false)
        }
    }

    private class ResumeUnsupported : IOException("resume unsupported")

    private fun allowed(url: String): Boolean = try {
        val u = URL(url)
        u.protocol == "https" && AvatarPin.HOSTS.any { it.equals(u.host, ignoreCase = true) }
    } catch (e: Exception) {
        false
    }

    /** Opens the pinned file, asking for [from] bytes onward. A server that ignores Range is a restart, not a corrupt append. */
    private fun open(url: String, from: Long): InputStream {
        var current = url
        for (hop in 0..5) {
            if (!allowed(current)) throw IOException("المصدر مش مسموح")
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Nova")
            if (from > 0L) c.setRequestProperty("Range", "bytes=$from-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("redirect بدون عنوان")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                continue
            }
            if (code == 200 && from > 0L) { c.disconnect(); throw ResumeUnsupported() }
            if (code != 200 && code != 206) throw IOException("http $code")
            return c.inputStream
        }
        throw IOException("redirect كتير")
    }

    /** One chunk of the verified file as base64, or "" when there is nothing to give. */
    fun chunkB64(ctx: Context, offset: Long, requested: Int): String {
        val f = file(ctx)
        if (!f.isFile) return ""
        val n = AvatarChunks.len(offset, requested, f.length(), CHUNK)
        if (n <= 0) return ""
        return try {
            RandomAccessFile(f, "r").use { r ->
                r.seek(offset)
                val b = ByteArray(n)
                var got = 0
                while (got < n) {
                    val k = r.read(b, got, n - got)
                    if (k < 0) break
                    got += k
                }
                Base64.encodeToString(b, 0, got, Base64.NO_WRAP)
            }
        } catch (t: Throwable) {
            ""
        }
    }

    private object Downloading : java.util.concurrent.atomic.AtomicBoolean(false)
    private object LastError {
        @Volatile private var v = ""
        fun get(): String = v
        fun set(s: String) { v = s }
    }
}

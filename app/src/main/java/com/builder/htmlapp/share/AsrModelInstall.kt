package com.builder.htmlapp.share

import android.content.Context
import com.builder.htmlapp.engine.HttpModelOpener
import com.builder.htmlapp.engine.ModelDownloader
import com.builder.htmlapp.engine.asr.AsrFile
import com.builder.htmlapp.engine.asr.AsrFiles
import com.builder.htmlapp.engine.asr.AsrInstall
import com.builder.htmlapp.engine.asr.AsrInstaller
import com.builder.htmlapp.engine.asr.AsrModelInstaller
import com.builder.htmlapp.engine.asr.HashCheck
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * First-use download of the speech model: five pinned files, one revision, each verified
 * against its own hash, each resumable on its own. Injected into NovaAsr at startup; the
 * engine sees only AsrModelInstaller.
 */
class AsrModelInstall(private val ctx: Context) : AsrModelInstaller {

    companion object {
        private const val PREFS = "nova_share"
        private const val KEY_ERROR = "asr_error"

        /**
         * One download at a time, for the whole process.
         *
         * Two callers exist (the share button and Nova's own voice input) and each one used to start its
         * own thread: three quick taps ran three loops over the same .part files, truncating and appending
         * over each other, so all three failed and the biggest file was left damaged. A second caller now
         * waits for the running one and then reports whatever it produced, which is READY when it worked.
         */
        private val gate = Object()
        @Volatile private var running: Thread? = null

        /** True while a download is in progress, for a caller that only wants to say so. */
        fun busy(): Boolean = running != null

        fun dir(ctx: Context): File = File(ctx.filesDir, "asr").apply { mkdirs() }

        fun fileFor(ctx: Context, pin: AsrFile): File = File(dir(ctx), pin.name)

        fun partFor(ctx: Context, pin: AsrFile): File = File(dir(ctx), pin.name + ".part")
    }

    override fun state(): AsrInstall {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val disk = AsrFiles.files.associate { pin ->
            pin.name to (len(fileFor(ctx, pin)) to len(partFor(ctx, pin)))
        }
        val verified = AsrFiles.files.filter { HashCheck.matches(fileFor(ctx, it), it) }.map { it.name }.toSet()
        return AsrInstaller.inspect(
            configured = AsrFiles.files.isNotEmpty(),
            pins = AsrFiles.files,
            disk = disk,
            verified = verified,
            downloading = false,
            lastError = prefs.getString(KEY_ERROR, "") ?: ""
        )
    }

    override fun install(onProgress: (Int) -> Unit, onDone: (AsrInstall) -> Unit) {
        val me = Thread.currentThread()
        synchronized(gate) {
            while (running != null && running !== me) {
                try { gate.wait(2_000L) } catch (_: InterruptedException) { break }
            }
            running = me
        }
        try {
            installOnce(onProgress, onDone)
        } finally {
            synchronized(gate) {
                if (running === me) {
                    running = null
                    gate.notifyAll()
                }
            }
        }
    }

    private fun installOnce(onProgress: (Int) -> Unit, onDone: (AsrInstall) -> Unit) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val start = state()
        if (start.ready) {
            onDone(start)
            return
        }
        prefs.edit().remove(KEY_ERROR).apply()
        val total = AsrFiles.totalBytes
        var doneBefore = start.files.filter { it.verified }.sumOf { it.expectedBytes }

        for (pin in AsrFiles.files) {
            val dest = fileFor(ctx, pin)
            if (HashCheck.matches(dest, pin)) continue
            val part = partFor(ctx, pin)
            val resumeFrom = AsrInstaller.resumeFrom(if (part.isFile) part.length() else 0L, pin.bytes)
            val result = ModelDownloader.download(
                confirmed = true, // the session tap is the confirmation
                dest = dest,
                open = { url -> openRange(url, 0L) },
                openAt = { url, from -> openRange(url, from) },
                freeBytes = { dir(ctx).usableSpace },
                url = AsrFiles.url(pin),
                size = pin.bytes,
                sha256 = pin.hash,
                onProgress = { written ->
                    val totalDone = doneBefore + written
                    onProgress(((totalDone * 100) / total).toInt().coerceIn(0, 100))
                },
                resumeFrom = resumeFrom,
                verify = { candidate -> HashCheck.matches(candidate, pin) }
            )
            when (result) {
                ModelDownloader.Result.Done -> doneBefore += pin.bytes
                is ModelDownloader.Result.Refused -> {
                    prefs.edit().putString(KEY_ERROR, result.reason).apply()
                    onDone(state())
                    return
                }
                is ModelDownloader.Result.Failed -> {
                    prefs.edit().putString(KEY_ERROR, result.reason).apply()
                    onDone(state())
                    return
                }
            }
        }
        onDone(state())
    }

    /**
     * https only, allowlisted host per hop (the Hub answers with a 302 to its CDN), and the
     * Range header re-sent on every hop so a resume survives the redirect.
     */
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
            // طلبنا جزء من الملف والسيرفر رجّع الملف كله: لو ضفنا عليه هيبقى ملف بايظ، فبنقول للنازل يبدأ من الأول.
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

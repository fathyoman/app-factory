package com.builder.htmlapp.engine.tts

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Fetches the voice's files, one at a time, and refuses anything that is not the pinned file.
 *
 * [TtsInstall] says where each file goes and what it must be; this does the fetching. The opener is
 * injected so the whole thing runs in a JVM test with no network, and every failure leaves the
 * folder exactly as it was: a download writes `<name>.part`, checks the byte count and the sha256,
 * and only then renames. A half-written file can therefore never sit where the engine looks for it
 * and pass for installed.
 *
 * A file already on disk with the pinned size is not fetched again -- its hash was checked when it
 * was written, and re-hashing 27 MB on every start would cost more than it proves.
 */
object TtsDownload {

    /** What happened: the line the screen shows, and the counts behind it. */
    data class Outcome(val ok: Boolean, val detail: String, val fetched: Int, val skipped: Int)

    fun run(
        baseDir: File,
        model: TtsPins.TtsModel = TtsPins.default(),
        open: (String) -> InputStream,
        onProgress: (String, Long, Long) -> Unit = { _, _, _ -> },
        freeBytes: () -> Long = { Long.MAX_VALUE }
    ): Outcome {
        val steps = TtsInstall.plan(baseDir, model)
        val need = steps.filterNot { it.dest.isFile && it.dest.length() == it.file.bytes }
            .sumOf { it.file.bytes }
        if (need > 0 && freeBytes() < need) {
            return Outcome(false, "المساحة مش كفاية: محتاج " + mb(need) + " ميجا.", 0, 0)
        }
        var fetched = 0
        var skipped = 0
        for (step in steps) {
            val dest = step.dest
            if (dest.isFile && dest.length() == step.file.bytes) { skipped++; continue }
            dest.parentFile?.mkdirs()
            val part = File(dest.parentFile, dest.name + ".part")
            if (part.exists()) { part.delete() }
            try {
                var written = 0L
                open(step.url).use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            written += n
                            onProgress(step.file.name, written, step.file.bytes)
                        }
                    }
                }
                if (written != step.file.bytes) {
                    part.delete()
                    return Outcome(false, step.file.name + ": وصل " + written + " بايت بدل " + step.file.bytes + ".", fetched, skipped)
                }
                if (step.file.hasHash()) {
                    val got = sha256(part)
                    if (!got.equals(step.file.sha256, ignoreCase = true)) {
                        part.delete()
                        return Outcome(false, step.file.name + ": البصمة مش مطابقة (" + got.take(12) + ").", fetched, skipped)
                    }
                }
                if (!part.renameTo(dest)) {
                    part.delete()
                    return Outcome(false, step.file.name + ": مش قادر أحطه في مكانه.", fetched, skipped)
                }
                fetched++
            } catch (t: Throwable) {
                part.delete()
                return Outcome(false, step.file.name + ": " + (t.message ?: t.javaClass.simpleName), fetched, skipped)
            }
        }
        return Outcome(true, TtsInstall.report(baseDir, model), fetched, skipped)
    }

    /** The same run, from Java: no progress callback, which is the only part Java cannot pass easily. */
    fun runSimple(baseDir: File, model: TtsPins.TtsModel, open: (String) -> InputStream): Outcome =
        run(baseDir, model, open)

    private fun mb(bytes: Long): String = (bytes / (1024 * 1024)).toString()

    /** The file's sha256, in the same lowercase hex the pins use. */
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }
}

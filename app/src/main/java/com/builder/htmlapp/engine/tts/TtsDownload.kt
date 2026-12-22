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
 * A part file is a resume point, not rubbish. The bytes already on the disk are the expensive half of
 * a 27 MB download on a phone, so a run that dies leaves the part where it is and the next tap
 * continues from its end -- but only when [openAt] can ask the server for the rest. Without it (or
 * when the server answers a range request with the whole file) the part is dropped and the file is
 * fetched from the start, because appending a full body onto a part produces a file that is neither.
 *
 * A file already on disk at the pinned size is not fetched again. Its stamp says when it was verified
 * (see [TtsStamp]); [TtsInstall.installed] is what decides that, and it re-hashes only when the stamp
 * is missing or the file moved.
 */
object TtsDownload {

    /** What happened: the line the screen shows, and the counts behind it. */
    data class Outcome(val ok: Boolean, val detail: String, val fetched: Int, val skipped: Int)

    fun run(
        baseDir: File,
        model: TtsPins.TtsModel = TtsPins.default(),
        open: (String) -> InputStream,
        onProgress: (String, Long, Long) -> Unit = { _, _, _ -> },
        freeBytes: () -> Long = { Long.MAX_VALUE },
        /* Asking for the bytes after an offset. Null means "cannot resume": the part is dropped and
           the file starts over, which is what this did for every download before. */
        openAt: ((String, Long) -> InputStream)? = null
    ): Outcome {
        val steps = TtsInstall.plan(baseDir, model)
        /* Space for what is missing, minus what a part already holds: a resumed download does not need
           the whole file again, and demanding it refused a resume the phone had room for. */
        val need = steps.filterNot { it.dest.isFile && it.dest.length() == it.file.bytes }
            .sumOf { step ->
                val part = File(step.dest.parentFile, step.dest.name + ".part")
                val have = if (part.isFile && part.length() < step.file.bytes) part.length() else 0L
                step.file.bytes - have
            }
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
            /* A part at or past the pinned size is not a resume point: it is either the answer or
               garbage, and asking for bytes after its end is what made every later tap fail the same
               way. Promote it when it verifies, drop it when it does not. */
            var have = if (part.isFile) part.length() else 0L
            if (have >= step.file.bytes) {
                val whole = try { step.file.hasHash() && sha256(part).equals(step.file.sha256, true) } catch (t: Throwable) { false }
                if (whole && part.renameTo(dest)) { TtsStamp.write(dest, step.file, step.file.sha256); fetched++; continue }
                part.delete()
                have = 0L
            }
            if (have > 0L && openAt == null) { part.delete(); have = 0L }
            try {
                var written = have
                var restarted = false
                while (true) {
                    try {
                        val stream = if (written > 0L && openAt != null) openAt.invoke(step.url, written) else open(step.url)
                        stream.use { input ->
                            java.io.FileOutputStream(part, written > 0L).use { out ->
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
                        break
                    } catch (e: com.builder.htmlapp.engine.ModelDownloader.RangeIgnored) {
                        /* The server answered a range request with the whole file. Appending it onto
                           the part would leave a file that is neither, so start over once. */
                        if (restarted) {
                            part.delete()
                            return Outcome(false, step.file.name + ": السيرفر مش بيدعم استكمال التنزيل.", fetched, skipped)
                        }
                        restarted = true
                        part.delete()
                        written = 0L
                    }
                }
                if (written != step.file.bytes) {
                    part.delete()
                    return Outcome(false, step.file.name + ": وصل " + written + " بايت بدل " + step.file.bytes + ".", fetched, skipped)
                }
                var got = ""
                if (step.file.hasHash()) {
                    got = sha256(part)
                    if (!got.equals(step.file.sha256, ignoreCase = true)) {
                        part.delete()
                        return Outcome(false, step.file.name + ": البصمة مش مطابقة (" + got.take(12) + ").", fetched, skipped)
                    }
                }
                if (!part.renameTo(dest)) {
                    part.delete()
                    return Outcome(false, step.file.name + ": مش قادر أحطه في مكانه.", fetched, skipped)
                }
                /* Verified: the stamp is what keeps the next start from hashing 27 MB again. */
                TtsStamp.write(dest, step.file, got)
                fetched++
            } catch (t: Throwable) {
                /* With a resume opener the bytes on the disk are worth keeping: they are the half of
                   the file that already arrived. The next tap continues from them. */
                val kept = openAt != null && part.isFile && part.length() < step.file.bytes
                if (!kept) part.delete()
                val why = t.message ?: t.javaClass.simpleName
                return Outcome(
                    false,
                    if (kept) step.file.name + ": التنزيل وقف عند " + part.length() + " من " + step.file.bytes + " بايت (" + why + "). الجزء اتحفظ، ودوس تاني يكمّل."
                    else step.file.name + ": " + why,
                    fetched, skipped
                )
            }
        }
        return Outcome(true, TtsInstall.report(baseDir, model), fetched, skipped)
    }

    /** The same run, from Java: no progress callback, which is the only part Java cannot pass easily. */
    fun runSimple(baseDir: File, model: TtsPins.TtsModel, open: (String) -> InputStream): Outcome =
        run(baseDir, model, open)

    /** The same run with resume, for a caller that can ask the server for a byte range. */
    @JvmStatic
    fun runResumable(
        baseDir: File,
        model: TtsPins.TtsModel,
        open: (String) -> InputStream,
        openAt: (String, Long) -> InputStream
    ): Outcome = run(baseDir, model, open, openAt = openAt)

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

package com.builder.htmlapp.sufi

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * The Sufi corpus pack: one SQLite FTS5 database, shipped outside the APK like the speech model.
 *
 * Measured from the archive the corpus build produced on 2026-12-10:
 *   19 books, 20,568 passages, SQLite 3.37, normalizer ar-norm-1, stemmer light10-simplified.
 * Verification is the exact size plus the sha256 of the whole file. Nothing is "ready" until both
 * match, because a half-copied 121 MB database still opens and answers wrongly.
 */
object SufiPack {
    const val FILE = "sufi_corpus.db"
    const val BYTES = 121_659_392L
    const val SHA256 = "587079def325640b106e1c76b43e0bb2e0d82dce746a26292cf1040cefd4d3e9"
    const val BOOKS = 19
    const val PASSAGES = 20_568

    fun megabytes(): Long = BYTES / 1_000_000L
}

enum class SufiPackState { ABSENT, PARTIAL, READY, FAILED }

data class SufiPackInstall(
    val state: SufiPackState,
    val finalBytes: Long = 0L,
    val partialBytes: Long = 0L,
    val reason: String = ""
) {
    val ready: Boolean get() = state == SufiPackState.READY
    val percent: Int
        get() = if (SufiPack.BYTES <= 0L) 0 else ((maxOf(finalBytes, partialBytes) * 100) / SufiPack.BYTES).toInt().coerceIn(0, 100)
}

/**
 * Gets sufi_corpus.db onto the phone by import from the picker, the way the brain model is imported.
 *
 * The picker accepts either the database or the .gz he is handed in chat: a gzip is decompressed on
 * the way in, and the size and sha256 are then checked on the decompressed database, so the file that
 * ends up in place is always the same verified one. No network path yet; a private release asset is
 * the later update route and is not built here.
 */
class SufiPackInstaller(private val ctx: Context) {

    companion object {
        fun dir(ctx: Context): File = File(ctx.filesDir, "sufi").apply { mkdirs() }
        fun target(ctx: Context): File = File(dir(ctx), SufiPack.FILE)
        fun part(ctx: Context): File = File(dir(ctx), SufiPack.FILE + ".part")

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            val out = StringBuilder(64)
            for (b in md.digest()) out.append("%02x".format(b))
            return out.toString()
        }

        /** A gzip starts with 1f 8b; anything else is taken as the database itself. */
        fun isGzip(first: Int, second: Int): Boolean = first == 0x1f && second == 0x8b

        /** Wraps the stream in a GZIPInputStream when its magic says gzip, after putting the bytes back. */
        fun maybeGunzip(input: InputStream): InputStream {
            val buf = java.io.BufferedInputStream(input)
            buf.mark(4)
            val a = buf.read()
            val b = buf.read()
            buf.reset()
            return if (isGzip(a, b)) GZIPInputStream(buf) else buf
        }

        /**
         * Streams [input] into [out], reporting decompressed progress. Stops early if the output runs
         * past the pinned size: a wrong or corrupt file must not fill his storage.
         */
        fun copyInto(input: InputStream, out: java.io.OutputStream, onProgress: (Int) -> Unit): Long {
            val buf = ByteArray(1 shl 20)
            var written = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                written += n
                if (written > SufiPack.BYTES) break
                onProgress(((written * 100) / SufiPack.BYTES).toInt().coerceIn(0, 100))
            }
            return written
        }

        /** Size and hash of a file, or null when it is not there. */
        fun verify(file: File): Boolean =
            file.isFile && file.length() == SufiPack.BYTES &&
                sha256(file).equals(SufiPack.SHA256, ignoreCase = true)
    }

    fun state(): SufiPackInstall {
        val final = target(ctx)
        val part = part(ctx)
        if (final.isFile) {
            return if (verify(final)) SufiPackInstall(SufiPackState.READY, final.length(), 0L)
            else SufiPackInstall(SufiPackState.FAILED, final.length(), 0L, "الملف موجود بس بصمته مش متطابقة")
        }
        if (part.isFile) return SufiPackInstall(SufiPackState.PARTIAL, 0L, part.length())
        return SufiPackInstall(SufiPackState.ABSENT)
    }

    /** Copy the picked file in (decompressing a gzip), verify, then move it into place. */
    fun importFrom(uri: Uri, onProgress: (Int) -> Unit, onDone: (SufiPackInstall) -> Unit) {
        val part = part(ctx)
        try {
            if (part.exists()) part.delete()
            val raw: InputStream = ctx.contentResolver.openInputStream(uri)
                ?: return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "مش قادر أفتح الملف"))
            raw.use { opened ->
                val src = maybeGunzip(opened)
                part.outputStream().use { out ->
                    copyInto(src, out, onProgress)
                }
            }
            val size = part.length()
            if (size != SufiPack.BYTES) {
                part.delete()
                return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "الحجم غلط: $size بدل ${SufiPack.BYTES}"))
            }
            if (!sha256(part).equals(SufiPack.SHA256, ignoreCase = true)) {
                part.delete()
                return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "بصمة الملف مش متطابقة"))
            }
            val final = target(ctx)
            if (final.exists()) final.delete()
            if (!part.renameTo(final)) {
                return onDone(SufiPackInstall(SufiPackState.FAILED, reason = "مش قادر أنقل الملف لمكانه"))
            }
            onDone(state())
        } catch (t: Throwable) {
            onDone(SufiPackInstall(SufiPackState.FAILED, reason = t.message ?: "فشل النسخ"))
        }
    }
}

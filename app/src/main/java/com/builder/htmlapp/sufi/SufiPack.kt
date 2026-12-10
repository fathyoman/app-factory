package com.builder.htmlapp.sufi

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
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

    /** The compressed pack that ships inside the APK, unpacked on first launch. */
    const val GZ_ASSET = "sufi/sufi_corpus.db.gz"

    /**
     * What the packager actually puts in the APK. AAPT2 unpacks a .gz asset and stores the database
     * itself under this name (measured: 121,659,392 B deflated to 39,097,435 B, sha256 matching the
     * pin). Both names are tried at runtime, so the same code works whichever form is packaged.
     */
    const val DB_ASSET = "sufi/sufi_corpus.db"
    const val GZ_BYTES = 29_748_574L
    const val GZ_SHA256 = "53ac4f88698226019be76dab538d81dc384a32f47c26373a5108ac7b63e3dc34"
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

        /**
         * Whether the automatic unpack should start. Pure, so the rule is testable: only when the
         * pack is not already verified and nothing else is running it.
         */
        fun shouldStart(ready: Boolean, inFlight: Boolean): Boolean = !ready && !inFlight

        /** One unpack at a time per process, whatever starts it. */
        private val inFlight = AtomicBoolean(false)
        private const val PREFS = "nova_sufi_pack"
        private const val KEY_ERROR = "error"
        private const val KEY_OK = "verified_sha"

        /**
         * Fast ready check for callers that must not hash 121 MB: the file is the pinned size and a
         * completed verification recorded the pinned hash. The full hash is paid once, at install.
         */
        fun isReady(ctx: Context): Boolean {
            val final = target(ctx)
            if (!final.isFile || final.length() != SufiPack.BYTES) return false
            val ok = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_OK, "") ?: ""
            return ok.equals(SufiPack.SHA256, ignoreCase = true)
        }

        fun lastError(ctx: Context): String =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ERROR, "") ?: ""

        /**
         * Unpacks the bundled gzip into app storage, off the caller's thread.
         *
         * Atomic by construction: the bytes go to a temporary file in the same directory, are checked
         * for size and sha256, and only then renamed over the target. A half-written file can never be
         * mistaken for a ready pack, and an interrupted run leaves a .tmp that the next run overwrites.
         */
        @JvmStatic
        fun ensureInstalled(ctx: Context): SufiPackInstall {
            if (!shouldStart(readyOrMark(ctx), inFlight.get())) return stateOf(ctx)
            if (!inFlight.compareAndSet(false, true)) return stateOf(ctx)
            val app = ctx.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            try {
                val dir = dir(app)
                val tmp = File(dir, SufiPack.FILE + ".tmp")
                if (tmp.exists()) tmp.delete()
                openPackAsset(app).use { raw ->
                    val src = maybeGunzip(raw)
                    tmp.outputStream().use { out -> copyInto(src, out) { } }
                }
                if (tmp.length() != SufiPack.BYTES) {
                    tmp.delete()
                    prefs.edit().putString(KEY_ERROR, "فك الملف طلع ${tmp.length()} بايت بدل ${SufiPack.BYTES}").apply()
                    return stateOf(app)
                }
                if (!sha256(tmp).equals(SufiPack.SHA256, ignoreCase = true)) {
                    tmp.delete()
                    prefs.edit().putString(KEY_ERROR, "بصمة الفهرس بعد فك الملف مش متطابقة").apply()
                    return stateOf(app)
                }
                val final = target(app)
                if (final.exists()) final.delete()
                if (!tmp.renameTo(final)) {
                    prefs.edit().putString(KEY_ERROR, "مش قادر أحط الفهرس في مكانه").apply()
                    return stateOf(app)
                }
                prefs.edit().remove(KEY_ERROR).putString(KEY_OK, SufiPack.SHA256).apply()
                return stateOf(app)
            } catch (t: Throwable) {
                prefs.edit().putString(KEY_ERROR, t.message ?: "فشل فك الملف").apply()
                return stateOf(app)
            } finally {
                inFlight.set(false)
            }
        }

        /**
         * The bundled pack, whichever form the packager stored: the .gz as shipped, or the database
         * itself when AAPT2 has already unpacked the asset.
         */
        private fun openPackAsset(ctx: Context): InputStream =
            try { ctx.assets.open(SufiPack.GZ_ASSET) } catch (missing: java.io.IOException) { ctx.assets.open(SufiPack.DB_ASSET) }

        /** Fires [ensureInstalled] on a background thread and returns at once. Never throws. */
        @JvmStatic
        fun ensureInBackground(ctx: Context) {
            val app = ctx.applicationContext
            Thread {
                try { ensureInstalled(app) } catch (_: Throwable) { }
            }.apply { isDaemon = true; name = "nova-sufi-unpack" }.start()
        }

        /**
         * Ready, or a file already in place that passes the full hash (a build that arrived before the
         * marker existed). The full hash is paid once and then recorded.
         */
        private fun readyOrMark(ctx: Context): Boolean {
            if (isReady(ctx)) return true
            val final = target(ctx)
            if (final.isFile && verify(final)) {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_OK, SufiPack.SHA256).apply()
                return true
            }
            return false
        }

        fun stateOf(ctx: Context): SufiPackInstall {
            val final = target(ctx)
            val part = part(ctx)
            if (final.isFile) {
                return if (isReady(ctx) || verify(final)) SufiPackInstall(SufiPackState.READY, final.length(), 0L)
                else SufiPackInstall(SufiPackState.FAILED, final.length(), 0L, lastError(ctx))
            }
            if (part.isFile) return SufiPackInstall(SufiPackState.PARTIAL, 0L, part.length())
            val err = lastError(ctx)
            return if (err.isNotEmpty()) SufiPackInstall(SufiPackState.FAILED, 0L, 0L, err) else SufiPackInstall(SufiPackState.ABSENT)
        }

        /** Size and hash of a file, or null when it is not there. */
        fun verify(file: File): Boolean =
            file.isFile && file.length() == SufiPack.BYTES &&
                sha256(file).equals(SufiPack.SHA256, ignoreCase = true)
    }

    fun state(): SufiPackInstall = stateOf(ctx)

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

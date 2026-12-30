package com.builder.htmlapp.localbrain

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.builder.htmlapp.engine.HttpModelOpener
import com.builder.htmlapp.engine.ModelDownloader
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gets the pinned Gemma 4 E2B LiteRT-LM file onto the phone, into the exact path AndroidProbes loads from.
 *
 * Two ways in, in this order of usefulness:
 *  - import: the user picks the file from anywhere on the phone (storage access framework) and it is
 *    copied in, resumable, verified before it is allowed to become the model. No token, no network.
 *  - token: if the user pastes a Hugging Face token, the pinned Gemma file is fetched with Range resume.
 *    The pinned repo is not gated, so the token is not needed; the path stays for private mirrors.
 *
 * Verification is size, the pinned sha256, and ModelFileCheck (LITERTLM magic, version header,
 * header offset). The sha256 comes from the public LFS metadata of the ungated repo.
 */
class BrainModelInstall(private val ctx: Context) {

    companion object {
        private const val PREFS = "nova_brain_model"
        private const val KEY_ERROR = "error"
        private const val KEY_DOWNLOADING = "downloading"
        private const val KEY_LEGACY_PATH = "legacyIdentityPath"
        private const val KEY_LEGACY_BYTES = "legacyIdentityBytes"
        private const val KEY_LEGACY_MODIFIED = "legacyIdentityModified"
        private const val KEY_LEGACY_VALUE = "legacyIdentityValue"

        /** Exactly the file AndroidProbes loads, so the two can never drift. */
        fun target(ctx: Context): File = LocalBrain.modelFile(ctx)

        fun part(ctx: Context): File = File(target(ctx).parentFile, BrainModelPin.FILE + ".part")

        /** The previous pin's file, where the previous version left it: same folder, its own name. */
        fun legacy(ctx: Context): File = File(target(ctx).parentFile, BrainModelPin.LEGACY_FILE)



        fun dir(ctx: Context): File = target(ctx).parentFile.apply { mkdirs() }
    }

    private fun prefs() = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Legacy identity hashes can read almost a gigabyte. Cache the verdict against the file's
     * canonical path, length and modification time so statusJson does not hash it on every refresh.
     */
    private fun legacyIdentity(file: File): LegacyIdentity {
        if (!file.isFile) return LegacyIdentity.NONE
        val path = file.absolutePath
        val bytes = file.length()
        val modified = file.lastModified()
        val p = prefs()
        if (p.getString(KEY_LEGACY_PATH, null) == path &&
            p.getLong(KEY_LEGACY_BYTES, -1L) == bytes &&
            p.getLong(KEY_LEGACY_MODIFIED, -1L) == modified) {
            return try {
                LegacyIdentity.valueOf(p.getString(KEY_LEGACY_VALUE, LegacyIdentity.NONE.name) ?: LegacyIdentity.NONE.name)
            } catch (_: Throwable) { LegacyIdentity.NONE }
        }
        val value = LegacyDetect.identity(file)
        p.edit()
            .putString(KEY_LEGACY_PATH, path)
            .putLong(KEY_LEGACY_BYTES, bytes)
            .putLong(KEY_LEGACY_MODIFIED, modified)
            .putString(KEY_LEGACY_VALUE, value.name)
            .apply()
        return value
    }

    /**
     * What the system says about the current connection. No active network, or no capabilities for
     * it, counts as metered: unknown must never mean "spend his data".
     */
    fun connection(): BrainConnection {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return BrainConnection(allowed = true, metered = false, onWifi = false)
        val net = cm.activeNetwork ?: return BrainConnection(false, true, false)
        val caps = cm.getNetworkCapabilities(net) ?: return BrainConnection(false, true, false)
        val onWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return BrainConnection(BrainNetPolicy.decide(metered, onWifi) == BrainNetVerdict.ALLOW, metered, onWifi)
    }

    /** The pinned sha256, when the pin carries one. Empty pin means size and header only. */
    private fun hashOk(f: File): Boolean =
        BrainModelPin.SHA256.isEmpty() || ModelFileCheck.sha256(f).equals(BrainModelPin.SHA256, ignoreCase = true)

    /** Full legacy verification is reserved for install/diagnostic paths, never the screen refresh. */
    fun state(): BrainInstall = inspectState(legacyIdentity(legacy(ctx)))

    /**
     * Fast UI/readiness snapshot. It checks the current pinned file's header and reuses a cached
     * legacy verdict; if the old multi-gigabyte file has not been hashed before, it is reported as
     * unverified rather than hashing it on the WebView/status thread.
     */
    fun stateForUi(): BrainInstall = inspectState(legacyIdentityForUi(legacy(ctx)))

    private fun inspectState(legacyIdentity: LegacyIdentity): BrainInstall {
        val final = target(ctx)
        val part = part(ctx)
        val check = if (final.isFile) ModelFileCheck.check(final) else null
        val legacyFile = legacy(ctx)
        val legacyBytes = if (legacyFile.isFile) legacyFile.length() else 0L
        val legacyHere = legacyIdentity != LegacyIdentity.NONE
        return BrainInstaller.inspect(
            configured = true,
            finalBytes = if (final.isFile) final.length() else 0L,
            partialBytes = if (part.isFile) part.length() else 0L,
            check = check,
            downloading = prefs().getBoolean(KEY_DOWNLOADING, false),
            lastError = prefs().getString(KEY_ERROR, "") ?: "",
            legacyBytes = if (legacyHere) legacyBytes else 0L,
            legacyVerified = legacyIdentity == LegacyIdentity.KNOWN,
            legacyIdentity = legacyIdentity
        )
    }

    private fun legacyIdentityForUi(file: File): LegacyIdentity {
        if (!file.isFile) return LegacyIdentity.NONE
        val path = file.absolutePath
        val bytes = file.length()
        val modified = file.lastModified()
        val p = prefs()
        if (p.getString(KEY_LEGACY_PATH, null) == path &&
            p.getLong(KEY_LEGACY_BYTES, -1L) == bytes &&
            p.getLong(KEY_LEGACY_MODIFIED, -1L) == modified) {
            return try {
                LegacyIdentity.valueOf(p.getString(KEY_LEGACY_VALUE, LegacyIdentity.NONE.name) ?: LegacyIdentity.NONE.name)
            } catch (_: Throwable) { LegacyIdentity.UNKNOWN }
        }
        return if (ModelFileCheck.check(file).ok) LegacyIdentity.UNKNOWN else LegacyIdentity.FAILED
    }

    fun clearError() = prefs().edit().remove(KEY_ERROR).apply()

    /** Copy a file the user picked. Never reports ready until the copied bytes verify. */
    fun importFrom(uri: Uri, onProgress: (Int) -> Unit, onDone: (BrainInstall) -> Unit) {
        clearError()
        val part = part(ctx)
        try {
            val total = BrainModelPin.BYTES
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                part.parentFile?.mkdirs()
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            } ?: throw java.io.IOException("مش قادر أقرا الملف المختار")
            finishPart(onDone)
        } catch (t: Throwable) {
            prefs().edit().putString(KEY_ERROR, t.message ?: t.javaClass.simpleName).apply()
            onDone(stateForUi())
        }
    }

    /** Move the verified part into place, or leave it as a part with the reason. */
    private fun finishPart(onDone: (BrainInstall) -> Unit) {
        val part = part(ctx)
        val final = target(ctx)
        if (!part.isFile) {
            prefs().edit().putString(KEY_ERROR, "مفيش ملف جزء أنزله").apply()
            onDone(stateForUi()); return
        }
        val size = part.length()
        if (!BrainModelPin.sizeMatches(size)) {
            prefs().edit().putString(KEY_ERROR, "الحجم غلط: $size بدل ${BrainModelPin.BYTES}").apply()
            onDone(state()); return
        }
        if (final.exists()) final.delete()
        if (!part.renameTo(final)) {
            prefs().edit().putString(KEY_ERROR, "مش قادر أنقل الملف لمكانه").apply()
            onDone(state()); return
        }
        val check = ModelFileCheck.check(final)
        if (!check.ok) {
            prefs().edit().putString(KEY_ERROR, check.reason).apply()
            if (final.exists()) final.delete()
            onDone(state()); return
        }
        if (!hashOk(final)) {
            prefs().edit().putString(KEY_ERROR, "بصمة الملف مش متطابقة").apply()
            if (final.exists()) final.delete()
            onDone(state()); return
        }
        prefs().edit().remove(KEY_ERROR).apply()
        onDone(state())
    }

    /**
     * Fetch the pinned file over the network. The token is optional: the pinned repo is not gated,
     * so an empty token means no Authorization header at all.
     *
     * The foreground service checks the network policy before calling this method. This method
     * then resumes from the current .part offset and verifies the pinned file before accepting it.
     */
    fun download(
        token: String,
        onProgress: (Int) -> Unit,
        onDone: (BrainInstall) -> Unit,
        cancelled: () -> Boolean = { false }
    ) {
        /* على الداتا مفيش منع: تحذير في السجل وبنكمّل. (فتحي، ٢٤ ديسمبر: التنزيل يشتغل على الداتا.) */
        val net = connection()
        if (net.metered && !net.onWifi) {
            prefs().edit().putString(KEY_ERROR, BrainNetPolicy.refusal(BrainModelPin.BYTES)).apply()
        }
        val t = token.trim()
        clearError()
        prefs().edit().putBoolean(KEY_DOWNLOADING, true).apply()
        try {
            val part = part(ctx)
            val resumeFrom = if (part.isFile) part.length() else 0L
            val result = ModelDownloader.download(
                confirmed = true,
                dest = target(ctx), // the downloader writes target + ".part" itself
                open = { url -> openAuth(url, 0L, t) },
                openAt = { url, offset -> openAuth(url, offset, t) },
                freeBytes = { dir(ctx).usableSpace },
                url = BrainModelPin.url(),
                size = BrainModelPin.BYTES,
                sha256 = "",
                onProgress = { written -> onProgress(((written * 100) / BrainModelPin.BYTES).toInt().coerceIn(0, 100)) },
                resumeFrom = resumeFrom,
                cancelled = cancelled,
                verify = { candidate -> BrainModelPin.sizeMatches(candidate.length()) && ModelFileCheck.check(candidate).ok && hashOk(candidate) }
            )
            prefs().edit().putBoolean(KEY_DOWNLOADING, false).apply()
            when (result) {
                // On Done the file is already at the target path and already verified.
                ModelDownloader.Result.Done -> { clearError(); onDone(state()) }
                is ModelDownloader.Result.Refused -> {
                    prefs().edit().putString(KEY_ERROR, result.reason).apply(); onDone(state())
                }
                is ModelDownloader.Result.Failed -> {
                    prefs().edit().putString(KEY_ERROR, result.reason).apply(); onDone(state())
                }
            }
        } catch (t2: Throwable) {
            prefs().edit().putBoolean(KEY_DOWNLOADING, false).putString(KEY_ERROR, t2.message ?: "فشل التنزيل").apply()
            onDone(state())
        }
    }

    private fun openAuth(url: String, from: Long, token: String): InputStream {
        var current = url
        for (hop in 0..5) {
            val u = URL(current)
            if (u.protocol != "https" || !HttpModelOpener.hostAllowed(u.host)) throw java.io.IOException("host not allowed")
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Nova")
            if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer " + token)
            if (from > 0L) c.setRequestProperty("Range", "bytes=" + from + "-")
            val code = c.responseCode
            if (code == 401 || code == 403) {
                c.disconnect()
                throw java.io.IOException(if (token.isEmpty()) "الرابط رفض الطلب ($code)" else "التوكن مرفوض ($code)")
            }
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw java.io.IOException("redirect without location")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                continue
            }
            if (code != 200 && code != 206) {
                c.disconnect()
                throw java.io.IOException("HTTP $code")
            }
            if (from > 0L && code == 200) {
                c.disconnect()
                throw ModelDownloader.RangeIgnored()
            }
            return c.inputStream
        }
        throw java.io.IOException("too many redirects")
    }
}

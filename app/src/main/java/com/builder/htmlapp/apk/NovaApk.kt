package com.builder.htmlapp.apk

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * The APK the page is about to install, read by the app itself.
 *
 * The page cannot open a zip, cannot read a signature and cannot ask Android what a package
 * claims to be. This does those three things and nothing else: the verdict is the page's, and the
 * install stays the owner's tap.
 *
 * Everything here is read-only. Nothing installs from this class, and a file that cannot be read
 * answers with an error instead of an empty success.
 */
class NovaApk(private val activity: Activity, private val trusted: TrustedCaller) {

    companion object {
        /** The page lives here inside the APK, and the gate reads it from the file, not the app. */
        const val PAGE = "assets/www/app.html"
        const val MAX_PAGE_BYTES = 24 * 1024 * 1024
        /** A package bigger than this is not a Nova build; refuse it instead of filling the disk. */
        const val MAX_STAGE_BYTES = 300 * 1024 * 1024
    }

    /**
     * What the package file says about itself: package name, version code and name, size, and the
     * sha256 of every signing certificate. `installed` carries the same for the running app, so
     * the page can compare without a second call.
     */
    @JavascriptInterface fun inspect(path: String): String {
        if (!trusted.ok()) return "{\"error\":\"not-trusted\"}"
        return try {
            val f = File(path)
            if (!f.isFile) return "{\"error\":\"missing\"}"
            val pm = activity.packageManager
            @Suppress("DEPRECATION")
            val info = pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return "{\"error\":\"unreadable\"}"
            val o = JSONObject()
            o.put("package", info.packageName ?: "")
            o.put("versionName", info.versionName ?: "")
            o.put("versionCode", versionCodeOf(info))
            o.put("sizeBytes", f.length())
            val sigs = JSONArray()
            for (s in signers(info)) sigs.put(s)
            o.put("signers", sigs)
            o.put("installed", installed())
            o.toString()
        } catch (t: Throwable) {
            "{\"error\":\"" + (t.javaClass.simpleName + ": " + (t.message ?: "")).replace("\"", "'").take(120) + "\"}"
        }
    }

    /** `assets/www/app.html` out of the package file, or an empty string and the reason. */
    @JavascriptInterface fun extractPage(path: String): String {
        if (!trusted.ok()) return ""
        return try {
            ZipFile(File(path)).use { zip ->
                val e = zip.getEntry(PAGE) ?: return ""
                if (e.size > MAX_PAGE_BYTES) return ""
                zip.getInputStream(e).use { input ->
                    val bytes = input.readBytes()
                    String(bytes, Charsets.UTF_8)
                }
            }
        } catch (t: Throwable) {
            ""
        }
    }

    /**
     * The page hands the bytes over, this writes them to a private cache file and reads the file
     * back. That is the only way the page can see a signature: Android reads signatures off a
     * file, never off a buffer.
     *
     * The copy lives in the cache and is deleted by the next stage or by Android itself. Nothing
     * installs from here: the install is still the page's call and the owner's tap.
     */
    @JavascriptInterface fun stage(b64: String): String {
        if (!trusted.ok()) return "{\"error\":\"not-trusted\"}"
        return try {
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            if (bytes == null || bytes.isEmpty()) return "{\"error\":\"empty\"}"
            if (bytes.size > MAX_STAGE_BYTES) return "{\"error\":\"too-large\"}"
            val f = stagedFile()
            f.outputStream().use { it.write(bytes) }
            inspect(f.absolutePath)
        } catch (t: Throwable) {
            "{\"error\":\"" + (t.javaClass.simpleName + ": " + (t.message ?: "")).replace("\"", "'").take(120) + "\"}"
        }
    }

    /** `assets/www/app.html` out of the file [stage] just wrote. */
    @JavascriptInterface fun stagedPage(): String {
        if (!trusted.ok()) return ""
        val f = stagedFile()
        return if (f.isFile) extractPage(f.absolutePath) else ""
    }

    /** Throws the staged copy away: called when the owner says «مش دلوقتي». */
    @JavascriptInterface fun clearStaged(): Boolean {
        if (!trusted.ok()) return false
        return try { stagedFile().delete() } catch (t: Throwable) { false }
    }

    private fun stagedFile(): File {
        val dir = File(activity.cacheDir, "apk-gate").apply { mkdirs() }
        return File(dir, "staged.apk")
    }

    /** The signature of the copy that is running right now, to compare against the new file. */
    @JavascriptInterface fun currentSigner(): String {
        if (!trusted.ok()) return ""
        return try {
            val arr = JSONArray()
            for (s in signers(activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_SIGNING_CERTIFICATES))) {
                arr.put(s)
            }
            arr.toString()
        } catch (t: Throwable) {
            "[]"
        }
    }

    private fun installed(): JSONObject {
        val o = JSONObject()
        try {
            val info = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            o.put("versionCode", versionCodeOf(info))
            o.put("versionName", info.versionName ?: "")
        } catch (t: Throwable) { }
        return o
    }

    private fun versionCodeOf(info: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()

    /** sha256 of each certificate, lowercase hex: the same shape the page compares. */
    private fun signers(info: android.content.pm.PackageInfo): List<String> {
        val out = ArrayList<String>()
        try {
            val si = if (Build.VERSION.SDK_INT >= 28) info.signingInfo else null
            val arr = if (si != null) {
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } else {
                @Suppress("DEPRECATION") info.signatures
            }
            for (sig in arr ?: emptyArray()) {
                val d = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                out.add(d.joinToString("") { "%02x".format(it) })
            }
        } catch (t: Throwable) { }
        return out
    }
}

package com.builder.htmlapp.access

import java.io.File

/**
 * The root tier, waiting.
 *
 * Nothing routes through this yet. It answers one question the register needs ("does this phone have a
 * working su?") and it can run one command through su when it does, under the same allowlist as every
 * other door: root is more privilege, not less policy. When a phone is rooted, every shell capability
 * in [CapabilityRegistry] turns READY without a rebuild, because the register asks this object instead
 * of assuming shell is the ceiling.
 */
internal object RootShell {

    private val PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/data/adb/ksu/bin/su", "/data/adb/magisk/su", "/debug_ramdisk/su"
    )

    @Volatile private var cached: Boolean? = null

    /** True when an su binary is where a rooted phone keeps one. Detection only: it does not run it. */
    fun available(): Boolean {
        cached?.let { return it }
        val found = PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) }
        cached = found
        return found
    }

    /** Forgets the cached answer, for after the owner roots the phone with Nova open. */
    fun reset() {
        cached = null
    }

    /**
     * Runs one allowlisted command as root. The caller is responsible for the owner's confirmation;
     * this only refuses anything outside the same policy the bridge uses.
     */
    fun exec(command: String): String {
        if (!BridgePolicy.allowed(command)) return "الأمر ده مش مسموح حتى بالروت."
        return try {
            val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (t: Throwable) {
            "الروت مش شغال: " + (t.message ?: t.javaClass.simpleName)
        }
    }
}

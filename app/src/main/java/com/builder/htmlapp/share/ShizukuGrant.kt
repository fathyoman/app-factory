package com.builder.htmlapp.share

import android.content.Context

/**
 * Optional setup shortcut: when Shizuku is running and Fa granted it, the runtime
 * permissions are granted from the shell in one step, so he taps through setup once.
 *
 * Shizuku is not a requirement. Everything here is reflection: the Shizuku classes are
 * only there when the app depends on them (see README), and every call fails closed to
 * "no Shizuku", where the normal permission dialog takes over.
 */
object ShizukuGrant {

    private const val API_CLASS = "moe.shizuku.api.Shizuku"
    private const val SERVICE_CLASS = "moe.shizuku.api.ShizukuService"

    fun available(): Boolean = try {
        val cls = Class.forName(API_CLASS)
        val ping = cls.getMethod("pingBinder").invoke(null) as? Boolean ?: false
        ping
    } catch (_: Throwable) {
        false
    }

    /** True when Shizuku itself has been allowed to run commands for this app. */
    fun permitted(): Boolean = try {
        val cls = Class.forName(API_CLASS)
        val check = cls.getMethod("checkSelfPermission").invoke(null) as? Boolean ?: false
        check
    } catch (_: Throwable) {
        false
    }

    fun requestPermission(requestCode: Int): Boolean = try {
        val cls = Class.forName(API_CLASS)
        cls.getMethod("requestPermission", Int::class.javaPrimitiveType).invoke(null, requestCode)
        true
    } catch (_: Throwable) {
        false
    }

    fun grantRuntimePermission(pkg: String, permission: String): Boolean =
        shell("pm", "grant", pkg, permission)

    /** SYSTEM_ALERT_WINDOW is an app-op, not a runtime permission, so it needs appops. */
    fun allowOverlay(pkg: String): Boolean =
        shell("appops", "set", pkg, "SYSTEM_ALERT_WINDOW", "allow")

    private fun shell(vararg cmd: String): Boolean {
        val output = try {
            val cls = try {
                Class.forName(API_CLASS)
            } catch (_: Throwable) {
                Class.forName(SERVICE_CLASS)
            }
            val method = cls.getMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            val process = method.invoke(null, cmd, null, null) as? Process ?: return false
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            text
        } catch (_: Throwable) {
            return false
        }
        return !output.contains("Exception") && !output.contains("Error")
    }
}

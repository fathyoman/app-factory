package com.builder.htmlapp.shizuku

import org.json.JSONArray
import org.json.JSONObject

/**
 * The private line protocol of the app_process fallback, and the launcher that starts it.
 *
 * This path exists for the phones where binding the user service fails: some OEM ROMs kill the fork
 * Shizuku makes, or their SELinux policy refuses it. Shizuku's own `newProcess` still works there,
 * so the same service class is started by hand through `app_process` and asked over stdin/stdout.
 *
 * Two properties are deliberate:
 *  - arguments stay an array the whole way. The command is never flattened into a string and never
 *    evaluated by a shell, so a file name with a space or a quote cannot become a second command;
 *  - the only thing that enters the launcher is the APK path, quoted once, and it is the path this
 *    app was installed at. Everything else travels in the JSON lines.
 */
internal object NovaCompatProtocol {

    const val MAIN_CLASS = "com.builder.htmlapp.shizuku.NovaCompatMain"
    const val PROTOCOL = 1

    /** The command Shizuku runs: our main class, with this APK on the classpath. */
    fun launcherCommand(apkPath: String): Array<String> {
        val quoted = "'" + apkPath.replace("'", "'\\''") + "'"
        return arrayOf(
            "/system/bin/sh",
            "-c",
            "export CLASSPATH=$quoted; exec /system/bin/app_process /system/bin $MAIN_CLASS",
        )
    }

    /** The first line the runner writes: who it is and which protocol it speaks. */
    fun hello(uid: Int): String = JSONObject()
        .put("id", 0L)
        .put("uid", uid)
        .put("protocol", PROTOCOL)
        .toString()

    fun request(
        id: Long,
        op: String,
        argv: List<String> = emptyList(),
        env: List<String>? = null,
        dir: String? = null,
        maxBytes: Int = 64_000,
        timeoutMs: Int = 30_000,
        logPath: String? = null,
        pid: Int = -1,
    ): String {
        val json = JSONObject()
            .put("id", id)
            .put("op", op)
            .put("argv", JSONArray(argv))
            .put("max", maxBytes)
            .put("timeout", timeoutMs)
            .put("pid", pid)
        if (env != null) json.put("env", JSONArray(env))
        if (dir != null) json.put("dir", dir)
        if (logPath != null) json.put("log", logPath)
        return json.toString()
    }

    fun reply(id: Long, result: String, error: String? = null): String {
        val json = JSONObject().put("id", id).put("result", result)
        if (error != null) json.put("error", error)
        return json.toString()
    }

    /** A line that is not JSON, or has no id, is dropped instead of failing the whole runner. */
    fun parse(line: String): JSONObject? = try {
        val json = JSONObject(line)
        if (json.has("id")) json else null
    } catch (t: Throwable) {
        null
    }

    fun strings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) out.add(array.optString(i))
        return out
    }
}

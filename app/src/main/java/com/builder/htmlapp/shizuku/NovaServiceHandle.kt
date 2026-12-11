package com.builder.htmlapp.shizuku

/**
 * One live runner, with the five calls the AIDL declares. Two things implement it: the binder Shizuku
 * hands back, and the app_process fallback that speaks the same five calls over a pipe. Everything
 * above this line is written against this interface, so nothing above it knows which one answered.
 *
 * The methods may throw: a binder that dies throws, and so does a fallback whose pipe closed. The
 * engine turns that into a [FailureCode], so callers get a code instead of a stack trace.
 */
internal interface NovaServiceHandle {
    fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String
    fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int
    fun killProcess(pid: Int): Boolean
    fun uid(): Int
    fun cancel(): Int
}

/** The fallback owns a child process instead of a binder, so it also has to say when it is gone. */
internal interface CompatTransport : NovaServiceHandle {
    val alive: Boolean
    fun close()
}

/** Why the fallback could not be brought up, kept as the code it belongs to. */
internal class CompatStartException(val code: FailureCode, val detail: String) : IllegalStateException(detail)

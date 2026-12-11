package com.builder.htmlapp.shizuku

import androidx.annotation.Keep
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The entry point of the app_process fallback: the class Shizuku starts as
 * `app_process /system/bin com.builder.htmlapp.shizuku.NovaCompatMain`.
 *
 * It is the same [NovaUserService] answering the same five calls, reached over a pipe instead of a
 * binder. That is all this file is: read a line, run the call on a worker, write the answer. The
 * worker pool is why a long command does not block the `cancel` and `kill` lines behind it.
 *
 * [Keep] on the object and on main: nothing in the app calls this, so R8 would otherwise strip it,
 * and the class name in [NovaCompatProtocol.MAIN_CLASS] would point at nothing.
 */
@Keep
object NovaCompatMain {

    @Keep
    @JvmStatic
    fun main(args: Array<String>) {
        val service = NovaUserService()
        val out = System.out.bufferedWriter()
        val workers = Executors.newCachedThreadPool { task -> Thread(task, "nova-compat-cmd").apply { isDaemon = true } }

        fun reply(text: String) {
            synchronized(out) {
                out.write(text)
                out.newLine()
                out.flush()
            }
        }

        reply(NovaCompatProtocol.hello(service.currentUid()))
        try {
            System.`in`.bufferedReader().use { input ->
                while (true) {
                    val line = input.readLine() ?: break
                    val request = NovaCompatProtocol.parse(line) ?: continue
                    val op = request.optString("op")
                    if (op == "close") break
                    val id = request.optLong("id", -1L)
                    val argv = NovaCompatProtocol.strings(request.optJSONArray("argv")).toTypedArray()
                    val env = request.optJSONArray("env")?.let { NovaCompatProtocol.strings(it).toTypedArray() }
                    val dir = if (request.has("dir")) request.optString("dir") else null
                    val maxBytes = request.optInt("max", 64_000)
                    val timeoutMs = request.optInt("timeout", 30_000)
                    val logPath = request.optString("log")
                    val pid = request.optInt("pid", -1)
                    workers.execute {
                        val answer = try {
                            when (op) {
                                "exec" -> NovaCompatProtocol.reply(id, service.exec(argv, env, dir, maxBytes, timeoutMs))
                                "spawn" -> NovaCompatProtocol.reply(id, service.spawnDetached(argv, env, dir, logPath).toString())
                                "kill" -> NovaCompatProtocol.reply(id, service.killProcess(pid).toString())
                                "uid" -> NovaCompatProtocol.reply(id, service.currentUid().toString())
                                "cancel" -> NovaCompatProtocol.reply(id, service.cancel().toString())
                                else -> NovaCompatProtocol.reply(id, "", "unknown op " + op)
                            }
                        } catch (t: Throwable) {
                            NovaCompatProtocol.reply(id, "", t.javaClass.simpleName + ": " + (t.message ?: ""))
                        }
                        reply(answer)
                    }
                }
            }
        } finally {
            workers.shutdownNow()
            runCatching { workers.awaitTermination(2, TimeUnit.SECONDS) }
        }
    }
}

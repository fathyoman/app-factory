package com.builder.htmlapp.shizuku

import android.content.Context
import java.io.BufferedReader
import java.io.BufferedWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The app_process fallback, seen from the app side: one child process, one request per line, one
 * answer per line, and an identity check before it is trusted.
 *
 * The identity check is the part that matters. The runner reports the uid it started with, that uid
 * has to be the one Shizuku itself runs commands as (2000 shell, or 0 for a rooted Shizuku), and then
 * the runner is asked to run `id -u` and must print the same number back. A runner that started as
 * the app's own uid would answer every command with a permission denial, and pretending it works is
 * worse than reporting the code for it.
 */
internal class NovaCompatRunner private constructor(
    private val process: Process,
    private val reader: BufferedReader,
    private val writer: BufferedWriter,
) : CompatTransport {

    private class Slot {
        @Volatile private var line: String? = null
        private val done = CountDownLatch(1)

        fun complete(value: String) {
            line = value
            done.countDown()
        }

        fun await(ms: Long): String? {
            done.await(ms, TimeUnit.MILLISECONDS)
            return line
        }
    }

    private val ids = AtomicLong(1)
    private val slots = ConcurrentHashMap<Long, Slot>()
    private val hello = Slot()

    @Volatile private var runnerUid = -1
    @Volatile private var closed = false

    init {
        val readerThread = Thread {
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    val json = NovaCompatProtocol.parse(line) ?: continue
                    val id = json.optLong("id", -1L)
                    if (id == 0L) hello.complete(line) else slots.remove(id)?.complete(line)
                }
            } catch (t: Throwable) {
            } finally {
                closed = true
                hello.complete("")
                val waiting = slots.values.toList()
                slots.clear()
                waiting.forEach { it.complete("") }
            }
        }
        readerThread.isDaemon = true
        readerThread.name = "nova-compat-read"
        readerThread.start()
    }

    override val alive: Boolean
        get() = !closed && try {
            process.exitValue()
            false
        } catch (e: IllegalThreadStateException) {
            true
        } catch (t: Throwable) {
            false
        }

    override fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String =
        request("exec", argv.toList(), env?.toList(), dir, maxBytes, timeoutMs, null, -1)

    override fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int =
        request("spawn", argv.toList(), env?.toList(), dir, 0, 30_000, logPath, -1).toIntOrNull() ?: -1

    override fun killProcess(pid: Int): Boolean =
        request("kill", emptyList(), null, null, 0, 5_000, null, pid) == "true"

    override fun uid(): Int = runnerUid

    override fun cancel(): Int = request("cancel", emptyList(), null, null, 0, 5_000, null, -1).toIntOrNull() ?: 0

    override fun close() {
        if (closed) {
            runCatching { process.destroy() }
            return
        }
        closed = true
        runCatching { synchronized(writer) { writer.write(NovaCompatProtocol.request(0L, "close")); writer.newLine(); writer.flush() } }
        runCatching { writer.close() }
        runCatching { reader.close() }
        runCatching { process.waitFor(500, TimeUnit.MILLISECONDS) }
        runCatching { process.destroy() }
    }

    private fun request(
        op: String,
        argv: List<String>,
        env: List<String>?,
        dir: String?,
        maxBytes: Int,
        timeoutMs: Int,
        logPath: String?,
        pid: Int,
    ): String {
        if (closed) throw IllegalStateException("the fallback runner is gone")
        val id = ids.incrementAndGet()
        val slot = Slot()
        slots[id] = slot
        val line = NovaCompatProtocol.request(id, op, argv, env, dir, maxBytes, timeoutMs, logPath, pid)
        synchronized(writer) {
            writer.write(line)
            writer.newLine()
            writer.flush()
        }
        val answer = slot.await(timeoutMs.toLong() + WAIT_MARGIN_MS)
        slots.remove(id)
        if (answer == null) throw IllegalStateException("the fallback runner did not answer " + op)
        if (answer.isEmpty()) throw IllegalStateException("the fallback runner disconnected")
        val json = NovaCompatProtocol.parse(answer) ?: throw IllegalStateException("the fallback answer was not JSON")
        val error = json.optString("error")
        if (error.isNotEmpty()) throw IllegalStateException(error)
        return json.optString("result")
    }

    /** Reads the hello, checks the uid against Shizuku, then proves it by running `id -u`. */
    private fun handshake(api: ShizukuApi) {
        val line = hello.await(HELLO_TIMEOUT_MS)
        if (line.isNullOrEmpty()) throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "the runner never said hello")
        val json = NovaCompatProtocol.parse(line)
            ?: throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "the hello was not JSON")
        if (json.optInt("protocol", -1) != NovaCompatProtocol.PROTOCOL) {
            throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "protocol " + json.optInt("protocol", -1))
        }
        val reported = json.optInt("uid", -1)
        if (reported != 0 && reported != 2000) {
            throw CompatStartException(FailureCode.BOOTSTRAP_IDENTITY, "the runner started as uid " + reported)
        }
        val server = api.serverUid()
        if (server > 0 && reported != server) {
            throw CompatStartException(FailureCode.BOOTSTRAP_IDENTITY, "runner uid " + reported + ", Shizuku uid " + server)
        }
        val echoed = ExecOutput.parse(exec(arrayOf("/system/bin/id", "-u"), null, null, 4096, 3_000))
        if (!echoed.ok || echoed.text.trim() != reported.toString()) {
            throw CompatStartException(FailureCode.BOOTSTRAP_IDENTITY, "id -u said " + echoed.text.trim())
        }
        runnerUid = reported
    }

    companion object {
        private const val HELLO_TIMEOUT_MS = 10_000L
        private const val WAIT_MARGIN_MS = 5_000L

        /** Starts the runner through Shizuku.newProcess and refuses to return until it is verified. */
        fun start(context: Context, api: ShizukuApi): CompatTransport? {
            val apk = try {
                context.applicationInfo.sourceDir
            } catch (t: Throwable) {
                null
            } ?: throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "no APK path")
            val launched = api.newProcess(NovaCompatProtocol.launcherCommand(apk))
                ?: throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "Shizuku.newProcess returned nothing")
            val process = launched as? Process
                ?: throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "newProcess returned " + launched.javaClass.simpleName)
            val runner = try {
                NovaCompatRunner(process, process.inputStream.bufferedReader(), process.outputStream.bufferedWriter())
            } catch (t: Throwable) {
                runCatching { process.destroy() }
                throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, "no pipes: " + (t.message ?: t.javaClass.simpleName))
            }
            return try {
                runner.handshake(api)
                runner
            } catch (e: CompatStartException) {
                runner.close()
                throw e
            } catch (t: Throwable) {
                runner.close()
                throw CompatStartException(FailureCode.BOOTSTRAP_FAILED, t.message ?: t.javaClass.simpleName)
            }
        }
    }
}

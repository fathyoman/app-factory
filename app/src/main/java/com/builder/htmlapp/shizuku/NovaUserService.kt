package com.builder.htmlapp.shizuku

import android.content.Context
import android.system.Os
import android.system.OsConstants
import androidx.annotation.Keep
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The IAetherService equivalent for Nova: the implementation Shizuku loads into the process it forks
 * for this app, where every call runs with the shell uid (2000), or root when Shizuku itself was
 * started by a root manager.
 *
 * Shizuku finds this class by name and calls a constructor reflectively, so the class and both
 * constructors are [Keep]: the no-arg one is what Shizuku API 12 asks for, the Context one is what
 * API 13 asks for, and without @Keep R8 would strip a class that nothing in the app instantiates.
 *
 * What each command gets, and why:
 *  - its own session through setsid, so the whole tree can be killed by process group and a command
 *    that daemonises cannot outlive its deadline;
 *  - a bounded output buffer, so a command that prints megabytes cannot exhaust the binder;
 *  - a deadline enforced from here, not by the caller, so a client that is killed still leaves no
 *    running command behind;
 *  - stdout and stderr in one stream, in the order the command wrote them, because Nova's callers
 *    read one string and a split would let them mistake a stderr line for a result.
 */
@Keep
class NovaUserService() : INovaUserService.Stub() {

    @Keep
    constructor(context: Context?) : this()

    private val lock = Any()

    /** The threads inside exec() right now, so cancel() interrupts exactly those. */
    private val active = ConcurrentHashMap.newKeySet<Thread>()

    /** Start time (field 22 of /proc/<pid>/stat) per pid we spawned, to never kill a reused pid. */
    private val pidStart = ConcurrentHashMap<Int, String>()

    override fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
        if (argv.isEmpty()) return ExecOutput.format(ExecOutput.LAUNCH_FAILED, false, "no argv")
        val thread = Thread.currentThread()
        synchronized(lock) { active.add(thread) }
        return try {
            run(argv, env, dir, maxBytes, timeoutMs)
        } catch (e: InterruptedException) {
            ExecOutput.format(ExecOutput.CANCELLED_EXIT, false, "cancelled")
        } finally {
            active.remove(thread)
            // The interrupt was for this command, not for the binder thread that ran it next.
            Thread.interrupted()
        }
    }

    override fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int {
        if (argv.isEmpty()) return -1
        return try {
            val builder = ProcessBuilder(*wrap(argv))
            dir?.let { builder.directory(File(it)) }
            env?.let { merge(builder.environment(), it) }
            val log = File(logPath)
            log.parentFile?.mkdirs()
            log.createNewFile()
            builder.redirectErrorStream(true)
            builder.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            val process = builder.start()
            val pid = pidOf(process)
            if (pid > 1) startOf(pid)?.let { pidStart[pid] = it }
            pid
        } catch (t: Throwable) {
            -1
        }
    }

    override fun killProcess(pid: Int): Boolean {
        if (pid <= 1) return false
        return try {
            val expected = pidStart.remove(pid) ?: return false
            val current = startOf(pid)
            // The pid exists but is a different process now: it is not ours to kill.
            if (current != null && current != expected) return false
            killGroup(pid)
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun getUid(): Int = currentUid()

    /** Same answer as [getUid], for the bootstrap runner that cannot call a Java-style getter cleanly. */
    internal fun currentUid(): Int = android.os.Process.myUid()

    override fun cancel(): Int {
        val running = synchronized(lock) { active.toList() }
        running.forEach { it.interrupt() }
        return running.size
    }

    override fun destroy() {
        System.exit(0)
    }

    private fun run(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
        val builder = ProcessBuilder(*wrap(argv))
        dir?.let { builder.directory(File(it)) }
        env?.let { merge(builder.environment(), it) }
        builder.redirectErrorStream(true)
        val process = try {
            builder.start()
        } catch (t: Throwable) {
            return ExecOutput.format(ExecOutput.LAUNCH_FAILED, false, "launch failed: " + (t.message ?: t.javaClass.simpleName))
        }

        val cap = maxBytes.coerceIn(1024, 512_000)
        val sink = StringBuilder()
        val reader = Thread { drain(process.inputStream, sink, cap) }
        reader.isDaemon = true
        reader.start()

        val pid = pidOf(process)
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(1)
        var exit = ExecOutput.LAUNCH_FAILED
        var timedOut = false
        try {
            while (true) {
                if (process.waitFor(50, TimeUnit.MILLISECONDS)) {
                    exit = process.exitValue()
                    break
                }
                if (System.currentTimeMillis() > deadline) {
                    timedOut = true
                    break
                }
            }
        } catch (e: InterruptedException) {
            if (pid > 1) killGroup(pid)
            process.destroyForcibly()
            throw e
        }

        if (pid > 1) {
            if (timedOut) process.destroyForcibly()
            // A finished command can still have left children in its group; the group is ours.
            killGroup(pid)
        }
        runCatching { reader.join(300) }
        val text = synchronized(sink) { sink.toString() }
        return ExecOutput.format(exit, timedOut, text)
    }

    private fun drain(stream: InputStream, into: StringBuilder, cap: Int) {
        try {
            stream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val read = reader.read(buffer)
                    if (read <= 0) break
                    synchronized(into) {
                        if (into.length < cap) into.append(buffer, 0, minOf(read, cap - into.length))
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Runs the command in its own session so the whole tree shares one process group id. Without
     * setsid a command that forks would leave children in a group the service does not know about.
     */
    private fun wrap(argv: Array<String>): Array<String> {
        if (!File(SETSID).exists()) return argv
        val shell = if (File(SHELL).exists()) SHELL else "sh"
        return arrayOf(SETSID, shell, "-c", "exec \"\$@\"", "sh", *argv)
    }

    private fun merge(target: MutableMap<String, String>, entries: Array<String>) {
        for (entry in entries) {
            val split = entry.indexOf('=')
            if (split > 0) target[entry.substring(0, split)] = entry.substring(split + 1)
        }
    }

    private fun killGroup(pid: Int) {
        if (pid <= 1) return
        runCatching { Os.kill(-pid, OsConstants.SIGKILL) }
        runCatching { Os.kill(pid, OsConstants.SIGKILL) }
        runCatching {
            val children = Runtime.getRuntime().exec(arrayOf(PKILL, "-9", "-P", pid.toString()))
            children.waitFor(200, TimeUnit.MILLISECONDS)
        }
    }

    /** Field 22 of /proc/<pid>/stat: the start time, which tells a pid apart from a later process. */
    private fun startOf(pid: Int): String? = try {
        val stat = File("/proc/$pid/stat").readText()
        stat.substringAfterLast(") ").split(' ').getOrNull(19)
    } catch (t: Throwable) {
        null
    }

    /** java.lang.ProcessImpl keeps the pid in a private field; there is no public pid() below API 33. */
    private fun pidOf(process: Process): Int = try {
        val field = process.javaClass.getDeclaredField("pid")
        field.isAccessible = true
        field.getInt(process)
    } catch (t: Throwable) {
        -1
    }

    private companion object {
        const val SETSID = "/system/bin/setsid"
        const val SHELL = "/system/bin/sh"
        const val PKILL = "/system/bin/pkill"
    }
}

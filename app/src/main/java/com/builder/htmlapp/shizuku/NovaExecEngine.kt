package com.builder.htmlapp.shizuku

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Which door the command actually went through, as the diagnostics line reports it. */
internal enum class ExecPath { NONE, USER_SERVICE, BOOTSTRAP }

/** Where the layer stands right now. */
internal enum class ExecState { IDLE, BINDING, READY, FAILED }

/**
 * One finished call, whether it ran, and what stopped it when it did not.
 *
 * [safeToRetry] is the one field a fallback may act on: true only when the command provably never
 * started anywhere, so another door can run it without repeating a real action. A deadline, a
 * non-zero exit or a binder that died mid-call all leave it false.
 */
internal class ExecOutcome(
    val ok: Boolean,
    val exit: Int,
    val timedOut: Boolean,
    val output: String,
    val failure: ExecFailure?,
    val path: ExecPath,
    val ms: Long,
    val safeToRetry: Boolean = false,
)

/** The answer to spawnDetached: a pid when it started, a code when it did not. */
internal class SpawnOutcome(
    val pid: Int,
    val failure: ExecFailure?,
    val path: ExecPath,
    val ms: Long,
) {
    val ok: Boolean get() = pid > 1
}

/**
 * The state machine under the layer: ask Shizuku for the user service, fall back to the app_process
 * bootstrap when it will not bind, and keep enough of a record that a failure can be named.
 *
 * Nothing here touches Android, which is the point: the codes, the fallback order and the timing are
 * proven in JVM tests against a fake [ShizukuApi], and the two Android pieces ([ReflectShizukuApi],
 * [NovaCompatRunner]) only supply the calls.
 *
 * Two rules the caller can rely on:
 *  - a command is never re-sent. If the binder dies mid-call the call fails with a code; running it
 *    again could repeat a real action on the phone;
 *  - one bind attempt at a time. A second caller that arrives during a bind waits for that attempt
 *    instead of starting a second service process.
 */
internal class NovaExecEngine(
    private val api: ShizukuApi,
    private val bindTimeoutMs: Long = DEFAULT_BIND_TIMEOUT_MS,
) {

    /** One step of the last few calls, with how long it took: the "what happened, in order" line. */
    class Step(val name: String, val ok: Boolean, val ms: Long, val detail: String) {
        fun toJson(): org.json.JSONObject = org.json.JSONObject()
            .put("step", name)
            .put("ok", ok)
            .put("ms", ms)
            .put("detail", detail)
    }

    /** Everything the diagnostics panel shows, as one value. */
    class Status(
        val state: ExecState,
        val path: ExecPath,
        val uid: Int,
        val apiPackage: String?,
        val version: Int,
        val lastFailure: ExecFailure?,
        val bindFailure: ExecFailure?,
        val bootstrapFailure: ExecFailure?,
        val steps: List<Step>,
        val execCount: Int,
        val cancelCount: Int,
        val lastExecMs: Long,
        val bindMs: Long,
        val bootstrapMs: Long,
    )

    /** Builds the app_process fallback. Set by the facade, which is the only place with a Context. */
    @Volatile var bootstrapFactory: (() -> CompatTransport?)? = null

    private val bindLock = Any()
    private val stepLock = Any()
    private val steps = ArrayDeque<Step>()

    @Volatile private var handle: NovaServiceHandle? = null
    @Volatile private var state = ExecState.IDLE
    @Volatile private var path = ExecPath.NONE
    @Volatile private var lastFailure: ExecFailure? = null
    @Volatile private var bindFailure: ExecFailure? = null
    @Volatile private var bootstrapFailure: ExecFailure? = null
    @Volatile private var lastExecMs = 0L
    @Volatile private var bindMs = 0L
    @Volatile private var bootstrapMs = 0L
    private val execCount = AtomicInteger()
    private val cancelCount = AtomicInteger()

    /** Cheap enough to ask on every call: no bind, no service, just Shizuku answering about itself. */
    fun canRun(): Boolean = probe() == null

    /**
     * The pre-flight the router asks before it picks a door: the first thing that would stop a call,
     * or null when nothing would. It never binds, so asking costs a couple of binder round trips and
     * not fifteen seconds.
     */
    fun probe(): ExecFailure? {
        if (api.apiPackage == null) {
            return ExecFailure(FailureCode.SHIZUKU_MISSING, "neither rikka.shizuku nor moe.shizuku.api is on the classpath")
        }
        if (!api.pingBinder()) return ExecFailure(FailureCode.SHIZUKU_NOT_RUNNING)
        if (!api.hasPermission()) return ExecFailure(FailureCode.PERMISSION_DENIED)
        val version = api.version()
        if (version < 0) return ExecFailure(FailureCode.VERSION_CHECK_FAILED, "getVersion() did not answer")
        if (version < MIN_API_VERSION) return ExecFailure(FailureCode.VERSION_UNSUPPORTED, "server API " + version)
        return null
    }

    /** The in-app permission request, for the builds that route it through a Shizuku provider. */
    fun requestPermission(): Boolean = try {
        api.requestPermission(PERMISSION_REQUEST_CODE)
    } catch (t: Throwable) {
        false
    }

    fun status(): Status {
        val uid = try {
            handle?.uid() ?: -1
        } catch (t: Throwable) {
            -1
        }
        return synchronized(stepLock) {
            Status(
                state = state,
                path = path,
                uid = uid,
                apiPackage = api.apiPackage,
                version = api.version(),
                lastFailure = lastFailure,
                bindFailure = bindFailure,
                bootstrapFailure = bootstrapFailure,
                steps = steps.toList(),
                execCount = execCount.get(),
                cancelCount = cancelCount.get(),
                lastExecMs = lastExecMs,
                bindMs = bindMs,
                bootstrapMs = bootstrapMs,
            )
        }
    }

    /** Binds if nothing is live. True when a runner is ready to take a call. */
    fun connect(): Boolean {
        val live = handle
        if (live != null && alive(live)) return true
        synchronized(bindLock) {
            val second = handle
            if (second != null && alive(second)) return true
            handle = null
            state = ExecState.BINDING
            path = ExecPath.NONE

            val bindProblem = bind()
            if (bindProblem == null) {
                state = ExecState.READY
                path = ExecPath.USER_SERVICE
                lastFailure = null
                return true
            }
            bindFailure = bindProblem
            lastFailure = bindProblem
            record("bind", false, bindMs, bindProblem.line())

            val fallback = bootstrap()
            if (fallback != null) {
                handle = fallback
                state = ExecState.READY
                path = ExecPath.BOOTSTRAP
                return true
            }
            state = ExecState.FAILED
            path = ExecPath.NONE
            return false
        }
    }

    fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): ExecOutcome {
        val started = System.currentTimeMillis()
        val runner = ready()
        if (runner == null) {
            // Nothing was sent anywhere, so another door may still run it.
            return ExecOutcome(false, ExecOutput.LAUNCH_FAILED, false, "", lastFailure ?: ExecFailure(FailureCode.NO_TRANSPORT), path, 0L, true)
        }
        val raw = try {
            runner.exec(argv, env, dir, maxBytes, timeoutMs)
        } catch (t: Throwable) {
            lastExecMs = System.currentTimeMillis() - started
            drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
            // The binder died while the call was in flight: the command may have started, so it must
            // never be re-sent through another door.
            return ExecOutcome(false, ExecOutput.LAUNCH_FAILED, false, "", lastFailure, path, lastExecMs, false)
        }
        val parsed = ExecOutput.parse(raw)
        execCount.incrementAndGet()
        lastExecMs = System.currentTimeMillis() - started
        val failure = when {
            parsed.timedOut -> ExecFailure(FailureCode.EXEC_TIMEOUT, "after " + timeoutMs + " ms")
            parsed.launchFailed -> ExecFailure(FailureCode.EXEC_LAUNCH_FAILED, parsed.text.take(200))
            else -> null
        }
        record("exec", parsed.ok, lastExecMs, "exit=" + parsed.exit + (if (parsed.timedOut) " timeout" else ""))
        // "launch failed" is the service saying ProcessBuilder threw: no process, nothing ran.
        val neverStarted = parsed.launchFailed && parsed.text.startsWith(LAUNCH_FAILED_PREFIX)
        return ExecOutcome(parsed.ok, parsed.exit, parsed.timedOut, parsed.text, failure, path, lastExecMs, neverStarted)
    }

    fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): SpawnOutcome {
        val started = System.currentTimeMillis()
        val runner = ready()
        if (runner == null) {
            return SpawnOutcome(-1, lastFailure ?: ExecFailure(FailureCode.NO_TRANSPORT), path, 0L)
        }
        val pid = try {
            runner.spawnDetached(argv, env, dir, logPath)
        } catch (t: Throwable) {
            val ms = System.currentTimeMillis() - started
            drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
            return SpawnOutcome(-1, lastFailure, path, ms)
        }
        val ms = System.currentTimeMillis() - started
        record("spawn", pid > 1, ms, "pid=" + pid)
        return SpawnOutcome(pid, if (pid > 1) null else ExecFailure(FailureCode.EXEC_LAUNCH_FAILED, "spawnDetached answered " + pid), path, ms)
    }

    fun killProcess(pid: Int): Boolean {
        val runner = ready() ?: return false
        return try {
            runner.killProcess(pid)
        } catch (t: Throwable) {
            drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
            false
        }
    }

    fun uid(): Int {
        val runner = ready() ?: return -1
        return try {
            runner.uid()
        } catch (t: Throwable) {
            drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
            -1
        }
    }

    fun cancel(): Int {
        val runner = handle ?: return 0
        return try {
            val stopped = runner.cancel()
            cancelCount.addAndGet(stopped)
            record("cancel", true, 0L, "stopped=" + stopped)
            stopped
        } catch (t: Throwable) {
            drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
            0
        }
    }

    /** Forgets the runner so the next call binds again. Used when the server is restarted. */
    fun reset() {
        synchronized(bindLock) {
            (handle as? CompatTransport)?.close()
            handle = null
            state = ExecState.IDLE
            path = ExecPath.NONE
        }
    }

    private fun ready(): NovaServiceHandle? {
        val live = handle
        if (live != null && alive(live)) return live
        return if (connect()) handle else null
    }

    /**
     * A binder answers, or it does not. The probe is getUid: one cheap call that also tells the
     * diagnostics which uid the runner really has, instead of the one it was supposed to have.
     */
    private fun alive(runner: NovaServiceHandle): Boolean = try {
        runner.uid()
        true
    } catch (t: Throwable) {
        drop(runner, ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t))
        false
    }

    private fun bind(): ExecFailure? {
        if (api.apiPackage == null) {
            return ExecFailure(FailureCode.SHIZUKU_MISSING, "neither rikka.shizuku nor moe.shizuku.api is on the classpath")
        }
        if (!api.pingBinder()) return ExecFailure(FailureCode.SHIZUKU_NOT_RUNNING)
        if (!api.hasPermission()) return ExecFailure(FailureCode.PERMISSION_DENIED)
        val version = api.version()
        if (version < 0) return ExecFailure(FailureCode.VERSION_CHECK_FAILED, "getVersion() did not answer")
        if (version < MIN_API_VERSION) return ExecFailure(FailureCode.VERSION_UNSUPPORTED, "server API " + version)

        val answered = CountDownLatch(1)
        var bound: NovaServiceHandle? = null
        var reason = ""
        val started = System.currentTimeMillis()
        val asked = try {
            api.bindUserService(
                { binder ->
                    bound = api.asServiceHandle(binder)
                    if (bound == null) reason = REASON_NULL_BINDER
                    answered.countDown()
                },
                { why ->
                    reason = why
                    answered.countDown()
                },
            )
        } catch (t: Throwable) {
            false
        }
        if (!asked) {
            bindMs = System.currentTimeMillis() - started
            return ExecFailure(FailureCode.BIND_EXCEPTION, "bindUserService refused the request")
        }
        val completed = try {
            answered.await(bindTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        bindMs = System.currentTimeMillis() - started
        if (!completed) {
            api.unbindUserService(false)
            return ExecFailure(FailureCode.BIND_TIMEOUT, "waited " + bindTimeoutMs + " ms for onServiceConnected")
        }
        val found = bound
        if (found == null) {
            api.unbindUserService(false)
            return ExecFailure.fromReason(reason)
        }
        val uid = try {
            found.uid()
        } catch (t: Throwable) {
            api.unbindUserService(false)
            return ExecFailure.fromThrowable(FailureCode.DEAD_BINDER, t)
        }
        handle = found
        record("bind", true, bindMs, "uid=" + uid)
        return null
    }

    private fun bootstrap(): CompatTransport? {
        val factory = bootstrapFactory ?: return null
        val started = System.currentTimeMillis()
        val transport = try {
            factory()
        } catch (e: CompatStartException) {
            bootstrapMs = System.currentTimeMillis() - started
            val failure = ExecFailure(e.code, e.detail)
            bootstrapFailure = failure
            lastFailure = failure
            record("bootstrap", false, bootstrapMs, failure.line())
            return null
        } catch (t: Throwable) {
            bootstrapMs = System.currentTimeMillis() - started
            val failure = ExecFailure.fromThrowable(FailureCode.BOOTSTRAP_FAILED, t)
            bootstrapFailure = failure
            lastFailure = failure
            record("bootstrap", false, bootstrapMs, failure.line())
            return null
        }
        bootstrapMs = System.currentTimeMillis() - started
        if (transport == null) {
            val failure = ExecFailure(FailureCode.BOOTSTRAP_FAILED, "the fallback returned no runner")
            bootstrapFailure = failure
            lastFailure = failure
            record("bootstrap", false, bootstrapMs, failure.line())
            return null
        }
        val uid = try {
            transport.uid()
        } catch (t: Throwable) {
            transport.close()
            val failure = ExecFailure.fromThrowable(FailureCode.BOOTSTRAP_DIED, t)
            bootstrapFailure = failure
            lastFailure = failure
            record("bootstrap", false, bootstrapMs, failure.line())
            return null
        }
        bootstrapFailure = null
        record("bootstrap", true, bootstrapMs, "uid=" + uid)
        return transport
    }

    private fun drop(runner: NovaServiceHandle, failure: ExecFailure) {
        synchronized(bindLock) {
            if (handle === runner) {
                (runner as? CompatTransport)?.close()
                handle = null
                state = ExecState.FAILED
                path = ExecPath.NONE
            }
            lastFailure = failure
            record("drop", false, 0L, failure.line())
        }
    }

    private fun record(name: String, ok: Boolean, ms: Long, detail: String) {
        synchronized(stepLock) {
            steps.addLast(Step(name, ok, ms, detail))
            while (steps.size > MAX_STEPS) steps.removeFirst()
        }
    }

    companion object {
        /** Fifteen seconds, the timeout the probe proved enough for a first bind on this phone. */
        const val DEFAULT_BIND_TIMEOUT_MS = 15_000L

        /** Shizuku API 11 is the first with a user service. */
        const val MIN_API_VERSION = 11

        private const val MAX_STEPS = 24

        /** What the service prints when ProcessBuilder threw before starting anything. */
        const val LAUNCH_FAILED_PREFIX = "launch failed"

        /** The request code for the in-app permission dialog; any value works, Shizuku echoes it back. */
        const val PERMISSION_REQUEST_CODE = 7101
    }
}

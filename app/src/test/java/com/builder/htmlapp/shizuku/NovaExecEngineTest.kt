package com.builder.htmlapp.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The state machine, driven by fakes: which cause is reported when Shizuku is missing, off, ungranted
 * or old; that a bind which never answers is a timeout and not a hang; that the app_process fallback
 * is tried after a failed bind and never before one; and that a command is never sent twice.
 */
class NovaExecEngineTest {

    private class FakeHandle(
        private val uidAnswer: Int = 2000,
        private val execAnswer: String = ExecOutput.format(0, false, "ok\n"),
        private val spawnAnswer: Int = 4242,
    ) : NovaServiceHandle {
        var execs = 0
        var lastArgv: Array<String>? = null
        var failExecWith: Throwable? = null
        var failUidWith: Throwable? = null
        var cancels = 0

        override fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
            execs++
            lastArgv = argv
            failExecWith?.let { throw it }
            return execAnswer
        }

        override fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int = spawnAnswer

        override fun killProcess(pid: Int): Boolean = pid > 1

        override fun uid(): Int {
            failUidWith?.let { throw it }
            return uidAnswer
        }

        override fun cancel(): Int {
            cancels++
            return 2
        }
    }

    private class FakeTransport(private val uidAnswer: Int = 2000) : CompatTransport {
        var closed = false
        var execs = 0
        override val alive: Boolean get() = !closed
        override fun exec(argv: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
            execs++
            return ExecOutput.format(0, false, "from bootstrap\n")
        }
        override fun spawnDetached(argv: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int = 77
        override fun killProcess(pid: Int): Boolean = true
        override fun uid(): Int = uidAnswer
        override fun cancel(): Int = 0
        override fun close() { closed = true }
    }

    private class FakeApi(
        override val apiPackage: String? = "rikka.shizuku",
        private val ping: Boolean = true,
        private val permitted: Boolean = true,
        private val versionAnswer: Int = 13,
        private val serverUidAnswer: Int = 2000,
    ) : ShizukuApi {
        var bindCalls = 0
        var unbindCalls = 0
        var bindReturns = true
        /**
         * What the fake Shizuku answers: [CONNECTED] by default (the service is handed back),
         * null to stay silent like a bind that never answers, [NO_BINDER] to hand back nothing,
         * or a reason string to disconnect instead.
         */
        var answer: String? = CONNECTED
        var handle: NovaServiceHandle? = null

        override fun pingBinder(): Boolean = ping
        override fun hasPermission(): Boolean = permitted
        override fun version(): Int = versionAnswer
        override fun serverUid(): Int = serverUidAnswer

        override fun bindUserService(onConnected: (Any?) -> Unit, onDisconnected: (String) -> Unit): Boolean {
            bindCalls++
            when (val reply = answer) {
                null -> {}
                CONNECTED -> onConnected(BINDER)
                NO_BINDER -> onConnected(null)
                else -> onDisconnected(reply)
            }
            return bindReturns
        }

        override fun unbindUserService(remove: Boolean) {
            unbindCalls++
        }

        var permissionAsked = 0
        var permissionAnswer = true

        override fun requestPermission(code: Int): Boolean {
            permissionAsked++
            return permissionAnswer
        }

        override fun newProcess(argv: Array<String>): Any? = null
        override fun asServiceHandle(binder: Any?): NovaServiceHandle? = if (binder == null) null else handle

        companion object {
            const val CONNECTED = "connected"
            const val NO_BINDER = "null"
            val BINDER = Any()
        }
    }

    private fun engine(api: FakeApi, timeoutMs: Long = 150): NovaExecEngine = NovaExecEngine(api, timeoutMs)

    @Test
    fun noShizukuClassesMeansMissingAndNoBindAttempt() {
        val api = FakeApi(apiPackage = null)
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.SHIZUKU_MISSING, engine.status().lastFailure?.code)
        assertEquals(0, api.bindCalls)
        assertEquals(ExecState.FAILED, engine.status().state)
    }

    @Test
    fun aServerThatIsNotRunningIsItsOwnCode() {
        val api = FakeApi(ping = false)
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.SHIZUKU_NOT_RUNNING, engine.status().lastFailure?.code)
        assertEquals(0, api.bindCalls)
    }

    @Test
    fun aMissingGrantIsItsOwnCode() {
        val api = FakeApi(permitted = false)
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.PERMISSION_DENIED, engine.status().lastFailure?.code)
        assertEquals(0, api.bindCalls)
    }

    @Test
    fun anOldServerIsItsOwnCode() {
        val api = FakeApi(versionAnswer = 10)
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.VERSION_UNSUPPORTED, engine.status().lastFailure?.code)
        assertEquals(0, api.bindCalls)
    }

    @Test
    fun aBindThatNeverAnswersIsATimeoutAndNotAHang() {
        val api = FakeApi().apply { answer = null }
        val engine = engine(api, timeoutMs = 80)
        val started = System.currentTimeMillis()
        assertFalse(engine.connect())
        val spent = System.currentTimeMillis() - started
        assertEquals(FailureCode.BIND_TIMEOUT, engine.status().lastFailure?.code)
        assertTrue("waited too long: " + spent, spent < 5_000)
        assertEquals(1, api.unbindCalls)
    }

    @Test
    fun aBindThatHandsBackNoBinderSaysSo() {
        val api = FakeApi().apply { answer = FakeApi.NO_BINDER }
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.NULL_BINDER, engine.status().lastFailure?.code)
    }

    @Test
    fun aBindCallThatRefusesIsABindException() {
        val api = FakeApi().apply { bindReturns = false }
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.BIND_EXCEPTION, engine.status().lastFailure?.code)
    }

    @Test
    fun aDisconnectedCallbackKeepsItsOwnCode() {
        val api = FakeApi().apply { answer = REASON_DISCONNECTED }
        val engine = engine(api)
        assertFalse(engine.connect())
        assertEquals(FailureCode.SERVICE_DISCONNECTED, engine.status().lastFailure?.code)
    }

    @Test
    fun aGoodBindRunsThroughTheUserServiceAndRecordsTheUid() {
        val handle = FakeHandle(uidAnswer = 2000)
        val api = FakeApi().apply { this.handle = handle }
        val engine = engine(api)
        assertTrue(engine.connect())
        assertEquals(ExecPath.USER_SERVICE, engine.status().path)
        assertEquals(2000, engine.status().uid)
        assertEquals(1, api.bindCalls)

        val outcome = engine.exec(arrayOf("/system/bin/id", "-u"), null, null, 4096, 5_000)
        assertTrue(outcome.ok)
        assertEquals("ok\n", outcome.output)
        assertEquals(ExecPath.USER_SERVICE, outcome.path)
        assertEquals(1, handle.execs)
        assertEquals("/system/bin/id", handle.lastArgv?.first())
        assertEquals(1, engine.status().execCount)
        assertNull(engine.status().lastFailure)
    }

    @Test
    fun aSecondCommandDoesNotBindAgain() {
        val api = FakeApi().apply { handle = FakeHandle() }
        val engine = engine(api)
        engine.exec(arrayOf("/system/bin/id"), null, null, 4096, 5_000)
        engine.exec(arrayOf("/system/bin/id"), null, null, 4096, 5_000)
        assertEquals(1, api.bindCalls)
    }

    @Test
    fun theFallbackIsTriedOnlyAfterTheBindFails() {
        val api = FakeApi().apply { answer = null }
        val engine = engine(api, timeoutMs = 60)
        val transport = FakeTransport()
        engine.bootstrapFactory = { transport }
        assertTrue(engine.connect())
        assertEquals(ExecPath.BOOTSTRAP, engine.status().path)
        assertEquals(FailureCode.BIND_TIMEOUT, engine.status().bindFailure?.code)
        val outcome = engine.exec(arrayOf("/system/bin/id"), null, null, 4096, 5_000)
        assertTrue(outcome.ok)
        assertEquals("from bootstrap\n", outcome.output)
        assertEquals(1, transport.execs)
    }

    @Test
    fun theFallbackIsNotTriedWhenTheBindWorks() {
        val api = FakeApi().apply { handle = FakeHandle() }
        val engine = engine(api)
        var built = 0
        engine.bootstrapFactory = { built++; FakeTransport() }
        assertTrue(engine.connect())
        assertEquals(0, built)
        assertEquals(ExecPath.USER_SERVICE, engine.status().path)
    }

    @Test
    fun aFallbackThatRefusesKeepsItsOwnCode() {
        val api = FakeApi().apply { answer = null }
        val engine = engine(api, timeoutMs = 60)
        engine.bootstrapFactory = { throw CompatStartException(FailureCode.BOOTSTRAP_IDENTITY, "the runner started as uid 10234") }
        assertFalse(engine.connect())
        assertEquals(FailureCode.BOOTSTRAP_IDENTITY, engine.status().bootstrapFailure?.code)
        assertEquals(ExecState.FAILED, engine.status().state)
    }

    @Test
    fun aDeadBinderDuringExecIsReportedAndTheRunnerIsDropped() {
        val handle = FakeHandle()
        val api = FakeApi().apply { this.handle = handle }
        val engine = engine(api)
        assertTrue(engine.connect())
        handle.failExecWith = IllegalStateException("binder died")
        val outcome = engine.exec(arrayOf("/system/bin/id"), null, null, 4096, 5_000)
        assertFalse(outcome.ok)
        assertNotNull(outcome.failure)
        assertEquals(ExecPath.NONE, engine.status().path)
    }

    @Test
    fun aCommandThatHitsItsDeadlineCarriesTheTimeoutCode() {
        val handle = FakeHandle(execAnswer = ExecOutput.format(-1, true, "printing"))
        val api = FakeApi().apply { this.handle = handle }
        val engine = engine(api)
        val outcome = engine.exec(arrayOf("sleep", "100"), null, null, 4096, 50)
        assertFalse(outcome.ok)
        assertTrue(outcome.timedOut)
        assertEquals(FailureCode.EXEC_TIMEOUT, outcome.failure?.code)
        assertEquals("printing", outcome.output)
    }

    @Test
    fun aCommandThatNeverStartedCarriesTheLaunchCode() {
        val handle = FakeHandle(execAnswer = ExecOutput.format(ExecOutput.LAUNCH_FAILED, false, "launch failed: no such file"))
        val api = FakeApi().apply { this.handle = handle }
        val engine = engine(api)
        val outcome = engine.exec(arrayOf("/nope"), null, null, 4096, 5_000)
        assertFalse(outcome.ok)
        assertEquals(FailureCode.EXEC_LAUNCH_FAILED, outcome.failure?.code)
    }

    @Test
    fun spawnAnswersThePidTheServiceReported() {
        val api = FakeApi().apply { handle = FakeHandle(spawnAnswer = 5150) }
        val engine = engine(api)
        val outcome = engine.spawnDetached(arrayOf("sleep", "30"), null, null, "/tmp/log")
        assertTrue(outcome.ok)
        assertEquals(5150, outcome.pid)
        assertNull(outcome.failure)
    }

    @Test
    fun cancelCountsWhatItStopped() {
        val api = FakeApi().apply { handle = FakeHandle() }
        val engine = engine(api)
        assertTrue(engine.connect())
        assertEquals(2, engine.cancel())
        assertEquals(2, engine.status().cancelCount)
    }

    @Test
    fun everyCallIsInTheStepLogWithItsDuration() {
        val api = FakeApi().apply { handle = FakeHandle() }
        val engine = engine(api)
        engine.exec(arrayOf("/system/bin/id"), null, null, 4096, 5_000)
        val names = engine.status().steps.map { it.name }
        assertTrue(names.contains("bind"))
        assertTrue(names.contains("exec"))
        assertTrue(engine.status().steps.all { it.ms >= 0 })
        assertTrue(engine.status().bindMs >= 0)
    }

    @Test
    fun probeNamesTheCauseAndNeverBinds() {
        assertEquals(FailureCode.SHIZUKU_MISSING, engine(FakeApi(apiPackage = null)).probe()?.code)
        assertEquals(FailureCode.SHIZUKU_NOT_RUNNING, engine(FakeApi(ping = false)).probe()?.code)
        assertEquals(FailureCode.PERMISSION_DENIED, engine(FakeApi(permitted = false)).probe()?.code)
        assertEquals(FailureCode.VERSION_UNSUPPORTED, engine(FakeApi(versionAnswer = 10)).probe()?.code)
        val api = FakeApi()
        assertNull(engine(api).probe())
        assertEquals("a pre-flight must not bind", 0, api.bindCalls)
    }

    @Test
    fun thePermissionRequestIsAnsweredByTheApi() {
        val api = FakeApi().apply { permissionAnswer = false }
        val engine = engine(api)
        assertFalse(engine.requestPermission())
        assertEquals(1, api.permissionAsked)
    }

    @Test
    fun canRunAnswersWithoutBinding() {
        val api = FakeApi()
        val engine = engine(api)
        assertTrue(engine.canRun())
        assertEquals(0, api.bindCalls)
        assertFalse(engine(FakeApi(permitted = false)).canRun())
        assertFalse(engine(FakeApi(versionAnswer = 9)).canRun())
        assertFalse(engine(FakeApi(apiPackage = null)).canRun())
    }
}

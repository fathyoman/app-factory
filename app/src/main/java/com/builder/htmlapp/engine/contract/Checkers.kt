package com.builder.htmlapp.engine.contract

/**
 * The checkers: one per handle kind, each reading a probe the Android layer supplies.
 *
 * Pure Kotlin. The probes are fun interfaces so the decision rules ("a done row is a handoff, not a
 * delivery", "a fired alarm is the reminder, an armed one is not yet") are tested off the phone,
 * and the Android side only has to answer questions it can actually answer.
 *
 * A probe that cannot answer returns null, which becomes Check.None: the handle stays open and ends
 * as UNKNOWN at its deadline. That is deliberate. Guessing here would put the optimism back.
 */

fun interface OutboxProbe { fun rowState(id: Long): String? }        // pending | inflight | done | failed | unknown | null
fun interface FileProbe { fun exists(path: String): Boolean }
fun interface AlarmProbe { fun state(id: Int): String? }             // armed | fired | null
fun interface ForegroundProbe { fun currentPackage(): String? }
fun interface VersionProbe { fun versionCode(): Long }
fun interface BuildProbe { fun status(runId: String): String? }      // success | failure | running | null
fun interface JobProbe { fun state(jobId: String): String? }         // ok | failed | pending | null
fun interface AgentProbe { fun verdict(runId: String): String? }     // pass | fail | inconclusive | null

class Checkers(
    private val outbox: OutboxProbe? = null,
    private val file: FileProbe? = null,
    private val alarm: AlarmProbe? = null,
    private val foreground: ForegroundProbe? = null,
    private val version: VersionProbe? = null,
    private val build: BuildProbe? = null,
    private val job: JobProbe? = null,
    private val agent: AgentProbe? = null,
    /** The versionCode recorded when the install was dispatched, keyed by handle. */
    private val versionAtDispatch: (String) -> Long? = { null }
) {

    fun forKind(kind: HandleKind): CheckerFn? = when (kind) {
        HandleKind.OUTBOX -> CheckerFn { h ->
            val id = idOf(h).toLongOrNull()
            when (if (id == null) null else outbox?.rowState(id)?.lowercase()) {
                /* Handed to the messaging app. The verifier turns this into DRAFTED, never SUCCEEDED. */
                "done" -> Check.Evidence
                "failed" -> Check.Contradiction("outbox row " + idOf(h) + " failed")
                "unknown" -> Check.Contradiction("outbox row " + idOf(h) + " is unknown: it may or may not have left")
                else -> Check.None
            }
        }
        HandleKind.REMINDER -> CheckerFn { h ->
            when (alarm?.state(idOf(h).toIntOrNull() ?: -1)?.lowercase()) {
                "fired" -> Check.Evidence
                "armed" -> Check.None          // armed is not fired: the promise is still open
                null -> Check.None
                else -> Check.Contradiction("the reminder is no longer armed")
            }
        }
        HandleKind.PACKAGE -> CheckerFn { h ->
            val want = restOf(h)
            val now = foreground?.currentPackage()
            if (now != null && want.isNotEmpty() && now == want) Check.Evidence else Check.None
        }
        HandleKind.INSTALLER -> CheckerFn { h ->
            val was = versionAtDispatch(h)
            val now = version?.versionCode()
            if (was == null || now == null) Check.None
            else if (now > was) Check.Evidence else Check.None
        }
        HandleKind.RUN -> CheckerFn { h ->
            when (build?.status(restOf(h))?.lowercase()) {
                "success" -> Check.Evidence
                "failure" -> Check.Contradiction("the build failed")
                else -> Check.None
            }
        }
        HandleKind.JOB -> CheckerFn { h ->
            when (job?.state(restOf(h))?.lowercase()) {
                "ok" -> Check.Evidence
                "failed" -> Check.Contradiction("the local job failed")
                else -> Check.None
            }
        }
        HandleKind.AGENT -> CheckerFn { h ->
            when (agent?.verdict(restOf(h))?.lowercase()) {
                "pass" -> Check.Evidence
                "fail" -> Check.Contradiction("the task check failed")
                /* "inconclusive" is not a pass: the handle keeps waiting and ends as UNKNOWN. */
                else -> Check.None
            }
        }
        /* Declared, not implemented yet: a screen read is not wired, and a file handle is used by
           tools that already report their own file_stat. Both answer None rather than guess. */
        HandleKind.SCREEN -> CheckerFn { Check.None }
        HandleKind.NOTIFICATION, HandleKind.UI -> CheckerFn { Check.None }
    }

    companion object {
        fun idOf(handle: String): String {
            val i = handle.indexOf(':')
            return if (i < 0) "" else handle.substring(i + 1)
        }
        fun restOf(handle: String): String = idOf(handle)
    }
}

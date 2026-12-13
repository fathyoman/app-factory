package com.builder.htmlapp.engine.contract

/**
 * The checkers: one per handle kind, each reading a probe the Android layer supplies.
 *
 * Pure Kotlin. The probes are fun interfaces so the decision rules ("a done row is a handoff, not a
 * delivery", "a fired alarm is the reminder, an armed one is not yet") are tested off the phone,
 * and the Android side only has to answer questions it can actually answer.
 *
 * Three answers, not two. A probe that answers "not yet" (None) keeps the promise open until its
 * deadline. A probe that cannot answer at all (Unavailable) says so, and the reason is what the
 * record shows at the deadline, so "we could not check" never reads like "we checked and it was not
 * there". Guessing here would put the optimism back.
 */

/** What the foreground probe saw, and when it saw it. The time is the evidence, not decoration. */
data class Foreground(val pkg: String, val at: Long)

fun interface OutboxProbe { fun rowState(id: Long): String? }        // pending | inflight | done | failed | unknown | null
fun interface FileProbe { fun exists(path: String): Boolean }
fun interface AlarmProbe { fun state(id: Int): String? }             // armed | fired | null
fun interface ForegroundProbe { fun recent(): List<Foreground> }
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
                "done" -> Check.Evidence("outbox:" + idOf(h) + ":done")
                "failed" -> Check.Contradiction("outbox row " + idOf(h) + " failed")
                /* The row itself says it cannot tell whether the message left. That is not a failure
                   and it is not a delivery: it stays unknown, and the record says why. */
                "unknown" -> Check.Unavailable("outbox row " + idOf(h) + " is unknown: it may or may not have left")
                null -> Check.Unavailable("no outbox row " + idOf(h) + " to read")
                else -> Check.None
            }
        }
        HandleKind.REMINDER -> CheckerFn { h ->
            when (alarm?.state(idOf(h).toIntOrNull() ?: -1)?.lowercase()) {
                /* Registered is what the tool promised, so either fact proves it. The ref keeps the
                   two apart: "armed" is scheduled and waiting, "fired" already rang. */
                "armed" -> Check.Evidence("alarm:" + idOf(h) + ":armed")
                "fired" -> Check.Evidence("alarm:" + idOf(h) + ":fired")
                null -> Check.Unavailable("no reminder " + idOf(h) + " on this device")
                else -> Check.Contradiction("the reminder is no longer registered")
            }
        }
        HandleKind.PACKAGE -> CheckerFn { h ->
            val want = restOf(h)
            val ring = foreground?.recent() ?: emptyList()
            when {
                ring.isEmpty() -> Check.Unavailable("no foreground reading: the accessibility service is not connected")
                want.isEmpty() -> Check.Unavailable("the handle does not name a package")
                else -> {
                    /* It has to be an entry, not a reading: the package coming to the front after
                       this call started, from something else. A package that was already there, or
                       the same package again, proves nothing about who opened it. */
                    val entry = ForegroundLog.entryInto(ring, want, h.openedAt)
                    if (entry != null) Check.Evidence("pkg:" + want + "@" + entry.at) else Check.None
                }
            }
        }
        HandleKind.INSTALLER -> CheckerFn { h ->
            val was = versionAtDispatch(h.handle)
            val now = version?.versionCode()
            when {
                was == null -> Check.Unavailable("no versionCode was recorded at dispatch")
                now == null -> Check.Unavailable("no versionCode to read now")
                now > was -> Check.Evidence("version_code:" + now + ">" + was)
                else -> Check.None
            }
        }
        HandleKind.RUN -> CheckerFn { h ->
            when (build?.status(restOf(h))?.lowercase()) {
                "success" -> Check.Evidence("build:" + restOf(h) + ":success")
                "failure" -> Check.Contradiction("the build failed")
                null -> Check.Unavailable("no build run " + restOf(h) + " to read")
                else -> Check.None
            }
        }
        HandleKind.JOB -> CheckerFn { h ->
            when (job?.state(restOf(h))?.lowercase()) {
                "ok" -> Check.Evidence("job:" + restOf(h) + ":ok")
                "failed" -> Check.Contradiction("the local job failed")
                null -> Check.Unavailable("no local job " + restOf(h) + " to read")
                else -> Check.None
            }
        }
        HandleKind.AGENT -> CheckerFn { h ->
            when (agent?.verdict(restOf(h))?.lowercase()) {
                "pass" -> Check.Evidence("agent:" + restOf(h) + ":pass")
                "fail" -> Check.Contradiction("the task check failed")
                null -> Check.Unavailable("no task check " + restOf(h) + " to read")
                /* "inconclusive" is not a pass: the handle keeps waiting and ends as UNKNOWN. */
                else -> Check.None
            }
        }
        /* Declared, not implemented yet. Nothing in the app can read a screen effect or the
           notification shade, so these say so instead of pretending to have looked. */
        HandleKind.SCREEN -> CheckerFn { Check.Unavailable("no screen probe is wired yet") }
        HandleKind.NOTIFICATION -> CheckerFn { Check.Unavailable("nothing in the app can see the notification shade") }
        HandleKind.UI -> CheckerFn { Check.Unavailable("nothing in the app can see the screen it drew on") }
    }

    companion object {
        fun idOf(h: OpenHandle): String = idOf(h.handle)
        fun restOf(h: OpenHandle): String = restOf(h.handle)

        fun idOf(handle: String): String {
            val i = handle.indexOf(':')
            return if (i < 0) "" else handle.substring(i + 1)
        }
        fun restOf(handle: String): String = idOf(handle)
    }
}

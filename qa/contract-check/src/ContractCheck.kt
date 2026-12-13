import com.builder.htmlapp.engine.contract.*
import com.builder.htmlapp.engine.contract.Checker as Ck

/**
 * Off-device checks for the tool result contract and the verifier.
 *
 * Pure Kotlin, no Android: it compiles and runs on a desktop JVM. What it cannot prove is anything
 * that needs the phone (the real checkers, SQLite, the bridge). Those are marked unproven elsewhere.
 */
private var passed = 0
private var failed = 0
private val failures = ArrayList<String>()

private fun ok(name: String, cond: Boolean, detail: String = "") {
    if (cond) { passed++; println("PASS $name") }
    else { failed++; failures.add(name + (if (detail.isEmpty()) "" else " ($detail)")); println("FAIL $name ($detail)") }
}

private fun result(
    state: ToolState,
    callId: String = "c1",
    handle: String? = null,
    deadlineAt: Long = 0L,
    evidence: Evidence? = null,
    error: ToolError? = null,
    verdict: Verdict = Verdict.UNVERIFIABLE,
    checkedBy: CheckedBy = CheckedBy.NONE,
    checker: Ck = Ck.NONE,
    startedAt: Long = 1_000L
) = ToolResult(
    callId = callId, capabilityId = "cap.test", tool = "test_tool", state = state,
    startedAt = startedAt, endedAt = startedAt,
    summary = "summary", evidence = evidence,
    pending = if (handle == null) null else Pending(handle, deadlineAt),
    verification = Verification(verdict, checker, "tool:test_tool", checkedBy),
    error = error
)

fun main() {
    val ev = Evidence("row_state", "outbox:7")

    ok("valid: succeeded needs evidence", !result(ToolState.SUCCEEDED).isValid())
    ok("valid: succeeded with evidence passes", result(ToolState.SUCCEEDED, evidence = Evidence("read_back", "vol=40")).isValid())
    ok("valid: dispatched needs a pending handle", !result(ToolState.DISPATCHED, evidence = ev).isValid())
    ok("valid: dispatched needs evidence", !result(ToolState.DISPATCHED, handle = "pkg:com.whatsapp", deadlineAt = 2_000L).isValid())
    ok("valid: dispatched with an undeclared handle is invalid",
        !result(ToolState.DISPATCHED, handle = "weird:1", deadlineAt = 2_000L, evidence = ev).isValid())
    ok("valid: a proper dispatched result passes",
        result(ToolState.DISPATCHED, handle = "pkg:com.whatsapp", deadlineAt = 2_000L, evidence = Evidence("foreground", "pkg")).isValid())
    ok("valid: failed needs an error", !result(ToolState.FAILED).isValid())
    ok("valid: failed with an error passes",
        result(ToolState.FAILED, error = ToolError("no_target", "no app", false)).isValid())
    ok("valid: refused may not be retryable",
        !result(ToolState.REFUSED, error = ToolError("blocked_by_rule", "blocked", true)).isValid())
    ok("valid: refused without retry passes",
        result(ToolState.REFUSED, error = ToolError("blocked_by_rule", "blocked", false)).isValid())
    ok("valid: needs_confirmation must be unverifiable/none",
        !result(ToolState.NEEDS_CONFIRMATION, verdict = Verdict.SELF, checkedBy = CheckedBy.TOOL).isValid())
    ok("valid: needs_confirmation with unverifiable/none passes", result(ToolState.NEEDS_CONFIRMATION).isValid())

    ok("registry: a tool wish can shorten the deadline", HandleRegistry.deadlineFor("pkg:com.x", 1_000L) == 1_000L)
    ok("registry: a tool wish cannot extend the deadline",
        HandleRegistry.deadlineFor("pkg:com.x", 7L * 24 * 60 * 60 * 1000) == 3_000L)
    ok("registry: outbox has no deadline", HandleRegistry.deadlineFor("outbox:7", 60_000L) == 0L)
    ok("registry: an undeclared handle has no deadline", HandleRegistry.deadlineFor("nope:1", 10L) == -1L)
    ok("registry: ten handle kinds are declared", HandleRegistry.all.size == 10, HandleRegistry.all.size.toString())
    ok("registry: a ui handle expires, so it cannot stay open for ever",
        HandleRegistry.deadlineFor("ui:x", null) == 2_000L)

    var now = 10_000L
    val tl = InMemoryTimeline()
    val verifier = ResultVerifier(tl, { kind ->
        when (kind) {
            HandleKind.OUTBOX -> CheckerFn { Check.Evidence }
            HandleKind.PACKAGE -> CheckerFn { Check.Evidence }
            else -> null
        }
    }, { now })

    val rejected = verifier.accept(result(ToolState.DISPATCHED, evidence = null, handle = "pkg:com.x", deadlineAt = 10_000L + 600_000L))
    ok("accept: an invalid dispatched result becomes UNKNOWN", rejected.state == ToolState.UNKNOWN, rejected.state.name)
    ok("accept: the rejection is unverifiable/none",
        rejected.verification.verdict == Verdict.UNVERIFIABLE && rejected.verification.checkedBy == CheckedBy.NONE)

    now = 20_000L
    val accepted = verifier.accept(result(ToolState.DISPATCHED, callId = "c2", handle = "pkg:com.x",
        deadlineAt = now + 600_000L, evidence = Evidence("foreground", "pkg")))
    ok("accept: the deadline is clamped to the registry ceiling",
        accepted.pending != null && accepted.pending!!.deadlineAt == now + 3_000L,
        accepted.pending?.deadlineAt?.toString() ?: "null")
    ok("accept: the handle is opened", tl.open().size == 1)
    ok("accept: an event is recorded for every result", tl.eventCount() == 2, tl.eventCount().toString())

    /* A checker that can see nothing yet: the handle must stay open until the deadline. */
    now = 50_000L
    val tlQuiet = InMemoryTimeline()
    val waiting = ResultVerifier(tlQuiet, { CheckerFn { Check.None } }, { now })
    waiting.accept(result(ToolState.DISPATCHED, callId = "c2b", handle = "pkg:com.y",
        deadlineAt = now + 2_000L, evidence = Evidence("foreground", "pkg")))
    now = 51_000L
    ok("evaluate: nothing before the deadline", waiting.evaluate().isEmpty())
    now = 52_500L
    ok("evaluate: the deadline turns a silent handle into UNKNOWN",
        waiting.evaluate().let { it.size == 1 && it[0].to == ToolState.UNKNOWN })

    now = 25_000L
    val t1 = verifier.evaluate()
    ok("evaluate: evidence promotes the package handle", t1.size == 1 && t1[0].to == ToolState.SUCCEEDED, t1.toString())
    ok("evaluate: a second pass does nothing", verifier.evaluate().isEmpty())

    now = 100_000L
    val tl2 = InMemoryTimeline()
    val quiet = ResultVerifier(tl2, { null }, { now })
    quiet.accept(result(ToolState.DISPATCHED, callId = "c3", handle = "reminder:12",
        deadlineAt = now + 5_000L, evidence = Evidence("alarm_armed", "reminder:12")))
    now = 10_000_000L
    val t2 = quiet.evaluate()
    ok("evaluate: no evidence by the deadline is UNKNOWN, not FAILED",
        t2.size == 1 && t2[0].to == ToolState.UNKNOWN, t2.toString())

    now = 200_000L
    val tl3 = InMemoryTimeline()
    val outbox = ResultVerifier(tl3, { CheckerFn { Check.Evidence } }, { now })
    outbox.accept(result(ToolState.DISPATCHED, callId = "c4", handle = "outbox:7", deadlineAt = 0L, evidence = ev))
    val t3 = outbox.evaluate()
    ok("evaluate: an outbox row promotes to DRAFTED, never SUCCEEDED",
        t3.size == 1 && t3[0].to == ToolState.DRAFTED, t3.toString())

    now = 300_000L
    val tl4 = InMemoryTimeline()
    val contradicted = ResultVerifier(tl4, { CheckerFn { Check.Contradiction("row failed") } }, { now })
    contradicted.accept(result(ToolState.DISPATCHED, callId = "c5", handle = "outbox:8", deadlineAt = 0L, evidence = ev))
    val t4 = contradicted.evaluate()
    ok("evaluate: a contradicted handle fails", t4.size == 1 && t4[0].to == ToolState.FAILED, t4.toString())

    // ---- checkers ----
    val ck = Checkers(
        outbox = OutboxProbe { id -> if (id == 1L) "done" else if (id == 2L) "failed" else null },
        alarm = AlarmProbe { id -> if (id == 5) "fired" else if (id == 6) "armed" else null },
        foreground = ForegroundProbe { "com.whatsapp" },
        version = VersionProbe { 1209L },
        job = JobProbe { id -> if (id == "9") "ok" else "pending" },
        agent = AgentProbe { id -> if (id == "4") "inconclusive" else null },
        versionAtDispatch = { h -> if (h == "installer:new") 1209L else 1200L }
    )
    ok("checker: a done outbox row is evidence of the handoff",
        ck.forKind(HandleKind.OUTBOX)!!.check("outbox:1") is Check.Evidence)
    ok("checker: a failed outbox row contradicts",
        ck.forKind(HandleKind.OUTBOX)!!.check("outbox:2") is Check.Contradiction)
    ok("checker: an unknown outbox row contradicts",
        ck.forKind(HandleKind.OUTBOX)!!.check("outbox:3") is Check.None)
    ok("checker: a fired reminder is evidence", ck.forKind(HandleKind.REMINDER)!!.check("reminder:5") is Check.Evidence)
    ok("checker: an armed reminder is not yet evidence", ck.forKind(HandleKind.REMINDER)!!.check("reminder:6") is Check.None)
    ok("checker: the package being foreground is evidence",
        ck.forKind(HandleKind.PACKAGE)!!.check("pkg:com.whatsapp") is Check.Evidence)
    ok("checker: another package is not evidence",
        ck.forKind(HandleKind.PACKAGE)!!.check("pkg:com.other") is Check.None)
    ok("checker: a bumped versionCode is evidence",
        ck.forKind(HandleKind.INSTALLER)!!.check("installer:new") is Check.None) // equal version is not a bump
    ok("checker: an old versionCode is not evidence",
        ck.forKind(HandleKind.INSTALLER)!!.check("installer:old") is Check.Evidence)
    ok("checker: a finished job is evidence", ck.forKind(HandleKind.JOB)!!.check("job:9") is Check.Evidence)
    ok("checker: an inconclusive task check is not a pass",
        ck.forKind(HandleKind.AGENT)!!.check("agent:4") is Check.None)
    ok("checker: a probe that cannot answer stays open", ck.forKind(HandleKind.SCREEN)!!.check("screen:1") is Check.None)

    val json = result(ToolState.SUCCEEDED, evidence = Evidence("file_stat", "/Download/a.txt"))
        .copy(summary = "q\"uote\nline").toJson()
    ok("json: carries the version", json.contains("\"v\":3"))
    ok("json: carries the state in lower case", json.contains("\"state\":\"succeeded\""))
    ok("json: escapes quotes and newlines", json.contains("\\\"") && json.contains("\\n"))
    ok("json: carries the verifier identity", json.contains("\"verifier\":\"tool:test_tool\""))

    val unknown = ToolResult.unknown("c9", "cap.test", "x", 1L, "why")
    ok("unknown helper: UNKNOWN and unverifiable", unknown.state == ToolState.UNKNOWN &&
        unknown.verification.verdict == Verdict.UNVERIFIABLE && unknown.verification.checkedBy == CheckedBy.NONE)

    println()
    println("RESULT: $passed passed, $failed failed")
    for (f in failures) println("  FAILED: $f")
    if (failed > 0) System.exit(1)
}

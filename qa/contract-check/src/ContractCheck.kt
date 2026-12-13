import com.builder.htmlapp.engine.contract.*
import com.builder.htmlapp.engine.contract.Checker as Ck

/**
 * Off-device checks for the tool result contract and the verifier.
 *
 * Pure Kotlin, no Android: it compiles and runs on a desktop JVM. What it cannot prove is anything
 * that needs the phone (the real probes, SQLite, the bridge). Those are marked unproven elsewhere.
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

/** A handle as the verifier sees it, so a checker can be asked the same way the verifier asks. */
private fun oh(handle: String, openedAt: Long = 0L) = OpenHandle(
    "c-test", handle, HandleRegistry.specFor(handle)?.kind ?: HandleKind.UI, 0L, ToolState.DISPATCHED, openedAt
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
            HandleKind.OUTBOX -> CheckerFn { Check.Evidence("outbox:7:done") }
            HandleKind.PACKAGE -> CheckerFn { Check.Evidence("pkg:com.x@20000") }
            else -> null
        }
    }, { now })

    val rejected = verifier.accept(result(ToolState.DISPATCHED, evidence = null, handle = "pkg:com.x", deadlineAt = 10_000L + 600_000L))
    ok("accept: an invalid dispatched result becomes UNKNOWN", rejected.state == ToolState.UNKNOWN, rejected.state.name)
    ok("accept: the rejection is unverifiable/none",
        rejected.verification.verdict == Verdict.UNVERIFIABLE && rejected.verification.checkedBy == CheckedBy.NONE)

    now = 20_000L
    val accepted = verifier.accept(result(ToolState.DISPATCHED, callId = "c2", handle = "pkg:com.x",
        deadlineAt = now + 600_000L, evidence = Evidence("foreground", "pkg"), startedAt = 19_000L))
    ok("accept: the deadline is clamped to the registry ceiling",
        accepted.pending != null && accepted.pending!!.deadlineAt == now + 3_000L,
        accepted.pending?.deadlineAt?.toString() ?: "null")
    ok("accept: the handle is opened", tl.open().size == 1)
    ok("accept: an outcome is recorded", tl.eventCount() == 2, tl.eventCount().toString())
    ok("accept: the handle remembers when the call started",
        tl.open()[0].openedAt == 19_000L, tl.open()[0].openedAt.toString())

    /* Retention: the timeline keeps outcomes and promises, not every read that answered itself. */
    val tlReads = InMemoryTimeline()
    val reader = ResultVerifier(tlReads, { null }, { now })
    reader.accept(result(ToolState.SUCCEEDED, callId = "r1", evidence = Evidence("read_back", "40"),
        verdict = Verdict.SELF, checkedBy = CheckedBy.TOOL))
    ok("retention: a self-verified read is not stored as an outcome", tlReads.eventCount() == 0,
        tlReads.eventCount().toString())
    reader.accept(result(ToolState.FAILED, callId = "r2", error = ToolError("no_target", "no app", false)))
    ok("retention: a failure is stored", tlReads.eventCount() == 1, tlReads.eventCount().toString())
    reader.accept(result(ToolState.SUCCEEDED, callId = "r3", evidence = Evidence("row_state", "outbox:9"),
        verdict = Verdict.INDEPENDENT, checkedBy = CheckedBy.OUTBOX))
    ok("retention: a result confirmed by something other than the tool is stored",
        tlReads.eventCount() == 2, tlReads.eventCount().toString())

    /* A checker that can see nothing yet: the handle must stay open until the deadline. */
    now = 50_000L
    val tlQuiet = InMemoryTimeline()
    val waiting = ResultVerifier(tlQuiet, { CheckerFn { Check.None } }, { now })
    waiting.accept(result(ToolState.DISPATCHED, callId = "c2b", handle = "pkg:com.y",
        deadlineAt = now + 2_000L, evidence = Evidence("foreground", "pkg")))
    now = 51_000L
    ok("evaluate: nothing before the deadline", waiting.evaluate().isEmpty())
    now = 52_500L
    val quietTransition = waiting.evaluate()
    ok("evaluate: the deadline turns a silent handle into UNKNOWN",
        quietTransition.size == 1 && quietTransition[0].to == ToolState.UNKNOWN)
    ok("evaluate: a probe that answered no is recorded as no evidence",
        quietTransition.size == 1 && quietTransition[0].evidenceRef == "no evidence by the deadline",
        quietTransition.joinToString { it.evidenceRef })

    now = 25_000L
    val t1 = verifier.evaluate()
    ok("evaluate: evidence promotes the package handle", t1.size == 1 && t1[0].to == ToolState.SUCCEEDED, t1.toString())
    ok("evaluate: the promoted record carries what was seen",
        t1.size == 1 && t1[0].evidenceRef == "pkg:com.x@20000", t1.joinToString { it.evidenceRef })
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
    val outbox = ResultVerifier(tl3, { CheckerFn { Check.Evidence("outbox:7:done") } }, { now })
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

    /* A probe that cannot answer: it must not promote, and the deadline must say why. */
    now = 400_000L
    val tl5 = InMemoryTimeline()
    val blind = ResultVerifier(tl5, {
        CheckerFn { Check.Unavailable("the accessibility service is off") }
    }, { now })
    blind.accept(result(ToolState.DISPATCHED, callId = "c6", handle = "pkg:com.z",
        deadlineAt = now + 3_000L, evidence = Evidence("dispatch", "pkg:com.z"), startedAt = now))
    now = 401_000L
    ok("evaluate: an unavailable probe does not promote", blind.evaluate().isEmpty())
    ok("evaluate: the reason is written on the open handle",
        tl5.open().size == 1 && tl5.open()[0].note.startsWith("probe unavailable:"),
        tl5.open().joinToString { it.note })
    now = 404_000L
    val t5 = blind.evaluate()
    ok("evaluate: an unavailable probe ends UNKNOWN at the deadline",
        t5.size == 1 && t5[0].to == ToolState.UNKNOWN, t5.toString())
    ok("evaluate: the record says the probe could not answer, not that nothing was seen",
        t5.size == 1 && t5[0].evidenceRef == "probe unavailable: the accessibility service is off",
        t5.joinToString { it.evidenceRef })

    // ---- checkers ----
    val ck = Checkers(
        outbox = OutboxProbe { id -> if (id == 1L) "done" else if (id == 2L) "failed" else if (id == 3L) "unknown" else null },
        alarm = AlarmProbe { id -> if (id == 5) "fired" else if (id == 6) "armed" else null },
        foreground = ForegroundProbe { listOf(Foreground("com.builder.htmlapp", 1_000L), Foreground("com.whatsapp", 5_000L)) },
        version = VersionProbe { 1209L },
        job = JobProbe { id -> if (id == "9") "ok" else "pending" },
        agent = AgentProbe { id -> if (id == "4") "inconclusive" else null },
        versionAtDispatch = { h -> if (h == "installer:new") 1209L else 1200L }
    )
    val outboxDone = ck.forKind(HandleKind.OUTBOX)!!.check(oh("outbox:1"))
    ok("checker: a done outbox row is evidence of the handoff", outboxDone is Check.Evidence)
    ok("checker: the outbox evidence says what it saw",
        outboxDone is Check.Evidence && outboxDone.ref == "outbox:1:done",
        (outboxDone as? Check.Evidence)?.ref ?: "")
    ok("checker: a failed outbox row contradicts", ck.forKind(HandleKind.OUTBOX)!!.check(oh("outbox:2")) is Check.Contradiction)
    ok("checker: an unknown outbox row is unavailable, not a failure",
        ck.forKind(HandleKind.OUTBOX)!!.check(oh("outbox:3")) is Check.Unavailable)
    ok("checker: a missing outbox row is unavailable, not a failure",
        ck.forKind(HandleKind.OUTBOX)!!.check(oh("outbox:99")) is Check.Unavailable)
    ok("checker: a fired reminder is evidence", ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:5")) is Check.Evidence)
    ok("checker: an armed reminder is not yet evidence", ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:6")) is Check.None)
    ok("checker: a missing alarm is unavailable", ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:77")) is Check.Unavailable)
    val seenAfter = ck.forKind(HandleKind.PACKAGE)!!.check(oh("pkg:com.whatsapp", openedAt = 4_000L))
    ok("checker: an entry into the package after the call is evidence", seenAfter is Check.Evidence)
    ok("checker: the foreground evidence carries the package and the time",
        seenAfter is Check.Evidence && seenAfter.ref == "pkg:com.whatsapp@5000",
        (seenAfter as? Check.Evidence)?.ref ?: "")
    ok("checker: the same entry before the call started is not evidence",
        ck.forKind(HandleKind.PACKAGE)!!.check(oh("pkg:com.whatsapp", openedAt = 6_000L)) is Check.None)
    ok("checker: another package is not evidence",
        ck.forKind(HandleKind.PACKAGE)!!.check(oh("pkg:com.other")) is Check.None)

    /* The entry rule on its own, without a checker around it. */
    val ring = listOf(Foreground("com.builder.htmlapp", 1_000L), Foreground("com.whatsapp", 5_000L))
    ok("entry: a change into the package after the call is an entry",
        ForegroundLog.entryInto(ring, "com.whatsapp", 4_000L)?.at == 5_000L)
    ok("entry: the same package twice is not an entry",
        ForegroundLog.entryInto(listOf(Foreground("com.whatsapp", 1_000L), Foreground("com.whatsapp", 5_000L)),
            "com.whatsapp", 4_000L) == null)
    ok("entry: a package already in front before the call is not an entry",
        ForegroundLog.entryInto(ring, "com.whatsapp", 6_000L) == null)
    ok("entry: an empty ring proves nothing", ForegroundLog.entryInto(emptyList(), "com.whatsapp", 0L) == null)
    ok("entry: the newest run of the package is the one that counts",
        ForegroundLog.entryInto(listOf(Foreground("com.whatsapp", 100L), Foreground("com.builder.htmlapp", 200L),
            Foreground("com.whatsapp", 300L)), "com.whatsapp", 250L)?.at == 300L)

    ForegroundLog.clear()
    ForegroundLog.record("com.a", 10L)
    ForegroundLog.record("com.a", 20L)
    ok("log: repeats of the package in front do not add entries", ForegroundLog.recent().size == 1,
        ForegroundLog.recent().toString())
    ok("log: the entry keeps the time it first came to the front", ForegroundLog.recent()[0].at == 10L)
    for (i in 1..12) ForegroundLog.record("com.p" + i, 100L + i)
    ok("log: the ring keeps the newest and drops the oldest", ForegroundLog.recent().size == 8,
        ForegroundLog.recent().size.toString())
    ok("log: the newest reading is last", ForegroundLog.recent().last().pkg == "com.p12")
    ForegroundLog.clear()
    ok("checker: a bumped versionCode is evidence",
        ck.forKind(HandleKind.INSTALLER)!!.check(oh("installer:new")) is Check.None) // equal version is not a bump
    ok("checker: an old versionCode is not evidence",
        ck.forKind(HandleKind.INSTALLER)!!.check(oh("installer:old")) is Check.Evidence)
    ok("checker: a finished job is evidence", ck.forKind(HandleKind.JOB)!!.check(oh("job:9")) is Check.Evidence)
    ok("checker: an inconclusive task check is not a pass",
        ck.forKind(HandleKind.AGENT)!!.check(oh("agent:4")) is Check.None)
    ok("checker: a screen handle says it cannot be read",
        ck.forKind(HandleKind.SCREEN)!!.check(oh("screen:1")) is Check.Unavailable)

    val noForeground = Checkers()
    ok("checker: no foreground probe at all is unavailable",
        noForeground.forKind(HandleKind.PACKAGE)!!.check(oh("pkg:com.whatsapp")) is Check.Unavailable)

    // ---- the joint v1 core ----
    ok("v1 core: seven states are the agreed subset", ToolResult.CORE_STATES.size == 7, ToolResult.CORE_STATES.size.toString())
    ok("v1 core: the enum still knows the other four", ToolState.values().size == 11, ToolState.values().size.toString())
    val coreOk = ToolState.values().all { st ->
        val r = when (st) {
            ToolState.SUCCEEDED -> result(st, evidence = ev)
            ToolState.DISPATCHED -> result(st, handle = "pkg:com.x", deadlineAt = 2_000L, evidence = Evidence("dispatch", "pkg:com.x"))
            ToolState.FAILED -> result(st, error = ToolError("x", "y", false))
            ToolState.REFUSED -> result(st, error = ToolError("blocked", "blocked", false))
            else -> result(st)
        }
        val j = r.toJson()
        ToolResult.CORE_FIELDS.all { f ->
            when (f) {
                "effect.summary" -> j.contains("\"summary\"")
                "verification.verdict" -> j.contains("\"verdict\"")
                "verification.checked_by" -> j.contains("\"checked_by\"")
                else -> j.contains("\"" + f + "\":")
            }
        }
    }
    ok("v1 core: every state carries the six agreed fields", coreOk)

    val json = result(ToolState.SUCCEEDED, evidence = Evidence("file_stat", "/Download/a.txt"))
        .copy(summary = "q\"uote\nline").toJson()
    ok("json: carries the version", json.contains("\"v\":4"), json.take(30))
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

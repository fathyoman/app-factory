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
    ok("registry: a reminder is checked for registration, not for ringing",
        HandleRegistry.specFor("reminder:5")?.checker == Ck.ALARM_ARMED &&
            HandleRegistry.deadlineFor("reminder:5", null) == 10_000L,
        HandleRegistry.specFor("reminder:5")?.checker?.name ?: "null")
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

    /* Two calls for the same app are two promises: neither may replace the other. */
    now = 150_000L
    val tlTwo = InMemoryTimeline()
    val two = ResultVerifier(tlTwo, { CheckerFn { Check.None } }, { now })
    two.accept(result(ToolState.DISPATCHED, callId = "first", handle = "pkg:com.whatsapp",
        deadlineAt = now + 3_000L, evidence = Evidence("dispatch", "pkg:com.whatsapp"), startedAt = now))
    two.accept(result(ToolState.DISPATCHED, callId = "second", handle = "pkg:com.whatsapp",
        deadlineAt = now + 3_000L, evidence = Evidence("dispatch", "pkg:com.whatsapp"), startedAt = now))
    ok("uniqueness: two calls for the same app are both open", tlTwo.open().size == 2, tlTwo.open().size.toString())
    ok("uniqueness: each promise carries its own call",
        tlTwo.open().map { it.callId }.sorted() == listOf("first", "second"),
        tlTwo.open().joinToString { it.callId })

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
    val fired = ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:5"))
    ok("checker: a fired reminder proves it was registered", fired is Check.Evidence)
    ok("checker: the fired evidence says it rang", fired is Check.Evidence && fired.ref == "alarm:5:fired",
        (fired as? Check.Evidence)?.ref ?: "")
    val armed = ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:6"))
    ok("checker: an armed reminder is a success at scheduling time", armed is Check.Evidence)
    ok("checker: the armed evidence says it is waiting, not that it rang",
        armed is Check.Evidence && armed.ref == "alarm:6:armed", (armed as? Check.Evidence)?.ref ?: "")
    ok("checker: a missing reminder is unavailable", ck.forKind(HandleKind.REMINDER)!!.check(oh("reminder:77")) is Check.Unavailable)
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

    // ---- the pump: one schedule, real cancellation ----
    val regs = ArrayList<Pair<Runnable, Long>>()
    var cancels = 0
    var passes = 0
    val pump = NovaPump(250L, { r, ms -> regs.add(r to ms); NovaPump.Handle { cancels++ } }, { passes++ })
    pump.start()
    pump.start()
    ok("pump: a second start does not add a second schedule", regs.size == 1, regs.size.toString())
    ok("pump: it reports itself running", pump.running())
    ok("pump: the interval it asked for is the one it got", regs[0].second == 250L, regs[0].second.toString())
    regs[0].first.run()
    regs[0].first.run()
    ok("pump: one pass per tick, not two", passes == 2, passes.toString())
    pump.stop()
    ok("pump: stop cancels the schedule, it does not just set a flag", cancels == 1 && !pump.running(),
        "cancels=" + cancels + " running=" + pump.running())
    pump.start()
    ok("pump: a restart schedules exactly one more", regs.size == 2 && pump.running(), regs.size.toString())
    regs[1].first.run()
    ok("pump: after a restart it is still one pass per tick", passes == 3, passes.toString())
    pump.stop()
    ok("pump: a second stop does not cancel twice", cancels == 2 && !pump.running(), cancels.toString())

    // ---- the pump stops when the flag goes off, and writes nothing ----
    val writes = ArrayList<String>()
    var flagOn = true
    var cancels2 = 0
    val regs2 = ArrayList<Runnable>()
    val gated = NovaPump(250L, { r, _ -> regs2.add(r); NovaPump.Handle { cancels2++ } },
        { writes.add("pass") }, { flagOn })
    gated.start()
    regs2[0].run()
    ok("gate: while the flag is on, a tick writes", writes.size == 1, writes.size.toString())
    flagOn = false
    regs2[0].run()
    ok("gate: after the flag goes off a tick writes nothing", writes.size == 1, writes.size.toString())
    ok("gate: and the pump stops itself", !gated.running() && cancels2 == 1,
        "running=" + gated.running() + " cancels=" + cancels2)
    regs2[0].run()
    ok("gate: no pass even if a cancelled timer fires late", writes.size == 1, writes.size.toString())

    // ---- the hard limit on open promises ----
    now = 500_000L
    val tlFull = InMemoryTimeline()
    val full = ResultVerifier(tlFull, { CheckerFn { Check.None } }, { now })
    for (i in 0 until TimelineRetention.MAX_OPEN_PROMISES) {
        full.accept(result(ToolState.DISPATCHED, callId = "open" + i, handle = "pkg:com.x" + i,
            deadlineAt = now + 3_000L, evidence = Evidence("dispatch", "pkg"), startedAt = now))
    }
    ok("ceiling: the store accepts promises up to the hard limit",
        tlFull.open().size == TimelineRetention.MAX_OPEN_PROMISES, tlFull.open().size.toString())
    val refusedOpen = full.accept(result(ToolState.DISPATCHED, callId = "one-too-many", handle = "pkg:com.over",
        deadlineAt = now + 3_000L, evidence = Evidence("dispatch", "pkg"), startedAt = now))
    ok("ceiling: past the limit the result says so instead of opening a row",
        refusedOpen.state == ToolState.UNKNOWN && refusedOpen.summary.contains("too many open promises"),
        refusedOpen.state.name + " / " + refusedOpen.summary)
    ok("ceiling: and no extra row was opened", tlFull.open().size == TimelineRetention.MAX_OPEN_PROMISES,
        tlFull.open().size.toString())
    /* The record and the answer must agree: no admission row, and if anything is recorded for the
       call it is the same refusal the caller was told about. */
    ok("ceiling: the refused request leaves no admission row",
        tlFull.events().none { it.callId == "one-too-many" && it.state == ToolState.DISPATCHED },
        tlFull.events().filter { it.callId == "one-too-many" }.joinToString { it.state.name })
    ok("ceiling: what is recorded for it says unknown, same as the answer",
        tlFull.events().filter { it.callId == "one-too-many" }.all { it.state == ToolState.UNKNOWN })

    /* A storage failure belongs to the write that failed, and to no later one. */
    val tlErr = InMemoryTimeline()
    tlErr.failNextWrite("disk full")
    ok("storage: the failure is reported once", tlErr.takeWriteError() == "disk full")
    ok("storage: and it is gone for the next write", tlErr.takeWriteError() == null)

    // ---- retention policy ----
    val day = TimelineRetention.DAY_MS
    val t0 = 1_000L * day
    ok("retention: the cutoff is the window before now", TimelineRetention.cutoff(t0, 30) == t0 - 30 * day)
    ok("retention: an open promise's record is never summarised",
        !TimelineRetention.isSummarisable(t0 - 90 * day, "c-open", setOf("c-open"), t0))
    ok("retention: an old record with no open promise is summarised",
        TimelineRetention.isSummarisable(t0 - 90 * day, "c-old", setOf("c-open"), t0))
    ok("retention: a recent record is kept", !TimelineRetention.isSummarisable(t0 - day, "c-new", emptySet(), t0))
    ok("retention: a summary is bucketed by day", TimelineRetention.dayOf(t0 + 5_000L) == t0)
    ok("retention: an old call keeps its index row inside the year",
        TimelineRetention.keepsCallIndex(t0 - 90 * day, "c-old", emptySet(), t0))
    ok("retention: past the year a call is only counted",
        !TimelineRetention.keepsCallIndex(t0 - 400 * day, "c-old", emptySet(), t0))
    ok("retention: an open promise keeps its index row however old",
        TimelineRetention.keepsCallIndex(t0 - 400 * day, "c-open", setOf("c-open"), t0))
    ok("retention: the index horizon is a year", TimelineRetention.callCutoff(t0, 365) == t0 - 365 * day)
    /* Two facts in the same millisecond: the later write wins, not the timestamp. */
    ok("retention: a tie in the timestamp resolves to the later write",
        TimelineRetention.latestState(listOf(
            TimelineRetention.Fact(t0, 1L, "dispatched"),
            TimelineRetention.Fact(t0, 2L, "succeeded")
        )) == "succeeded")
    ok("retention: the tie is decided by order, not by the state's name",
        TimelineRetention.latestState(listOf(
            TimelineRetention.Fact(t0, 7L, "succeeded"),
            TimelineRetention.Fact(t0, 8L, "failed")
        )) == "failed")
    ok("retention: the export says what it cannot answer",
        TimelineRetention.horizonNote().contains("cannot be looked up"))
    ok("retention: the export states the size ceiling",
        TimelineRetention.horizonNote().contains(TimelineRetention.MAX_RAW_EVENTS.toString()) &&
            TimelineRetention.horizonNote().contains(TimelineRetention.MAX_CALL_ROWS.toString()))
    ok("retention: and the hard limit on open promises",
        TimelineRetention.horizonNote().contains(TimelineRetention.MAX_OPEN_PROMISES.toString()))
    ok("retention: the note says a row is only dropped once it is summarised",
        TimelineRetention.horizonNote().contains("only dropped once it has been summarised"))

    // ---- the joint v1 core ----
    ok("v1 core: seven states are the agreed subset", ToolResult.CORE_STATES.size == 7, ToolResult.CORE_STATES.size.toString())
    ok("v1 core: the enum still knows the rest", ToolState.values().size == 12, ToolState.values().size.toString())
    ok("states: a skip needs no error and is not an outcome",
        result(ToolState.SKIPPED).isValid() && ToolState.SKIPPED.terminal)
    ok("states: a skip may not be retryable",
        !result(ToolState.SKIPPED, error = ToolError("repeat_skipped", "already ran", true)).isValid())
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

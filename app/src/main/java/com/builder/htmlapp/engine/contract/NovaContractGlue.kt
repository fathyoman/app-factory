package com.builder.htmlapp.engine.contract

import android.content.Context
import android.os.Build
import org.json.JSONObject

/**
 * The Android side of the contract: builds the verifier with the probes this build can actually
 * answer, and turns the page's JSON into a ToolResult.
 *
 * Every probe that cannot answer returns null, which becomes Check.None: the handle waits and ends
 * as UNKNOWN. Nothing here guesses.
 *
 * What is wired today: the outbox row (read only), the accessibility service's current package, and
 * the installed versionCode. Alarms, local jobs and build runs have no probe yet, so a reminder or a
 * build handle ends UNKNOWN at its deadline rather than pretending.
 */
object NovaContractGlue {

    private const val PREFS = "nova_contract"
    private const val FLAG = "enabled"

    /** Four passes a second is enough for a two-second deadline and costs nothing while idle. */
    private const val TICK_MS = 250L

    @Volatile private var appCtx: Context? = null
    @Volatile private var verifier: ResultVerifier? = null
    @Volatile private var timeline: SqliteTimeline? = null

    /* Handles live for two to three seconds and the page is not visible while the app it opened is
       in front, so a pass driven by the page would arrive after every deadline. The verifier keeps
       its own clock here: one schedule at a time, cancelled for real when nothing is open. */
    @Volatile private var lastCompact = 0L

    private val exec = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "nova-contract-pump").apply { isDaemon = true }
    }

    private val pump = NovaPump(
        TICK_MS,
        { runnable, ms ->
            val f = exec.scheduleWithFixedDelay(runnable, ms, ms, java.util.concurrent.TimeUnit.MILLISECONDS)
            NovaPump.Handle { f.cancel(false) }
        },
        {
            try {
                verifier?.evaluate()
                if (timeline?.open()?.isEmpty() != false) stopPump()
            } catch (t: Throwable) { stopPump() }
        },
        { val c = appCtx; c != null && enabled(c) }
    )

    private fun ensurePump() { pump.start() }
    private fun stopPump() { pump.stop() }

    @Synchronized
    fun install(ctx: Context): ResultVerifier {
        verifier?.let { return it }
        val app = ctx.applicationContext
        appCtx = app
        val checkers = Checkers(
            outbox = OutboxProbe { id ->
                try { com.builder.htmlapp.outbox.Outbox.get(app).get(id)?.state } catch (t: Throwable) { null }
            },
            /* The ring the service keeps: what came to the front, and when. The checker looks for
               an entry, not a snapshot, so an app that was already in front cannot pass. */
            foreground = ForegroundProbe { try { ForegroundLog.recent() } catch (t: Throwable) { emptyList() } },
            /* The app's own record of what it armed, because the OS will not answer that question. */
            alarm = AlarmProbe { id ->
                try { com.builder.htmlapp.MainActivity.reminderState(app, id) } catch (t: Throwable) { null }
            },
            version = VersionProbe { versionCode(app) }
        )
        val tl = SqliteTimeline(app)
        timeline = tl
        val v = ResultVerifier(tl, { kind -> checkers.forKind(kind) }, { System.currentTimeMillis() })
        verifier = v
        return v
    }

    /** Off until the owner turns it on, and the only authority: the page can veto, not enable. */
    fun enabled(ctx: Context): Boolean =
        try { ctx.getSharedPreferences(PREFS, 0).getBoolean(FLAG, false) } catch (t: Throwable) { false }

    /** The one writer for the flag, so a settings row can turn the contract on and off. */
    fun setEnabled(ctx: Context, on: Boolean): Boolean = try {
        appCtx = ctx.applicationContext
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(FLAG, on).apply()
        /* Turning it off stops the pump here as well: the next tick would stop it anyway, and this
           way there is no window in which a disabled contract writes anything. */
        if (!on) stopPump()
        true
    } catch (t: Throwable) { false }

    /**
     * The reminder rang. A separate fact from "it was registered", at a separate moment, so it gets
     * its own record instead of changing the scheduling outcome after the fact.
     */
    fun noteReminderFired(ctx: Context, id: Int, at: Long) {
        if (!enabled(ctx)) return
        try {
            val tl = timeline ?: SqliteTimeline(ctx.applicationContext).also { timeline = it }
            tl.append(TimelineEvent("reminder:" + id + "@" + at, "reminder", ToolState.SUCCEEDED, at, "the reminder fired"))
        } catch (t: Throwable) { }
    }

    fun accept(ctx: Context, json: String): String {
        if (!enabled(ctx)) return ""
        val v = install(ctx)
        val parsed = parse(json)
        if (parsed == null) {
            return ToolResult.unknown("", "", "unknown", System.currentTimeMillis(), "unreadable result from the page").toJson()
        }
        /* Anything left over belongs to an earlier call, not to this one. */
        timeline?.takeWriteError()
        var kept = v.accept(parsed)
        if (kept.state == ToolState.DISPATCHED) ensurePump()
        /* A store that could not write this result is a fact about this result, and only this one. */
        val err = timeline?.takeWriteError()
        if (err != null) kept = kept.copy(gate = kept.gate + ("storage" to ("failed: " + err)))
        maybeCompact()
        return kept.toJson()
    }

    fun evaluate(ctx: Context): String {
        if (!enabled(ctx)) return ""
        val v = install(ctx)
        val out = StringBuilder("[")
        var first = true
        for (t in v.evaluate()) {
            if (!first) out.append(',')
            first = false
            out.append("{\"call_id\":\"").append(esc(t.callId)).append("\",\"handle\":\"").append(esc(t.handle))
                .append("\",\"from\":\"").append(t.from.name.lowercase()).append("\",\"to\":\"")
                .append(t.to.name.lowercase()).append("\",\"at\":").append(t.at)
                .append(",\"evidence\":\"").append(esc(t.evidenceRef)).append("\"}")
        }
        return out.append(']').toString()
    }

    /** The time policy runs at most once an hour, and never touches a record an open promise owns. */
    private fun maybeCompact() {
        val now = System.currentTimeMillis()
        if (now - lastCompact < 60L * 60L * 1000L) return
        lastCompact = now
        try { timeline?.compact(now) } catch (t: Throwable) { }
    }

    /** Everything still stored, for a person who wants the record in their hands. */
    fun export(ctx: Context): String = try {
        val tl = timeline ?: SqliteTimeline(ctx.applicationContext).also { timeline = it }
        tl.export()
    } catch (t: Throwable) {
        "{\"handles\":[],\"events\":[],\"daily\":[],\"last_write_error\":\"export failed\"}"
    }

    fun pending(ctx: Context): String {
        if (!enabled(ctx)) return "[]"
        val v = install(ctx)
        val out = StringBuilder("[")
        var first = true
        val tl = timeline ?: SqliteTimeline(ctx.applicationContext).also { timeline = it }
        for (h in tl.open()) {
            if (!first) out.append(',')
            first = false
            out.append("{\"handle\":\"").append(esc(h.handle)).append("\",\"kind\":\"")
                .append(h.kind.name.lowercase()).append("\",\"deadline_at\":").append(h.deadlineAt)
                .append(",\"state\":\"").append(h.state.name.lowercase()).append("\"}")
        }
        return out.append(']').toString()
    }

    /** The page's result, read field by field. A malformed one becomes null, never a half result. */
    private fun parse(json: String): ToolResult? = try {
        val o = JSONObject(json)
        val eff = o.optJSONObject("effect")
        val ev = o.optJSONObject("evidence")
        val pend = o.optJSONObject("pending")
        val ver = o.optJSONObject("verification")
        val err = o.optJSONObject("error")
        val data = LinkedHashMap<String, String>()
        val dataObj = eff?.optJSONObject("data")
        if (dataObj != null) for (k in dataObj.keys()) data[k] = dataObj.optString(k, "")
        ToolResult(
            callId = o.optString("call_id", ""),
            capabilityId = o.optString("capability_id", ""),
            tool = o.optString("tool", ""),
            state = state(o.optString("state", "unknown")),
            startedAt = o.optLong("started_at", 0L),
            endedAt = if (o.has("ended_at")) o.optLong("ended_at", 0L) else null,
            summary = eff?.optString("summary", "") ?: "",
            data = data,
            evidence = if (ev == null) null else Evidence(ev.optString("kind", ""), ev.optString("ref", "")),
            pending = if (pend == null) null else Pending(
                pend.optString("handle", ""), pend.optLong("deadline_at", 0L),
                pend.optString("deadline_owner", Pending.DEADLINE_OWNER)
            ),
            verification = Verification(
                verdict = verdict(ver?.optString("verdict", "unverifiable") ?: "unverifiable"),
                checker = checker(ver?.optString("checker", "none") ?: "none"),
                verifier = ver?.optString("verifier", "central-verifier") ?: "central-verifier",
                checkedBy = checkedBy(ver?.optString("checked_by", "none") ?: "none")
            ),
            error = if (err == null) null else ToolError(
                err.optString("code", "exception"), err.optString("message", ""), err.optBoolean("retryable", false)
            )
        )
    } catch (t: Throwable) { null }

    private fun state(s: String): ToolState =
        ToolState.values().firstOrNull { it.name.equals(s, ignoreCase = true) } ?: ToolState.UNKNOWN

    private fun verdict(s: String): Verdict =
        Verdict.values().firstOrNull { it.name.equals(s, ignoreCase = true) } ?: Verdict.UNVERIFIABLE

    private fun checker(s: String): Checker =
        Checker.values().firstOrNull { it.name.equals(s, ignoreCase = true) } ?: Checker.NONE

    private fun checkedBy(s: String): CheckedBy =
        CheckedBy.values().firstOrNull { it.name.equals(s, ignoreCase = true) } ?: CheckedBy.NONE

    private fun versionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (t: Throwable) { 0L }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}

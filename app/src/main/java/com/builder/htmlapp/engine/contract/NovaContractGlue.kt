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

    @Volatile private var verifier: ResultVerifier? = null
    @Volatile private var timeline: SqliteTimeline? = null

    /** Off until the owner turns it on. The page has its own flag, and both must be on. */
    fun enabled(ctx: Context): Boolean =
        try { ctx.getSharedPreferences(PREFS, 0).getBoolean(FLAG, false) } catch (t: Throwable) { false }

    @Synchronized
    fun install(ctx: Context): ResultVerifier {
        verifier?.let { return it }
        val app = ctx.applicationContext
        val checkers = Checkers(
            outbox = OutboxProbe { id ->
                try { com.builder.htmlapp.outbox.Outbox.get(app).get(id)?.state } catch (t: Throwable) { null }
            },
            foreground = ForegroundProbe {
                try {
                    val pkg = com.builder.htmlapp.NovaAccessibilityService.lastPackage
                    val at = com.builder.htmlapp.NovaAccessibilityService.lastPackageAt
                    if (pkg.isNullOrEmpty() || at <= 0L) null else Foreground(pkg, at)
                } catch (t: Throwable) { null }
            },
            version = VersionProbe { versionCode(app) }
        )
        val tl = SqliteTimeline(app)
        timeline = tl
        val v = ResultVerifier(tl, { kind -> checkers.forKind(kind) }, { System.currentTimeMillis() })
        verifier = v
        return v
    }

    fun accept(ctx: Context, json: String): String {
        val v = install(ctx)
        val parsed = parse(json)
        if (parsed == null) {
            return ToolResult.unknown("", "", "unknown", System.currentTimeMillis(), "unreadable result from the page").toJson()
        }
        return v.accept(parsed).toJson()
    }

    fun evaluate(ctx: Context): String {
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

    fun pending(ctx: Context): String {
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

package com.builder.htmlapp.engine

import java.io.File
import org.json.JSONObject

/**
 * Action log for the tool loop (idea from the AndroidAIAgent project, rewritten for Nova).
 * One JSON line per tool step: when, which tool, outcome, short detail. Args and results are cut
 * to 200 chars so the log cannot grow or hold a whole page of text. Stored in the app's private dir.
 */
class ActionLog(private val file: File?, private val maxKept: Int = 200) {
    /** [INCONCLUSIVE]: الفعل اتنفذ بس النتيجة مش متحقق منها (شوف [TaskCheck]). */
    enum class Outcome { OK, FAILED, DENIED, REFUSED, UNKNOWN_TOOL, INCONCLUSIVE }

    data class Entry(val ts: Long, val tool: String, val args: String, val outcome: Outcome, val detail: String)

    private val entries = ArrayList<Entry>()

    init {
        if (file != null && file.exists()) {
            try {
                file.readLines().takeLast(maxKept).forEach { line ->
                    try {
                        val o = JSONObject(line)
                        entries.add(Entry(o.getLong("ts"), o.getString("tool"), o.getString("args"),
                            Outcome.valueOf(o.getString("outcome")), o.getString("detail")))
                    } catch (_: Exception) { /* skip a damaged line */ }
                }
            } catch (_: Exception) { }
        }
    }

    @Synchronized
    fun record(tool: String, args: String, outcome: Outcome, detail: String, now: Long = System.currentTimeMillis()) {
        val e = Entry(now, tool.take(60), args.take(200), outcome, detail.take(200))
        entries.add(e)
        while (entries.size > maxKept) entries.removeAt(0)
        try {
            file?.appendText(JSONObject().put("ts", e.ts).put("tool", e.tool).put("args", e.args)
                .put("outcome", e.outcome.name).put("detail", e.detail).toString() + "\n")
        } catch (_: Exception) { }
    }

    @Synchronized fun last(n: Int): List<Entry> = entries.takeLast(n.coerceIn(1, maxKept))

    @Synchronized fun size(): Int = entries.size

    @Synchronized
    fun clear() {
        entries.clear()
        try { file?.delete() } catch (_: Exception) { }
    }

    /** Text for `/log`. */
    fun viewText(n: Int = 10): String {
        val l = last(n)
        if (entries.isEmpty()) return "سجل الأدوات فاضي"
        return l.joinToString("\n") { "• ${it.outcome} ${it.tool} ${it.args} ${if (it.detail.isNotEmpty()) "-> " + it.detail else ""}".trim() }
    }

    companion object {
        /** `/log` front end: empty or a number shows the last entries, `clear yes` wipes. */
        fun handle(arg: String, log: ActionLog): String {
            val a = arg.trim().lowercase()
            return when {
                a.isEmpty() -> log.viewText(10)
                a.toIntOrNull() != null -> log.viewText(a.toInt())
                a == "clear yes" -> { log.clear(); "سجل الأدوات اتمسح" }
                a == "clear" -> "ده بيمسح السجل. اكتب: /log clear yes"
                else -> "/log [عدد] | clear yes"
            }
        }
    }
}

package com.builder.htmlapp.nativeui

/**
 * Durable control plane for Nova's specialist agents.
 *
 * Agent definitions are data, never executable code. A definition can only name tool IDs
 * supplied by the host's allow-list. Runs have explicit states, idempotency keys, heartbeats,
 * append-only step records and a persisted final result.
 *
 * This class deliberately does not execute tools. A worker must obtain a definition through
 * [agent], enforce its tool allow-list and call [startRun]/[recordStep]/[completeRun] around
 * real execution. This separation prevents a saved agent description from becoming code.
 */
class AgentFactoryCore(
    private val store: NovaStore,
    private val allowedToolIds: Set<String>,
    private val now: () -> Long = System::currentTimeMillis,
    private val toolDescriptions: Map<String, String> = emptyMap()
) {
    data class Agent(
        val id: Long, val name: String, val role: String, val goal: String,
        val tools: List<String>, val status: String, val version: Int
    )

    data class Run(
        val id: Long, val agentId: Long, val requestKey: String, val goal: String,
        val status: String, val attempt: Int, val maxSteps: Int,
        val result: String, val error: String, val createdAt: Long,
        val startedAt: Long, val finishedAt: Long, val heartbeatAt: Long
    )

    data class Step(
        val id: Long, val runId: Long, val seq: Int, val kind: String,
        val toolId: String, val status: String, val input: String, val output: String
    )

    data class Memory(val id: Long, val agentId: Long, val key: String, val value: String, val sourceRunId: Long)

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        data class Error(val code: String, val message: String) : Result<Nothing>()
    }

    companion object {
        const val AGENT_ACTIVE = "active"
        const val AGENT_PAUSED = "paused"
        const val QUEUED = "queued"
        const val RUNNING = "running"
        const val SUCCEEDED = "succeeded"
        const val FAILED = "failed"
        const val CANCELLED = "cancelled"
        const val MAX_NAME = 60
        const val MAX_ROLE = 500
        const val MAX_GOAL = 2000
        const val MAX_SUMMARY = 1000
        const val DEFAULT_STEPS = 8
        const val MAX_STEPS = 32
        private val ID = Regex("^[a-zA-Z0-9_.-]{1,80}$")
    }

    /** No fixed number of agent definitions; SQLite is the durable registry. */
    @Synchronized
    fun createAgent(name: String, role: String, goal: String, tools: List<String>): Result<Agent> {
        val n = name.trim()
        val r = role.trim()
        val g = goal.trim()
        if (n.isEmpty() || n.length > MAX_NAME) return error("bad_name", "اسم الوكيل لازم يكون من 1 إلى 60 حرف.")
        if (r.isEmpty() || r.length > MAX_ROLE) return error("bad_role", "تخصص الوكيل مطلوب وبحد أقصى 500 حرف.")
        if (g.isEmpty() || g.length > MAX_GOAL) return error("bad_goal", "هدف الوكيل مطلوب وبحد أقصى 2000 حرف.")
        if (tools.isEmpty()) return error("no_tools", "اختار أداة آمنة واحدة على الأقل للوكيل.")
        if (tools.size > 80 || tools.any { !ID.matches(it) }) return error("bad_tools", "قائمة الأدوات فيها معرّف غير صالح.")
        val unknown = tools.distinct().filterNot { it in allowedToolIds }
        if (unknown.isNotEmpty()) return error("tool_not_allowed", "أدوات غير مسموحة: " + unknown.joinToString(", "))
        val stamp = now()
        val id = store.insert("agents", mapOf(
            "name" to n, "role" to r, "goal" to g, "tools" to tools.distinct().joinToString(","),
            "status" to AGENT_ACTIVE, "created_ts" to stamp, "updated_ts" to stamp, "version" to 1
        ))
        if (id <= 0L) return error("write_failed", "قاعدة البيانات لم تؤكد إنشاء الوكيل.")
        val row = store.read("agents", id) ?: return error("verify_failed", "الوكيل اتكتب لكن تعذرت قراءة التحقق.")
        val agent = row.toAgent()
        event(0L, "info", "agent_created", "Created agent " + id)
        return Result.Ok(agent)
    }


    fun allowedTools(): List<String> = allowedToolIds.sorted()

    fun toolCatalog(): List<String> = allowedToolIds.sorted().map { id -> id + " — " + (toolDescriptions[id] ?: "ذاكرة خاصة بالوكيل") }

    /** Private-to-agent durable memory. Values are short verified summaries, never executable instructions. */
    @Synchronized
    fun remember(agentId: Long, key: String, value: String, sourceRunId: Long = 0L): Result<Memory> {
        if (agent(agentId) == null) return error("agent_not_found", "الوكيل مش موجود.")
        val k = key.trim()
        val v = value.trim()
        if (k.isEmpty() || k.length > 100) return error("bad_memory_key", "عنوان الذاكرة مطلوب وبحد أقصى 100 حرف.")
        if (v.isEmpty() || v.length > 3000) return error("bad_memory_value", "محتوى الذاكرة مطلوب وبحد أقصى 3000 حرف.")
        val secret = Regex("(?i)(password|passcode|otp|api[_ -]?key|access[_ -]?token)\\s*[:=]")
        if (secret.containsMatchIn(v) || v.contains("كلمة السر") || v.contains("رمز التحقق"))
            return error("secret_refused", "مش هحفظ كلمة سر أو رمز تحقق في ذاكرة الوكيل.")
        if (sourceRunId > 0L && run(sourceRunId)?.agentId != agentId)
            return error("run_mismatch", "مصدر الذاكرة مش تابع للوكيل ده.")
        val existing = store.readAll("agent_memory").firstOrNull {
            it.text("agent_id") == agentId.toString() && it.text("memory_key") == k
        }
        val stamp = now()
        val id = if (existing == null) {
            store.insert("agent_memory", mapOf(
                "agent_id" to agentId, "memory_key" to k, "memory_value" to v,
                "source_run_id" to sourceRunId, "created_ts" to stamp, "updated_ts" to stamp
            ))
        } else {
            val changed = store.update("agent_memory", existing.id, mapOf(
                "memory_value" to v, "source_run_id" to sourceRunId, "updated_ts" to stamp
            ))
            if (changed == 1) existing.id else -1L
        }
        if (id <= 0L) return error("write_failed", "ماقدرتش أحفظ ذاكرة الوكيل.")
        val row = store.read("agent_memory", id) ?: return error("verify_failed", "تعذر التحقق من الذاكرة.")
        event(sourceRunId, "info", "agent_memory_saved", "Memory saved for agent " + agentId)
        return Result.Ok(Memory(row.id, agentId, row.text("memory_key"), row.text("memory_value"), row.number("source_run_id")))
    }

    fun recall(agentId: Long, query: String = "", limit: Int = 20): List<Memory> {
        if (agent(agentId) == null) return emptyList()
        val q = query.trim().lowercase()
        return store.readAll("agent_memory")
            .filter { it.text("agent_id") == agentId.toString() }
            .filter { q.isEmpty() || it.text("memory_key").lowercase().contains(q) || it.text("memory_value").lowercase().contains(q) }
            .takeLast(limit.coerceIn(1, 100))
            .map { Memory(it.id, agentId, it.text("memory_key"), it.text("memory_value"), it.number("source_run_id")) }
    }

    fun agent(id: Long): Agent? = if (id <= 0L) null else store.read("agents", id)?.toAgent()

    fun agents(includePaused: Boolean = true): List<Agent> =
        store.readAll("agents").map { it.toAgent() }
            .filter { includePaused || it.status == AGENT_ACTIVE }

    @Synchronized
    fun setAgentPaused(id: Long, paused: Boolean): Result<Agent> {
        val current = agent(id) ?: return error("not_found", "الوكيل مش موجود.")
        val status = if (paused) AGENT_PAUSED else AGENT_ACTIVE
        if (store.update("agents", id, mapOf("status" to status, "updated_ts" to now())) != 1)
            return error("write_failed", "ماقدرتش أغيّر حالة الوكيل.")
        val updated = agent(id) ?: return error("verify_failed", "تعذر التحقق من الحالة الجديدة.")
        event(0L, "info", "agent_status", "Agent " + id + " " + status)
        return Result.Ok(updated)
    }

    /** Idempotency: repeating the same request key returns the original run, never duplicates it. */
    @Synchronized
    fun enqueue(agentId: Long, requestKey: String, goal: String, maxSteps: Int = DEFAULT_STEPS): Result<Run> {
        val a = agent(agentId) ?: return error("agent_not_found", "الوكيل مش موجود.")
        if (a.status != AGENT_ACTIVE) return error("agent_paused", "الوكيل متوقف؛ فعّله قبل التشغيل.")
        val key = requestKey.trim()
        val task = goal.trim()
        if (key.isEmpty() || key.length > 100) return error("bad_request_key", "مفتاح الطلب مطلوب وبحد أقصى 100 حرف.")
        if (task.isEmpty() || task.length > MAX_GOAL) return error("bad_goal", "هدف التشغيل مطلوب وبحد أقصى 2000 حرف.")
        if (maxSteps !in 1..MAX_STEPS) return error("bad_budget", "حد الخطوات لازم يكون من 1 إلى " + MAX_STEPS + ".")
        val duplicate = store.readAll("agent_runs").firstOrNull {
            it.text("agent_id") == agentId.toString() && it.text("request_key") == key
        }
        if (duplicate != null) return Result.Ok(duplicate.toRun())
        val stamp = now()
        val id = store.insert("agent_runs", mapOf(
            "agent_id" to agentId, "request_key" to key, "goal" to task, "status" to QUEUED,
            "created_ts" to stamp, "started_ts" to 0L, "finished_ts" to 0L,
            "heartbeat_ts" to stamp, "attempt" to 0, "max_steps" to maxSteps,
            "result" to "", "error" to "", "parent_run_id" to 0L
        ))
        if (id <= 0L) return error("write_failed", "ماقدرتش أحفظ تشغيل الوكيل.")
        val run = store.read("agent_runs", id)?.toRun()
            ?: return error("verify_failed", "التشغيل اتكتب لكن تعذر التحقق منه.")
        event(id, "info", "run_queued", "Run queued for agent " + agentId)
        return Result.Ok(run)
    }

    @Synchronized
    fun startRun(runId: Long): Result<Run> {
        val run = run(runId) ?: return error("run_not_found", "التشغيل مش موجود.")
        if (run.status != QUEUED) return error("invalid_transition", "ماينفعش يبدأ تشغيل حالته " + run.status + ".")
        val stamp = now()
        if (store.update("agent_runs", runId, mapOf(
                "status" to RUNNING, "started_ts" to stamp, "heartbeat_ts" to stamp,
                "attempt" to (run.attempt + 1)
            )) != 1) return error("write_failed", "فشل بدء التشغيل.")
        val updated = run(runId) ?: return error("verify_failed", "تعذر التحقق من بدء التشغيل.")
        event(runId, "info", "run_started", "Run started")
        return Result.Ok(updated)
    }

    @Synchronized
    fun heartbeat(runId: Long): Result<Run> {
        val run = run(runId) ?: return error("run_not_found", "التشغيل مش موجود.")
        if (run.status != RUNNING) return error("invalid_transition", "التشغيل مش شغال.")
        if (store.update("agent_runs", runId, mapOf("heartbeat_ts" to now())) != 1)
            return error("write_failed", "فشل تحديث نبض التشغيل.")
        return run(runId)?.let { Result.Ok(it) } ?: error("verify_failed", "تعذر قراءة نبض التشغيل.")
    }

    @Synchronized
    fun recordStep(runId: Long, kind: String, toolId: String, status: String, input: String, output: String): Result<Step> {
        val run = run(runId) ?: return error("run_not_found", "التشغيل مش موجود.")
        if (run.status != RUNNING) return error("invalid_transition", "لا يمكن تسجيل خطوة خارج تشغيل نشط.")
        if (kind !in setOf("plan", "tool", "verify", "review")) return error("bad_step_kind", "نوع الخطوة غير معروف.")
        if (toolId.isNotBlank() && toolId !in allowedToolIds) return error("tool_not_allowed", "الأداة دي مش ضمن الأدوات المسموحة.")
        if (status !in setOf("started", "succeeded", "failed", "skipped")) return error("bad_step_status", "حالة الخطوة غير معروفة.")
        val seq = store.readAll("agent_steps").count { it.text("run_id") == runId.toString() } + 1
        if (seq > run.maxSteps * 3) return error("step_budget", "سجل الخطوات وصل للسقف المحدد.")
        val id = store.insert("agent_steps", mapOf(
            "run_id" to runId, "seq" to seq, "kind" to kind, "tool_id" to toolId,
            "status" to status, "input_summary" to input.take(MAX_SUMMARY),
            "output_summary" to output.take(MAX_SUMMARY), "created_ts" to now()
        ))
        if (id <= 0L) return error("write_failed", "فشل حفظ خطوة الوكيل.")
        heartbeat(runId)
        val row = store.read("agent_steps", id) ?: return error("verify_failed", "تعذر التحقق من الخطوة.")
        event(runId, if (status == "failed") "warning" else "info", "step_" + status, "Step " + seq + " " + kind)
        return Result.Ok(row.toStep())
    }

    @Synchronized
    fun completeRun(runId: Long, result: String): Result<Run> = finish(runId, SUCCEEDED, result.take(4000), "")

    @Synchronized
    fun failRun(runId: Long, code: String, message: String): Result<Run> =
        finish(runId, FAILED, "", (code + ": " + message).take(2000))

    @Synchronized
    fun cancelRun(runId: Long, reason: String): Result<Run> {
        val current = run(runId) ?: return error("run_not_found", "التشغيل مش موجود.")
        if (current.status != RUNNING && current.status != QUEUED)
            return error("invalid_transition", "ماينفعش تلغي تشغيل حالته " + current.status + ".")
        if (store.update("agent_runs", runId, mapOf(
                "status" to CANCELLED, "result" to "", "error" to reason.take(1000),
                "finished_ts" to now(), "heartbeat_ts" to now()
            )) != 1) return error("write_failed", "فشل إلغاء التشغيل.")
        val updated = run(runId) ?: return error("verify_failed", "تعذر التحقق من الإلغاء.")
        event(runId, "warning", "run_cancelled", reason.take(200))
        return Result.Ok(updated)
    }

    fun run(id: Long): Run? = if (id <= 0L) null else store.read("agent_runs", id)?.toRun()

    /** A process restart cannot safely resume an unknown in-flight tool call. Mark it interrupted. */
    @Synchronized
    fun recoverInterruptedRuns(): Int {
        var recovered = 0
        for (row in store.readAll("agent_runs").filter { it.text("status") == RUNNING }) {
            if (store.update("agent_runs", row.id, mapOf(
                    "status" to FAILED, "error" to "process_restarted: انقطع التشغيل مع إغلاق التطبيق؛ لم يُعاد تنفيذ أدواته تلقائيًا.",
                    "finished_ts" to now(), "heartbeat_ts" to now()
                )) == 1) {
                recovered++
                event(row.id, "warning", "run_interrupted", "Process restarted; execution was not replayed")
            }
        }
        return recovered
    }

    fun queuedRuns(limit: Int = 100): List<Run> =
        store.readAll("agent_runs").filter { it.text("status") == QUEUED }
            .take(limit.coerceIn(1, 500)).map { it.toRun() }

    fun runs(agentId: Long, limit: Int = 20): List<Run> =
        store.readAll("agent_runs").filter { it.text("agent_id") == agentId.toString() }
            .takeLast(limit.coerceIn(1, 100)).reversed().map { it.toRun() }

    fun steps(runId: Long): List<Step> =
        store.readAll("agent_steps").filter { it.text("run_id") == runId.toString() }
            .sortedBy { it.number("seq") }.map { it.toStep() }

    fun events(runId: Long, limit: Int = 50): List<StoreRecord> =
        store.readAll("agent_events").filter { it.text("run_id") == runId.toString() }
            .takeLast(limit.coerceIn(1, 200))

    private fun finish(id: Long, status: String, result: String, errorText: String): Result<Run> {
        val current = run(id) ?: return error("run_not_found", "التشغيل مش موجود.")
        if (current.status != RUNNING) return error("invalid_transition", "ماينفعش تنهي تشغيل حالته " + current.status + ".")
        if (store.update("agent_runs", id, mapOf(
                "status" to status, "result" to result, "error" to errorText,
                "finished_ts" to now(), "heartbeat_ts" to now()
            )) != 1) return error("write_failed", "فشل حفظ النتيجة النهائية.")
        val updated = run(id) ?: return error("verify_failed", "تعذر التحقق من النتيجة النهائية.")
        event(id, if (status == FAILED) "error" else "info", "run_" + status, status)
        return Result.Ok(updated)
    }

    private fun event(runId: Long, level: String, code: String, message: String) {
        store.insert("agent_events", mapOf("run_id" to runId, "ts" to now(), "level" to level, "code" to code, "message" to message.take(300)))
    }

    private fun StoreRecord.toAgent() = Agent(
        id, text("name"), text("role"), text("goal"),
        text("tools").split(",").map { it.trim() }.filter { it.isNotEmpty() },
        text("status"), number("version").toInt()
    )

    private fun StoreRecord.toRun() = Run(
        id, number("agent_id"), text("request_key"), text("goal"), text("status"),
        number("attempt").toInt(), number("max_steps").toInt(), text("result"), text("error"),
        number("created_ts"), number("started_ts"), number("finished_ts"), number("heartbeat_ts")
    )

    private fun StoreRecord.toStep() = Step(
        id, number("run_id"), number("seq").toInt(), text("kind"), text("tool_id"),
        text("status"), text("input_summary"), text("output_summary")
    )

    private fun <T> error(code: String, message: String): Result<T> = Result.Error(code, message)
}

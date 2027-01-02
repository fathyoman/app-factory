package com.builder.htmlapp.nativeui

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Bounded worker pool for an unbounded, persisted agent registry.
 * Definitions/runs live in SQLite; only a small number of workers execute simultaneously.
 * Queued runs remain in SQLite and can be resubmitted with [resumeQueued] after app startup.
 */
class AgentFleetRuntime(
    private val factory: AgentFactoryCore,
    private val executor: AgentExecutor,
    concurrency: Int = DEFAULT_CONCURRENCY
) {
    data class Checkpoint(
        val kind: String,
        val toolId: String = "",
        val status: String,
        val inputSummary: String = "",
        val outputSummary: String = ""
    )

    interface AgentExecutor {
        /** Must only use tools listed in agent.tools and must return a final summary grounded in its tool results. */
        fun execute(agent: AgentFactoryCore.Agent, run: AgentFactoryCore.Run,
                    checkpoint: (Checkpoint) -> Boolean): String
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 1
        const val MAX_CONCURRENCY = 4
    }

    private val pool: ExecutorService = Executors.newFixedThreadPool(concurrency.coerceIn(1, MAX_CONCURRENCY)) { task ->
        Thread(task, "nova-agent-worker").apply { isDaemon = true }
    }
    private val active = ConcurrentHashMap<Long, Boolean>()

    /** Queues a persisted run for execution. Duplicate submissions are ignored in this process. */
    fun dispatch(runId: Long): Boolean {
        if (runId <= 0L || active.putIfAbsent(runId, true) != null) return false
        val started = factory.startRun(runId)
        if (started !is AgentFactoryCore.Result.Ok) {
            active.remove(runId)
            return false
        }
        try {
            pool.execute { execute(started.value) }
            return true
        } catch (_: RejectedExecutionException) {
            factory.failRun(runId, "worker_rejected", "تعذر إدخال التشغيل في طابور التنفيذ.")
            active.remove(runId)
            return false
        }
    }

    /** Replays persisted queued runs after process restart; running runs are never replayed blindly. */
    fun resumeQueued(limit: Int = 100): Int {
        var count = 0
        for (run in factory.queuedRuns(limit)) if (dispatch(run.id)) count++
        return count
    }

    fun isActive(runId: Long): Boolean = active.containsKey(runId)

    fun cancel(runId: Long, reason: String = "أوقف المستخدم التشغيل"): AgentFactoryCore.Result<AgentFactoryCore.Run> {
        val result = factory.cancelRun(runId, reason)
        if (result is AgentFactoryCore.Result.Ok) active.remove(runId)
        return result
    }

    private fun execute(run: AgentFactoryCore.Run) {
        try {
            val agent = factory.agent(run.agentId)
                ?: throw IllegalStateException("agent_definition_missing")
            if (agent.status != AgentFactoryCore.AGENT_ACTIVE)
                throw IllegalStateException("agent_paused")
            val result = executor.execute(agent, run) checkpoint@{ cp ->
                val latest = factory.run(run.id) ?: return@checkpoint false
                if (latest.status != AgentFactoryCore.RUNNING) return@checkpoint false
                val used = factory.steps(run.id).size
                if (used >= run.maxSteps) return@checkpoint false
                factory.recordStep(run.id, cp.kind, cp.toolId, cp.status, cp.inputSummary, cp.outputSummary)
                    is AgentFactoryCore.Result.Ok
            }
            val latest = factory.run(run.id)
            if (latest?.status == AgentFactoryCore.RUNNING) factory.completeRun(run.id, result)
        } catch (t: Throwable) {
            val latest = factory.run(run.id)
            if (latest?.status == AgentFactoryCore.RUNNING)
                factory.failRun(run.id, t.javaClass.simpleName, t.message ?: "فشل تنفيذ الوكيل.")
        } finally {
            active.remove(run.id)
        }
    }

    fun shutdown() {
        pool.shutdown()
    }
}

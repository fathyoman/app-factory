package com.builder.htmlapp.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicBoolean

/** Result of a gate check. Same meaning as the main agent's gates. */
enum class GateVerdict { ALLOW, ASK, REFUSE }

/**
 * The gate every sub-agent action passes through. Production wiring must delegate to Nova's
 * RiskGate / AppPolicy / money refusal. Sub-agents cannot supply or replace a gate.
 */
fun interface ActionGate { fun check(action: String): GateVerdict }

/** Battery / RAM probe. When it says "constrained", no new sub-agent is started. */
fun interface ResourceProbe { fun constrained(): Boolean }

/** Lightweight sub-agent profile. No permission or gate fields exist, so none can be loosened. */
data class SubAgentSpec(val name: String, val skills: List<String>, val task: String)

enum class SubState { QUEUED, RUNNING, DONE, REFUSED, FAILED, KILLED }

class SubAgentRecord(val id: Int, val spec: SubAgentSpec) {
    @Volatile var state: SubState = SubState.QUEUED
    @Volatile var output: String = ""
}

/**
 * What a running sub-agent can use. Every action goes through [act], which applies the shared gate.
 * ASK is never auto-approved here: the caller's [confirm] (in-app confirmation) decides.
 */
class SubAgentContext internal constructor(
    val spec: SubAgentSpec,
    private val gate: ActionGate,
    private val confirm: (String) -> Boolean,
    private val killed: AtomicBoolean,
) {
    val isKilled: Boolean get() = killed.get()

    /** Returns true when the action may proceed. */
    fun act(action: String): Boolean {
        if (killed.get()) return false
        return when (gate.check(action)) {
            GateVerdict.ALLOW -> true
            GateVerdict.ASK -> confirm(action)
            GateVerdict.REFUSE -> false
        }
    }
}

fun interface SubAgentRunner { fun run(ctx: SubAgentContext): String }

/**
 * Registry + queue + bounded pool for sub-agents under Nova.
 * - up to [maxTotal] registered agents (default 1000), at most [maxConcurrent] running at once
 * - the constructor is private: build it with SubAgentOrchestrator.create, which always uses ProductionActionGate
 * - the same gate for all, checked at registration and again before start
 * - only skills in [allowedSkills] (the audited skill commands) are accepted
 * - [kill] is the kill switch: clears the queue, interrupts running agents, rejects new ones
 */
class SubAgentOrchestrator private constructor(
    private val gate: ActionGate,
    private val allowedSkills: Set<String>,
    private val runner: SubAgentRunner,
    private val confirm: (String) -> Boolean = { false },
    private val probe: ResourceProbe = ResourceProbe { false },
    val maxTotal: Int,
    val maxConcurrent: Int,
    private val limitProvider: (() -> Int)? = null,
) {
    companion object {
        /** The only public way to build the orchestrator. It always uses ProductionActionGate. */
        fun create(
            allowedSkills: Set<String>,
            runner: SubAgentRunner,
            confirm: (String) -> Boolean,
            allowedApps: () -> Set<String> = { AppPolicy.parse(null) },
            probe: ResourceProbe = ResourceProbe { false },
            maxConcurrent: Int = 2,
            limit: (() -> Int)? = null,
        ): SubAgentOrchestrator = SubAgentOrchestrator(
            ProductionActionGate(allowedApps), allowedSkills, runner, confirm, probe, 1000, maxConcurrent, limit,
        )

        /** Unit tests only (internal to the module). Never call from production code. */
        internal fun forTest(
            gate: ActionGate,
            allowedSkills: Set<String>,
            runner: SubAgentRunner,
            confirm: (String) -> Boolean = { false },
            probe: ResourceProbe = ResourceProbe { false },
            maxTotal: Int = 1000,
            maxConcurrent: Int = 2,
        ): SubAgentOrchestrator =
            SubAgentOrchestrator(gate, allowedSkills, runner, confirm, probe, maxTotal, maxConcurrent)
    }

    private val records = ConcurrentHashMap<Int, SubAgentRecord>()
    private val futures = ConcurrentHashMap<Int, Future<*>>()
    private val killed = AtomicBoolean(false)
    private val nextId = java.util.concurrent.atomic.AtomicInteger(1)
    // With an automatic limit the pool is sized to the hard ceiling and the limit decides how many may run.
    private val pool: ThreadPoolExecutor =
        Executors.newFixedThreadPool(
            if (limitProvider != null) ConcurrencyPlanner.HARD_CEILING else maxConcurrent.coerceIn(1, 8)
        ) as ThreadPoolExecutor
    private val slotLock = Object()
    private var running = 0
    @Volatile private var override: Int? = null

    /** Optional owner override of the concurrency limit. Always clamped to 1..HARD_CEILING. Null = automatic. */
    fun setOverride(n: Int?) { override = n?.coerceIn(1, ConcurrencyPlanner.HARD_CEILING); synchronized(slotLock) { slotLock.notifyAll() } }

    /** How many sub-agents may run right now. Never above the hard ceiling and never above the pool. */
    fun currentLimit(): Int {
        val o = override
        val base = o ?: (limitProvider?.invoke() ?: maxConcurrent)
        return base.coerceIn(1, ConcurrencyPlanner.HARD_CEILING)
    }

    sealed class Reg {
        data class Ok(val id: Int) : Reg()
        data class Rejected(val reason: String) : Reg()
    }

    @Synchronized
    fun register(spec: SubAgentSpec): Reg {
        if (killed.get()) return Reg.Rejected("kill switch active")
        if (records.size >= maxTotal) return Reg.Rejected("limit of $maxTotal sub-agents reached")
        if (spec.name.isBlank() || spec.task.isBlank()) return Reg.Rejected("name and task required")
        val unknown = spec.skills.filter { it !in allowedSkills }
        if (unknown.isNotEmpty()) return Reg.Rejected("skills not audited: " + unknown.joinToString())
        if (gate.check(spec.task) == GateVerdict.REFUSE) {
            return Reg.Rejected("task refused by gate")
        }
        val rec = SubAgentRecord(nextId.getAndIncrement(), spec)
        records[rec.id] = rec
        futures[rec.id] = pool.submit { execute(rec) }
        return Reg.Ok(rec.id)
    }

    private fun execute(rec: SubAgentRecord) {
        // wait while battery/RAM is constrained; the kill switch ends the wait
        while (probe.constrained() && !killed.get()) {
            try { Thread.sleep(200) } catch (e: InterruptedException) { break }
        }
        if (killed.get()) { rec.state = SubState.KILLED; return }
        // take a running slot: at most currentLimit() run at once, the rest wait in the queue
        try {
            synchronized(slotLock) {
                while (!killed.get() && running >= currentLimit()) slotLock.wait(200)
                if (killed.get()) { rec.state = SubState.KILLED; return }
                running++
            }
        } catch (e: InterruptedException) {
            rec.state = SubState.KILLED; return
        }
        try {
            runSlot(rec)
        } finally {
            synchronized(slotLock) { running--; slotLock.notifyAll() }
        }
    }

    private fun runSlot(rec: SubAgentRecord) {
        // re-check: the gate always wins, even if rules changed since registration
        if (gate.check(rec.spec.task) == GateVerdict.REFUSE) { rec.state = SubState.REFUSED; return }
        // ٢٧ ديسمبر: kill() بيحط KILLED على السجلات، ولازم مفيش حاجة ترجّعها RUNNING بعده.
        // السطر ده كان بيتنفّذ بعد ما kill خلص، فالتست بيشوف RUNNING أو QUEUED لحظة ويفصل.
        synchronized(this) {
            if (killed.get()) { rec.state = SubState.KILLED; return }
            rec.state = SubState.RUNNING
        }
        try {
            rec.output = runner.run(SubAgentContext(rec.spec, gate, confirm, killed))
            rec.state = if (killed.get()) SubState.KILLED else SubState.DONE
        } catch (e: InterruptedException) {
            rec.state = SubState.KILLED
        } catch (e: Throwable) {
            rec.output = e.message ?: e.javaClass.simpleName
            rec.state = SubState.FAILED
        }
    }

    /** Kill switch.
     *  @Synchronized مع register(): من غيره سجل ممكن يتضاف بعد ما الـsweep عدّى، فالكويك-سويتش
     *  يقول «وقفت» وفيه عنصر لسه QUEUED — نفس عيلة «بتقول وقفت وهي شغالة». */
    @Synchronized
    fun kill() {
        killed.set(true)
        pool.shutdownNow()
        records.values.forEach { if (it.state == SubState.QUEUED || it.state == SubState.RUNNING) it.state = SubState.KILLED }
    }

    fun awaitIdle(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (records.values.none { it.state == SubState.QUEUED || it.state == SubState.RUNNING }) return true
            Thread.sleep(10)
        }
        return false
    }

    fun get(id: Int): SubAgentRecord? = records[id]
    fun count(state: SubState): Int = records.values.count { it.state == state }
    fun total(): Int = records.size
}

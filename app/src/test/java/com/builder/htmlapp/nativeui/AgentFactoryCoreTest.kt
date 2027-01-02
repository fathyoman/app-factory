package com.builder.htmlapp.nativeui

import org.junit.Assert.*
import org.junit.Test

class AgentFactoryCoreTest {
    private class MemoryStore : NovaStore {
        private var next = 1L
        private val data = linkedMapOf<String, MutableList<StoreRecord>>()
        override fun insert(table: String, values: Map<String, Any?>): Long {
            if (NovaStoreSchema.table(table) == null) return -1L
            val id = next++
            val fields = values.mapValues { canon(it.value) }.toMutableMap()
            fields[NovaStoreSchema.ID] = id.toString()
            data.getOrPut(table) { mutableListOf() }.add(StoreRecord(table, id, fields))
            return id
        }
        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val rows = data[table] ?: return 0
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0) return 0
            val old = rows[index]
            rows[index] = old.copy(fields = old.fields + changes.mapValues { canon(it.value) })
            return 1
        }
        override fun read(table: String, id: Long): StoreRecord? =
            data[table]?.firstOrNull { it.id == id }
        override fun readAll(table: String): List<StoreRecord> = data[table]?.toList() ?: emptyList()
        override fun count(table: String): Int = data[table]?.size ?: 0
    }

    private fun core() = AgentFactoryCore(MemoryStore(), setOf("list_tasks", "save_note")) { 1000L }

    @Test fun definitionsArePersistentRecordsAndToolsAreAllowListed() {
        val c = core()
        val made = c.createAgent("باحث", "باحث معلومات", "اجمع الحقائق", listOf("list_tasks"))
        assertTrue(made is AgentFactoryCore.Result.Ok)
        val agent = (made as AgentFactoryCore.Result.Ok).value
        assertEquals("active", agent.status)
        assertTrue(c.createAgent("ممنوع", "دور", "هدف", listOf("shell_exec")) is AgentFactoryCore.Result.Error)
        assertEquals(1, c.agents().size)
    }

    @Test fun repeatedRequestKeyDoesNotCreateDuplicateRun() {
        val c = core()
        val agent = (c.createAgent("كاتب", "كاتب", "اكتب", listOf("save_note")) as AgentFactoryCore.Result.Ok).value
        val first = (c.enqueue(agent.id, "request-1", "اكتب ملخص") as AgentFactoryCore.Result.Ok).value
        val second = (c.enqueue(agent.id, "request-1", "اكتب ملخص") as AgentFactoryCore.Result.Ok).value
        assertEquals(first.id, second.id)
        assertEquals(1, c.runs(agent.id).size)
    }

    @Test fun runTransitionsAndStepsAreTrackedAndTerminalStatesAreImmutable() {
        val c = core()
        val agent = (c.createAgent("منفذ", "منفذ", "نفذ", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val queued = (c.enqueue(agent.id, "request-2", "راجع المهام") as AgentFactoryCore.Result.Ok).value
        val started = (c.startRun(queued.id) as AgentFactoryCore.Result.Ok).value
        assertEquals(AgentFactoryCore.RUNNING, started.status)
        val step = c.recordStep(queued.id, "tool", "list_tasks", "succeeded", "قائمة المهام", "لا توجد مهام")
        assertTrue(step is AgentFactoryCore.Result.Ok)
        val finished = (c.completeRun(queued.id, "تمت المراجعة") as AgentFactoryCore.Result.Ok).value
        assertEquals(AgentFactoryCore.SUCCEEDED, finished.status)
        assertTrue(c.startRun(queued.id) is AgentFactoryCore.Result.Error)
        assertEquals(1, c.steps(queued.id).size)
        assertFalse(c.events(queued.id).isEmpty())
    }

    @Test fun pausedAgentCannotQueueAndRunCannotFinishBeforeStart() {
        val c = core()
        val agent = (c.createAgent("مساعد", "مساعد", "هدف", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        assertTrue(c.setAgentPaused(agent.id, true) is AgentFactoryCore.Result.Ok)
        assertTrue(c.enqueue(agent.id, "request-3", "نفذ") is AgentFactoryCore.Result.Error)
        assertTrue(c.setAgentPaused(agent.id, false) is AgentFactoryCore.Result.Ok)
        val run = (c.enqueue(agent.id, "request-4", "نفذ") as AgentFactoryCore.Result.Ok).value
        assertTrue(c.completeRun(run.id, "تم") is AgentFactoryCore.Result.Error)
    }

    @Test fun registryHasNoSmallHardCodedAgentCount() {
        val c = core()
        repeat(250) { i ->
            val made = c.createAgent("وكيل " + i, "متخصص", "هدف " + i, listOf("list_tasks"))
            assertTrue(made is AgentFactoryCore.Result.Ok)
        }
        assertEquals(250, c.agents().size)
    }

    @Test fun processRestartMarksRunningRunInterruptedInsteadOfReplayingIt() {
        val c = core()
        val agent = (c.createAgent("عامل", "مراجع", "راجع", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val run = (c.enqueue(agent.id, "interrupted", "راجع") as AgentFactoryCore.Result.Ok).value
        c.startRun(run.id)
        assertEquals(1, c.recoverInterruptedRuns())
        val recovered = c.run(run.id)
        assertEquals(AgentFactoryCore.FAILED, recovered?.status)
        assertTrue(recovered?.error?.contains("process_restarted") == true)
    }

    @Test fun eachAgentHasIsolatedPersistentMemoryAndSecretsAreRefused() {
        val c = core()
        val a = (c.createAgent("باحث 1", "بحث", "هدف", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val b = (c.createAgent("باحث 2", "بحث", "هدف", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        assertTrue(c.remember(a.id, "مصدر موثوق", "المعلومة اتأكدت من سجل المهام") is AgentFactoryCore.Result.Ok)
        assertEquals(1, c.recall(a.id).size)
        assertTrue(c.recall(b.id).isEmpty())
        assertTrue(c.remember(a.id, "secret", "password: abc123") is AgentFactoryCore.Result.Error)
    }

    @Test fun memoryCannotBeAttachedToAnotherAgentsRun() {
        val c = core()
        val a = (c.createAgent("أ", "بحث", "هدف", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val b = (c.createAgent("ب", "بحث", "هدف", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val run = (c.enqueue(a.id, "memory-run", "راجع") as AgentFactoryCore.Result.Ok).value
        assertTrue(c.remember(b.id, "ملحوظة", "معلومة", run.id) is AgentFactoryCore.Result.Error)
    }

    @Test fun schemaContainsAgentRegistryAndLedgerTables() {
        assertNotNull(NovaStoreSchema.table("agents"))
        assertNotNull(NovaStoreSchema.table("agent_runs"))
        assertNotNull(NovaStoreSchema.table("agent_steps"))
        assertNotNull(NovaStoreSchema.table("agent_events"))
        assertNotNull(NovaStoreSchema.table("agent_memory"))
    }
}

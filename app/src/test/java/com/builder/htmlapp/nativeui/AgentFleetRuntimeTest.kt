package com.builder.htmlapp.nativeui

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AgentFleetRuntimeTest {
    private class MemoryStore : NovaStore {
        private var next = 1L
        private val rows = linkedMapOf<String, MutableList<StoreRecord>>()
        override fun insert(table: String, values: Map<String, Any?>): Long {
            if (NovaStoreSchema.table(table) == null) return -1L
            val id = next++
            val fields = values.mapValues { canon(it.value) }.toMutableMap()
            fields["id"] = id.toString()
            rows.getOrPut(table) { mutableListOf() }.add(StoreRecord(table, id, fields))
            return id
        }
        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val list = rows[table] ?: return 0
            val at = list.indexOfFirst { it.id == id }
            if (at < 0) return 0
            list[at] = list[at].copy(fields = list[at].fields + changes.mapValues { canon(it.value) })
            return 1
        }
        override fun read(table: String, id: Long): StoreRecord? = rows[table]?.firstOrNull { it.id == id }
        override fun readAll(table: String): List<StoreRecord> = rows[table]?.toList() ?: emptyList()
        override fun count(table: String): Int = rows[table]?.size ?: 0
    }

    @Test fun dispatchRunsWorkerAndPersistsVerifiedResultAndCheckpoint() {
        val store = MemoryStore()
        val factory = AgentFactoryCore(store, setOf("list_tasks")) { 2000L }
        val agent = (factory.createAgent("مراجع", "مراجع مهام", "راجع", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val run = (factory.enqueue(agent.id, "run-one", "راجع المهام") as AgentFactoryCore.Result.Ok).value
        val finished = CountDownLatch(1)
        val runtime = AgentFleetRuntime(factory, object : AgentFleetRuntime.AgentExecutor {
            override fun execute(agent: AgentFactoryCore.Agent, run: AgentFactoryCore.Run,
                                 checkpoint: (AgentFleetRuntime.Checkpoint) -> Boolean): String {
                assertTrue(checkpoint(AgentFleetRuntime.Checkpoint("tool", "list_tasks", "succeeded", "query", "نجحت")))
                finished.countDown()
                return "تمت مراجعة المهام"
            }
        })
        assertTrue(runtime.dispatch(run.id))
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        val until = System.currentTimeMillis() + 3000
        while (factory.run(run.id)?.status == AgentFactoryCore.RUNNING && System.currentTimeMillis() < until) Thread.sleep(10)
        assertEquals(AgentFactoryCore.SUCCEEDED, factory.run(run.id)?.status)
        assertEquals(1, factory.steps(run.id).size)
        assertEquals("تمت مراجعة المهام", factory.run(run.id)?.result)
        runtime.shutdown()
    }

    @Test fun queuedRunsCanBeRecoveredAfterRuntimeRecreation() {
        val store = MemoryStore()
        val factory = AgentFactoryCore(store, setOf("list_tasks")) { 3000L }
        val agent = (factory.createAgent("مراقب", "مراقبة", "راقب", listOf("list_tasks")) as AgentFactoryCore.Result.Ok).value
        val run = (factory.enqueue(agent.id, "run-two", "افحص") as AgentFactoryCore.Result.Ok).value
        val finished = CountDownLatch(1)
        val runtime = AgentFleetRuntime(factory, object : AgentFleetRuntime.AgentExecutor {
            override fun execute(agent: AgentFactoryCore.Agent, run: AgentFactoryCore.Run,
                                 checkpoint: (AgentFleetRuntime.Checkpoint) -> Boolean): String {
                finished.countDown()
                return "خلص"
            }
        })
        assertEquals(1, runtime.resumeQueued())
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        val until = System.currentTimeMillis() + 3000
        while (factory.run(run.id)?.status == AgentFactoryCore.RUNNING && System.currentTimeMillis() < until) Thread.sleep(10)
        assertEquals(AgentFactoryCore.SUCCEEDED, factory.run(run.id)?.status)
        runtime.shutdown()
    }
}

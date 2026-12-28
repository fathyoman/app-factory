package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class EngineSwitchTaskTest {
    @Test fun `start returns before native teardown runs`() {
        val queued = ArrayList<Runnable>()
        val executor = Executor { command -> queued.add(command) }
        val task = EngineSwitchTask()
        val events = ArrayList<String>()

        val accepted = task.start(
            EngineKind.LITERTLM, executor,
            stop = { events.add("stop") },
            save = { events.add("save:" + it.id); true },
            onComplete = { ok, _ -> events.add("done:$ok") }
        )

        assertTrue(accepted)
        assertTrue(task.running)
        assertTrue("the bridge caller must not run native close inline", events.isEmpty())
        assertFalse("a second switch must not queue behind the first", task.start(
            EngineKind.GGUF, executor, stop = {}, save = { true }, onComplete = { _, _ -> }
        ))

        queued.single().run()
        assertFalse(task.running)
        assertNull(task.lastError)
        assertEquals(listOf("stop", "save:litertlm", "done:true"), events)
    }

    @Test fun `failed teardown is visible and does not save a new choice`() {
        val queued = ArrayList<Runnable>()
        val executor = Executor { command -> queued.add(command) }
        val task = EngineSwitchTask()
        var saved = false
        var completion: Pair<Boolean, String?>? = null

        assertTrue(task.start(
            EngineKind.LITERTLM, executor,
            stop = { throw IllegalStateException("native close failed") },
            save = { saved = true; true },
            onComplete = { ok, error -> completion = ok to error }
        ))
        queued.single().run()

        assertFalse(saved)
        assertFalse(task.running)
        assertFalse(completion!!.first)
        assertTrue(completion!!.second!!.contains("native close failed"))
        assertEquals(completion!!.second, task.lastError)
    }

    @Test fun `executor rejection is reported and clears busy state`() {
        val task = EngineSwitchTask()
        var completed = false
        val accepted = task.start(
            EngineKind.GGUF,
            Executor { throw java.util.concurrent.RejectedExecutionException("queue closed") },
            stop = {}, save = { true },
            onComplete = { ok, _ -> completed = !ok }
        )
        assertFalse(accepted)
        assertFalse(task.running)
        assertTrue(completed)
        assertTrue(task.lastError!!.contains("queue closed"))
    }
}

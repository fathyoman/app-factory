package com.builder.htmlapp.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopPauseTest {
    private class Ui : AgentLoop.UiController {
        override fun screenText() = "الشاشة الرئيسية"
        override fun tap(index: Int) = false
        override fun type(text: String) = false
        override fun scroll() = false
        override fun back() = false
        override fun home() = false
        override fun openApp(name: String) = false
    }

    @Test fun pausedLoopDoesNotCallModelUntilResumed() {
        val calls = AtomicInteger()
        val decided = CountDownLatch(1)
        val model = object : ModelClient {
            override fun decide(system: String, user: String): String {
                calls.incrementAndGet()
                decided.countDown()
                return """{"action":"done","why":"تم"}"""
            }
        }
        val loop = AgentLoop(model, Ui(), 2, 0)
        loop.pause()
        var result = ""
        val thread = Thread { result = loop.run("اعرض الشاشة") { } }
        thread.start()

        Thread.sleep(150)
        assertEquals(0, calls.get())
        loop.resume()
        assertTrue(decided.await(2, TimeUnit.SECONDS))
        thread.join(2_000)
        assertEquals(1, calls.get())
        assertTrue(result.startsWith("خلصت"))
    }

    @Test fun cancelWakesPausedLoopWithoutCallingModel() {
        val calls = AtomicInteger()
        val model = object : ModelClient {
            override fun decide(system: String, user: String): String {
                calls.incrementAndGet()
                return """{"action":"done","why":"تم"}"""
            }
        }
        val loop = AgentLoop(model, Ui(), 2, 0)
        loop.pause()
        var result = ""
        val thread = Thread { result = loop.run("اعرض الشاشة") { } }
        thread.start()
        Thread.sleep(100)
        loop.cancel()
        thread.join(2_000)
        assertEquals(0, calls.get())
        assertEquals(AgentLoop.CANCELLED, result)
    }
    @Test fun cancelAbortsAnInFlightCancellableProvider() {
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val model = object : ModelClient, CancellableModelClient {
            override fun decide(system: String, user: String): String {
                started.countDown()
                cancelled.await(5, TimeUnit.SECONDS)
                return """{"action":"done","why":"تم"}"""
            }
            override fun cancelCurrentRequest() { cancelled.countDown() }
        }
        val loop = AgentLoop(model, Ui(), 2, 0)
        var result = ""
        val thread = Thread { result = loop.run("اعرض الشاشة") { } }
        thread.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        loop.cancel()
        thread.join(2_000)
        assertEquals(AgentLoop.CANCELLED, result)
    }

}

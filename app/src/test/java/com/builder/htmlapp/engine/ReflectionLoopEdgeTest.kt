package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** innovator: ReflectionStep and AgentLoop step-limit, interrupt and repeated-failure edges (JVM, fake model and UI). */
class ReflectionLoopEdgeTest {

    private val P = ReflectionStep.Verdict.PROGRESS
    private val R = ReflectionStep.Verdict.RETRY
    private val G = ReflectionStep.Verdict.GIVE_UP

    @Test fun progressResetsTheRetryBudget() {
        val r = ReflectionStep()
        assertEquals(R, r.judge("a", "a"))
        assertEquals(P, r.judge("a", "b"))
        assertEquals(R, r.judge("b", "b"))
        assertEquals(G, r.judge("b", "b"))
    }

    @Test fun whitespaceOnlyChangesCountAsNoChange() {
        val r = ReflectionStep()
        assertEquals(R, r.judge("[0] Button  \"x\"\n", " [0] Button \"x\""))
    }

    @Test fun zeroRetriesGivesUpOnTheFirstUnchangedScreen() {
        assertEquals(G, ReflectionStep(0).judge("a", "a"))
    }

    @Test fun giveUpStaysGiveUpUntilTheScreenChanges() {
        val r = ReflectionStep()
        r.judge("a", "a"); r.judge("a", "a")
        assertEquals(G, r.judge("a", "a"))
        assertEquals(P, r.judge("a", "b"))
    }

    private class Model(private val reply: String) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String { calls++; return reply }
    }

    private class Ui(
        private val tapOk: Boolean = true,
        private val changing: Boolean = true,
        private val settleWait: Boolean = false
    ) : AgentLoop.UiController {
        var n = 0
        override fun screenText(): String { n++; return if (changing) "[0] Button \"s$n\"" else "[0] Button \"same\"" }
        override fun awaitSettle(timeoutMs: Long): Boolean {
            if (settleWait) Thread.sleep(timeoutMs)
            return true
        }
        override fun tap(index: Int) = tapOk
        override fun type(text: String) = true
        override fun scroll() = true
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = true
    }

    private val tap = "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"x\"}"

    @Test fun zeroStepsNeverCallsTheModel() {
        val m = Model(tap)
        val r = AgentLoop(m, Ui(), 0, 0L).run("افتح الكاميرا") { }
        assertEquals(0, m.calls)
        assertTrue(r, r.startsWith("وقفت بعد 0 خطوة"))
    }

    @Test fun stepLimitMeansExactlyThatManyModelCalls() {
        val m = Model(tap)
        val r = AgentLoop(m, Ui(), 5, 0L).run("افتح الكاميرا") { }
        assertEquals(5, m.calls)
        assertTrue(r, r.startsWith("وقفت بعد 5 خطوة"))
    }

    @Test fun interruptDuringTheSettleWaitEndsAsCancelledQuickly() {
        val m = Model(tap)
        var result: String? = null
        val t = Thread { result = AgentLoop(m, Ui(settleWait = true), 5, 10_000L).run("افتح الكاميرا") { } }
        t.start()
        Thread.sleep(300)
        t.interrupt()
        t.join(3_000)
        assertTrue("still running", !t.isAlive)
        assertEquals(AgentLoop.CANCELLED, result)
        assertEquals(1, m.calls)
    }

    @Test fun repeatedlyFailingActionsStopWellBeforeTheStepLimit() {
        val m = Model(tap)
        AgentLoop(m, Ui(tapOk = false), 12, 0L).run("افتح الكاميرا") { }
        assertTrue("model calls: " + m.calls, m.calls <= 5)
    }
}

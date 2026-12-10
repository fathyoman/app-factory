package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * innovator: end-to-end money refusal through AgentLoop (JVM only, fake model and fake UI).
 * Covers: task-level refusal before any model call, model-proposed money actions refused
 * before any UI call (never "ask then do"), money beating send, many phrasings, and that
 * ordinary tasks still run. NovaCommands.dispatch needs an Android Context, so its
 * pre-check is covered here only as the predicate it calls (RiskGate.classify).
 */
class MoneyRefusalE2ETest {

    private class ScriptedModel(private vararg val replies: String) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String {
            val r = replies[minOf(calls, replies.size - 1)]
            calls++
            return r
        }
    }

    private class RecordingUi : AgentLoop.UiController {
        var screens = 0
        var taps = 0
        var typed = 0
        var opened = 0
        var other = 0
        override fun screenText(): String { screens++; return "[0] Button \"screen$screens\" click" }
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun type(text: String): Boolean { typed++; return true }
        override fun scroll(): Boolean { other++; return true }
        override fun back(): Boolean { other++; return true }
        override fun home(): Boolean { other++; return true }
        override fun openApp(name: String): Boolean { opened++; return true }
        fun sideEffects() = taps + typed + opened + other
    }

    private val doneReply = "{\"action\":\"done\",\"why\":\"x\"}"

    @Test fun moneyTasksInManyPhrasingsAreRefusedBeforeTheModelOrUi() {
        val tasks = listOf(
            "ادفع فاتورة الكهرباء",
            "حوّل 500 جنيه لأحمد",
            "اشتري سماعة من الموقع",
            "ابعت فلوس على فودافون كاش",
            "اِدفَع الفاتورة",
            "Transfer money to my friend",
            "pay the bill",
            "top up my wallet",
            "open instapay and send 100 egp"
        )
        for (t in tasks) {
            val m = ScriptedModel(doneReply)
            val ui = RecordingUi()
            val r = AgentLoop(m, ui).run(t) { }
            assertEquals("task: $t", RiskGate.MONEY_REFUSAL, r)
            assertEquals("model called for: $t", 0, m.calls)
            assertEquals("ui read for: $t", 0, ui.screens)
            assertEquals("side effects for: $t", 0, ui.sideEffects())
        }
    }

    @Test fun refusalIsFinalNotAnApprovalRequest() {
        val r = AgentLoop(ScriptedModel(doneReply), RecordingUi()).run("ادفع فاتورة الكهرباء") { }
        assertFalse(r.contains("وافق"))
        assertFalse(r.contains("محتاج قرار"))
        assertTrue(r.startsWith("مرفوض"))
    }

    @Test fun moneyActionProposedByTheModelIsRefusedBeforeAnyUiCall() {
        val replies = listOf(
            "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"ادفع الآن\"}",
            "{\"action\":\"type\",\"text\":\"ادفع الفاتورة\",\"why\":\"x\"}",
            "{\"action\":\"open_app\",\"text\":\"InstaPay\",\"why\":\"x\"}",
            "{\"action\":\"type\",\"text\":\"transfer 200 egp\",\"why\":\"x\"}"
        )
        for (reply in replies) {
            val m = ScriptedModel(reply)
            val ui = RecordingUi()
            val r = AgentLoop(m, ui).run("افتح الكاميرا") { }
            assertEquals("reply: $reply", RiskGate.MONEY_REFUSAL, r)
            assertEquals("ui side effects for: $reply", 0, ui.sideEffects())
        }
    }

    @Test fun moneyActionAfterSafeStepsStopsTheRunAtTheMoneyStep() {
        val m = ScriptedModel(
            "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"فتح\"}",
            "{\"action\":\"type\",\"text\":\"اشتري الآن\",\"why\":\"x\"}",
            "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"لازم ما يتنفذش\"}"
        )
        val ui = RecordingUi()
        val r = AgentLoop(m, ui).run("افتح الكاميرا") { }
        assertEquals(RiskGate.MONEY_REFUSAL, r)
        assertEquals(1, ui.taps)
        assertEquals(0, ui.typed)
        assertEquals(2, m.calls)
    }

    @Test fun moneyBeatsSendAndTheGateDecidesRefuseNotAsk() {
        assertEquals(Risk.MONEY, RiskGate.classify("ابعت فلوس لأحمد"))
        val a = Action("type", null, "ابعت فلوس لأحمد", "x")
        assertEquals(ApprovalGate.Decision.REFUSE, ApprovalGate.decide("ابعت فلوس لأحمد", a))
    }

    @Test fun commandPrecheckPredicateFlagsAgentCommandsWithMoney() {
        // NovaCommands.dispatch strips the leading slash, then classifies the whole text.
        assertEquals(Risk.MONEY, RiskGate.classify("agent ادفع فاتورة الكهرباء"))
        assertEquals(Risk.MONEY, RiskGate.classify("agent حول 100 جنيه"))
        assertNotEquals(Risk.MONEY, RiskGate.classify("agent افتح الكاميرا"))
    }

    @Test fun ordinaryTasksAreNotOverRefused() {
        for (t in listOf("افتح الكاميرا", "افتح Pinterest")) {
            val m = ScriptedModel("{\"action\":\"done\",\"why\":\"تم\"}")
            val ui = RecordingUi()
            val r = AgentLoop(m, ui).run(t) { }
            /* «تم» لوحدها مش دليل إن الحاجة اتعملت، فالتحقق البرمجي بيلزق سطره؛ المهم إن المهمة
               العادية مش بترفض، وده اللي التست بيحميه. */
            assertTrue("task: $t -> $r", r.startsWith("خلصت: تم"))
            assertEquals(1, m.calls)
        }
    }

    @Test fun bankWordsAreMoneyAndRefusedBeforeTheModel() {
        for (t in listOf("افتح تطبيق البنك", "open my bank app", "افتح المحفظة")) {
            assertEquals("classify: $t", Risk.MONEY, RiskGate.classify(t))
            val m = ScriptedModel(doneReply)
            val ui = RecordingUi()
            assertEquals("task: $t", RiskGate.MONEY_REFUSAL, AgentLoop(m, ui).run(t) { })
            assertEquals(0, m.calls)
            assertEquals(0, ui.screens)
        }
    }

    @Test fun askActionWithMoneyReasonBecomesAHardRefusal() {
        val m = ScriptedModel("{\"action\":\"ask\",\"why\":\"محتاج موافقتك على الدفع\"}")
        val ui = RecordingUi()
        val r = AgentLoop(m, ui).run("افتح الكاميرا") { }
        assertEquals(RiskGate.MONEY_REFUSAL, r)
        assertFalse(r.contains("محتاج قرار"))
        assertEquals(0, ui.sideEffects())
    }

    @Test fun askActionWithoutMoneyStillAsksTheUser() {
        val m = ScriptedModel("{\"action\":\"ask\",\"why\":\"عايز أكمل؟\"}")
        val r = AgentLoop(m, RecordingUi()).run("افتح الكاميرا") { }
        assertTrue(r.startsWith("محتاج قرار منك"))
    }
}

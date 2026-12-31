package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Done" is the model's claim about its own work, so it gets checked.
 *
 * The loop used to return "خلصت: ..." whenever the model said done. The check has three outcomes and
 * says which one it reached: a claim with nothing behind it is not a pass.
 */
class TaskCheckTest {

    private class Model(private val replies: List<String>) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String = replies[minOf(calls++, replies.size - 1)]
    }

    private class Ui(private val screen: String, private val after: String = screen + "[1] Button \"تم\"\n") : AgentLoop.UiController {
        var taps = 0
        override fun screenText(): String = if (taps > 0) after else screen
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun type(text: String) = true
        override fun scroll() = true
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = true
    }

    private val done = "{\"action\":\"done\",\"index\":null,\"text\":null,\"why\":\"اتفتح التطبيق\"}"
    private val screen = "foreground: com.app\n[0] Button \"رجوع\"\n"

    private fun proof() = listOf(TaskCheck.ActionEvidence("tap", true, "a", "b", true))

    @Test
    fun a_summary_with_detail_passes() {
        val v = TaskCheck.judge("افتح التطبيق", "خلصت: اتفتح التطبيق وظهرت الشاشة الرئيسية", screen, proof())
        assertEquals(TaskCheck.Outcome.PASS, v.outcome)
    }

    @Test
    fun an_empty_summary_is_inconclusive_not_a_pass() {
        val v = TaskCheck.judge("افتح التطبيق", "خلصت: ", screen)
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
        assertTrue(v.why, v.why.contains("من غير ما يقول"))
    }

    @Test
    fun a_summary_that_says_it_could_not_is_inconclusive() {
        val v = TaskCheck.judge("افتح التطبيق", "خلصت: بس معرفتش أوصل للشاشة", screen)
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
    }

    @Test
    fun a_target_the_request_named_has_to_show_up() {
        val fail = TaskCheck.judge("ابعت رسالة فيها «كلمة السر بتاعتنا»", "خلصت: بعتت الرسالة", screen)
        assertEquals(TaskCheck.Outcome.FAIL, fail.outcome)
        assertTrue(fail.why, fail.why.contains("كلمة السر بتاعتنا"))

        val pass = TaskCheck.judge("ابعت رسالة فيها «كلمة السر بتاعتنا»",
            "خلصت: بعتت الرسالة وفيها كلمة السر بتاعتنا", screen, proof())
        assertEquals(TaskCheck.Outcome.PASS, pass.outcome)

        val onScreen = TaskCheck.judge("افتح «الإعدادات»", "خلصت: اتفتحت", "foreground: x\n[0] Text \"الإعدادات\"\n", proof())
        assertEquals("the screen counts as evidence too", TaskCheck.Outcome.PASS, onScreen.outcome)
    }

    @Test
    fun a_stop_is_not_a_completion() {
        /* ٣١ ديسمبر: وقفة مقصودة = STOPPED، مش FAIL. التست بيفضل يقفل نفس الفكرة: الوقفة مش إنجاز. */
        assertEquals(TaskCheck.Outcome.STOPPED, TaskCheck.judge("افتح التطبيق", "وقفت: الشاشة ما اتغيرتش", screen).outcome)
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE,
            TaskCheck.judge("افتح التطبيق", "محتاج قرار منك: أوافق؟", screen).outcome)
    }

    @Test
    fun the_loop_returns_the_verdict_with_the_answer() {
        /* موديل بيقول «خلصت» من غير فعل: الرد بيرجع ومعاه سطر إن التحقق مالوش دليل. */
        val ok = AgentLoop(Model(listOf(done)), Ui(screen), 4, 0L).run("افتح التطبيق") { }
        assertTrue("a claim with no action is marked unverified: " + ok, ok.startsWith("خلصت") && ok.contains("التحقق البرمجي"))

        /* فعل اتنفذ وغيّر الشاشة بعدين قال خلص: بينفع يعدي من غير السطر. */
        val acted = AgentLoop(Model(listOf("{\"action\":\"tap\",\"index\":0}", done)), Ui(screen), 4, 0L)
            .run("افتح التطبيق") { }
        assertTrue("a verified finish is left alone: " + acted, acted.startsWith("خلصت") && !acted.contains("التحقق البرمجي"))

        val empty = AgentLoop(Model(listOf("{\"action\":\"done\",\"index\":null,\"text\":null,\"why\":\"\"}")),
            Ui(screen), 4, 0L).run("افتح التطبيق") { }
        assertTrue("an unverifiable finish says so: " + empty, empty.contains("التحقق البرمجي"))

        val missing = AgentLoop(Model(listOf(done)), Ui(screen), 4, 0L)
            .run("افتح «لوحة التحكم»") { }
        assertTrue("a finish without what was asked for is not reported as done: " + missing,
            missing.startsWith("مش متحقق"))
    }

    @Test
    fun the_verdict_is_written_to_the_action_log() {
        val log = ActionLog(null)
        val loop = AgentLoop(Model(listOf("{\"action\":\"tap\",\"index\":0}", done)), Ui(screen), 4, 0L)
        loop.audit = log
        loop.run("افتح التطبيق") { }
        val entry = log.last(1)[0]
        assertEquals("task_check", entry.tool)
        assertEquals(ActionLog.Outcome.OK, entry.outcome)
        assertTrue(entry.detail, entry.detail.contains("PASS"))

        val empty = ActionLog(null)
        val l2 = AgentLoop(Model(listOf("{\"action\":\"done\",\"index\":null,\"text\":null,\"why\":\"\"}")),
            Ui(screen), 4, 0L)
        l2.audit = empty
        l2.run("افتح التطبيق") { }
        assertEquals("an unverified claim is not logged as OK", ActionLog.Outcome.INCONCLUSIVE, empty.last(1)[0].outcome)
    }
}

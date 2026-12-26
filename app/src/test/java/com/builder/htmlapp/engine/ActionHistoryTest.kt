package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** innovator: the "previous steps" history sent to the model must say what really happened (JVM, fake model and UI). */
class ActionHistoryTest {

    private class Model(private val replies: List<String>) : ModelClient {
        val users = mutableListOf<String>()
        override fun decide(system: String, user: String): String { users += user; return replies[minOf(users.size - 1, replies.size - 1)] }
    }

    private class Ui(
        var tapOk: Boolean = true,
        var openOk: Boolean = true,
        /** حزمة التطبيق المطلوب لو هو متثبت على الموبايل (فاضية = مش متثبت). */
        var installed: String = "com.cam"
    ) : AgentLoop.UiController {
        var n = 0
        override fun screenText(): String { n++; return "[0] Button \"s$n\"" }
        override fun tap(index: Int) = tapOk
        override fun type(text: String) = true
        override fun scroll() = true
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = openOk
        override fun packageOf(name: String) = installed
    }

    private val tap = "{\"action\":\"tap\",\"index\":0,\"text\":null,\"why\":\"x\"}"
    private val open = "{\"action\":\"open_app\",\"index\":null,\"text\":\"Camera\",\"why\":\"x\"}"
    private val done = "{\"action\":\"done\",\"index\":null,\"text\":null,\"why\":\"ok\"}"

    private fun history(prompt: String) = prompt.substringAfter("الخطوات اللي فاتت:", "")

    @Test fun failedTapIsRecordedAsFailedNotDone() {
        val m = Model(listOf(tap, done))
        AgentLoop(m, Ui(tapOk = false), 3, 0L).run("افتح الكاميرا") { }
        val h = history(m.users[1])
        assertTrue(m.users[1], h.contains("- tap ← فشل"))
        assertFalse(m.users[1], h.contains("تم"))
    }

    /**
     * ٢٦ ديسمبر: فتح تطبيق فشل بقى يوقف المهمة برسالة واضحة بدل ما تلفّ وتتهم تطبيق تاني
     * (فتحي: «كلرنوت» وقفت على «com.fathyoman.aiagent مش مسموح»). الرسالة بتقول اسم اللي طلبه.
     */
    @Test fun failedOpenAppStopsWithTheAskedNameNotAnotherPackage() {
        val out = AgentLoop(Model(listOf(open, done)), Ui(openOk = false, installed = "com.cam"), 3, 0L)
            .run("افتح الكاميرا") { }
        assertTrue(out, out.contains("Camera"))
        assertTrue(out, out.contains("مش مسموح"))
        assertFalse(out, out.contains("com.fathyoman.aiagent"))
    }

    @Test fun openAppThatIsNotInstalledSaysItWasNotFound() {
        val out = AgentLoop(Model(listOf(open, done)), Ui(openOk = false, installed = ""), 3, 0L)
            .run("افتح الكاميرا") { }
        assertTrue(out, out.contains("مالقيتش تطبيق اسمه «Camera»"))
        assertFalse(out, out.contains("مش مسموح"))
    }

    @Test fun successfulTapIsRecordedAsDone() {
        val m = Model(listOf(tap, done))
        AgentLoop(m, Ui(), 3, 0L).run("افتح الكاميرا") { }
        assertTrue(m.users[1], history(m.users[1]).contains("- tap ← تم"))
    }

    @Test fun unknownActionTypeIsNotRecordedAsDone() {
        val m = Model(listOf("{\"action\":\"teleport\",\"index\":null,\"text\":null,\"why\":\"x\"}", done))
        AgentLoop(m, Ui(), 3, 0L).run("افتح الكاميرا") { }
        if (m.users.size > 1) assertFalse(m.users[1], history(m.users[1]).contains("teleport ← تم"))
    }

    @Test fun firstPromptHasNoHistory() {
        val m = Model(listOf(done))
        AgentLoop(m, Ui(), 3, 0L).run("افتح الكاميرا") { }
        assertEquals("", history(m.users[0]))
    }
}

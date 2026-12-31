package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import com.builder.htmlapp.localbrain.Approval
import org.junit.Assert.*
import org.junit.Test

/**
 * G-01: نجاح بنتيجة فاضية مش دليل.
 *
 * قبل الإصلاح: أداة بترجّع `true to ""` كانت بتتسجل `OK`، والموديل بيشوف سطر فاضي ويقول «خلصت».
 * التست الأول هنا كان بيفشل (كان بيلاقي OK) وبقى بيعدّي بعد ما الحالة اتسجلت INCONCLUSIVE.
 */
class ToolLoopEmptyResultTest {

    private class Script(vararg val replies: String) : ModelClient {
        var i = 0
        val seen = ArrayList<String>()
        override fun decide(system: String, user: String): String {
            seen.add(user)
            return replies[minOf(i++, replies.size - 1)]
        }
    }

    /** أداة بتقول نجحت ومابترجّعش نص. */
    private class Empty(override val silent: Boolean = false) : ToolSkill {
        override val id = "act"
        override val description = "بينفذ فعل ومابيرجعش نص"
        var ran = 0
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            ran++
            return true to ""
        }
    }

    @Test
    fun emptySuccessIsNotRecordedAsOk() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(Empty()), { Approval.APPROVED }, log).run("اعمل الحاجة")
        assertEquals(ActionLog.Outcome.INCONCLUSIVE, log.last(1)[0].outcome)
    }

    @Test
    fun emptySuccessIsToldToTheModelAsNotEvidence() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(Empty()), { Approval.APPROVED }, log).run("اعمل الحاجة")
        // السؤال اللي الموديل شافه بعد الأداة لازم يقول له إن الفاضي مش دليل.
        assertTrue(m.seen.size >= 2)
        assertTrue(m.seen[1].contains("مش دليل"))
        assertTrue(m.seen[1].contains("اتحقق"))
    }

    @Test
    fun aToolThatDeclaresItselfSilentKeepsOk() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(Empty(silent = true)), { Approval.APPROVED }, log).run("اعمل الحاجة")
        assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
    }

    @Test
    fun aFailureWithNoTextIsStillAFailure() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"تمام"}""")
        val failing = object : ToolSkill {
            override val id = "act"
            override val description = "بتفشل من غير نص"
            override fun execute(args: Map<String, String>): Pair<Boolean, String> = false to ""
        }
        ToolLoop(m, listOf(failing), { Approval.APPROVED }, log).run("اعمل الحاجة")
        assertEquals(ActionLog.Outcome.FAILED, log.last(1)[0].outcome)
    }

    @Test
    fun aNormalResultIsStillOk() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"time","args":{}}""", """{"final":"الساعة 12"}""")
        ToolLoop(m, listOf(ClockTool { "12:00" }), { Approval.DENIED }, log).run("الوقت كام")
        assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
        assertTrue(m.seen[1].contains("12:00"))
    }

    /* اللي الـCI مسكه: باتش سابق كان بيرجّع "" بدل نص الصفحة، فكل قراءة ناجحة بقت فاضية.
       الاتنين دول بيفرّقوا بين «صفحة فاضية» و«صفحة فيها كلام». */
    @Test
    fun webFetchReturnsThePageText() {
        val t = WebFetchTool { "<script>x</script><p>مرحبا بيك</p>" }
        assertEquals("مرحبا بيك", t.execute(mapOf("url" to "https://x.com")).second)
    }

    @Test
    fun aPageWithNoTextIsInconclusiveNotOk() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"web_fetch","args":{"url":"https://x.com"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(WebFetchTool { "<script>x</script>" }), { Approval.APPROVED }, log).run("اقرا الصفحة")
        assertEquals(ActionLog.Outcome.INCONCLUSIVE, log.last(1)[0].outcome)
    }
}

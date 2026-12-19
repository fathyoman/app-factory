package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A draft goes to the person the person named.
 *
 * The send path already never sends: it hands a draft to the composer. But the recipient in that draft
 * came from the model's arguments, and nothing compared it with the person's request. When the caller
 * passes the request, a recipient or a link that is not in it is asked about before any draft is made,
 * and the question says why.
 */
class NovaActionsProvenanceTest {

    private class Body {
        var runs = 0
        fun commit(): Commit = Commit { runs++; true }
    }

    private fun actions() = NovaActions(PermissionGate(), null, NovaCatalog.all)

    @Test
    fun a_recipient_the_person_named_is_drafted_without_a_question() {
        val a = actions()
        val out = a.invoke(
            NovaCatalog.SEND_SMS, mapOf("target" to "01061435100", "text" to "أهلا"),
            Body().commit(), DraftSink { }, false, "ابعت رسالة على 01061435100 وقوله أهلا")
        assertTrue("a draft is made", out is NovaOutcome.Drafted)
        assertEquals(0, a.pendingCount())
    }

    @Test
    fun a_recipient_the_person_never_named_is_asked_about() {
        val a = actions()
        var handed: SendDraft? = null
        val out = a.invoke(
            NovaCatalog.SEND_SMS, mapOf("target" to "01200000000", "text" to "أهلا"),
            Body().commit(), DraftSink { handed = it }, false, "ابعت رسالة لأحمد")
        assertTrue("nothing is drafted yet: " + out, out is NovaOutcome.NeedsApproval)
        assertEquals("nothing was handed to the composer", null, handed)
        val q = (out as NovaOutcome.NeedsApproval).question.text()
        assertTrue("the question names the number: " + q, q.contains("01200000000"))
        assertTrue("and says where it came from: " + q, q.contains("مش من كلامك"))
        assertEquals(1, a.pendingCount())
    }

    @Test
    fun with_no_request_there_is_nothing_to_compare() {
        val a = actions()
        val out = a.invoke(
            NovaCatalog.SEND_SMS, mapOf("target" to "01200000000", "text" to "أهلا"),
            Body().commit(), DraftSink { })
        assertTrue("a caller without the request keeps today's behaviour", out is NovaOutcome.Drafted)
    }

    @Test
    fun the_person_can_let_a_recipient_through_once() {
        val a = actions()
        var handed: SendDraft? = null
        val out = a.invoke(
            NovaCatalog.SEND_SMS, mapOf("target" to "01200000000", "text" to "أهلا"),
            Body().commit(), DraftSink { handed = it }, false, "ابعت رسالة لأحمد")
        val asked = out as NovaOutcome.NeedsApproval
        val answered = a.answer(asked.id, asked.token, GateAnswer.ONCE)
        assertTrue("after the answer the draft is made: " + answered, answered is NovaOutcome.Drafted)
        assertTrue(handed != null)
    }

    @Test
    fun a_non_send_action_that_goes_somewhere_is_also_checked() {
        val a = actions()
        val out = a.invoke(
            NovaCatalog.WEB_FETCH, mapOf("host" to "evil.example"), Body().commit(), DraftSink { },
            false, "افتح الموقع")
        assertTrue("a destination argument that is not in the request is asked about: " + out,
            out is NovaOutcome.NeedsApproval)
    }
}

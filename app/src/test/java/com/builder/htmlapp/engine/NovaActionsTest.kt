package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * نقطة الاختناق: الترتيب (بوابة → سؤال → تنفيذ) مكتوب مرة واحدة، ومفيش فعل بيتنفذ قبل سماح.
 * وكمان قاعدة «ما تبعتش بدالي»: أداة إرسال مالهاش طريق تنفذ من غير ضغطة صاحب الجهاز.
 */
class NovaActionsTest {

    private class Store : GateLoad, GateSave {
        var text = ""
        override fun read(): String = text
        override fun write(text: String) { this.text = text }
    }

    /** فعل واحد بيتنفذ. [runs] بيعدّ كل مرة الفعل نفسه اتنفذ فعلاً. */
    private class Body {
        var runs = 0
        fun commit(): Commit = Commit { runs++; true }
    }

    private fun catalog(actions: List<NovaAction>) = actions

    private fun actions(gate: PermissionGate, list: List<NovaAction> = NovaCatalog.all) =
        NovaActions(gate, null, list)

    /** نفس الأفعال، بس بساعة بنقدر نقدّمها: الصلاحية بتتحسب على البنش. */
    private fun actionsAt(clock: () -> Long, gate: PermissionGate = PermissionGate(), list: List<NovaAction> = NovaCatalog.all) =
        NovaActions(gate, null, list, clock)

    private fun deleteAction() =
        NovaAction("delete_file", GateCategory.DELETE, GateEffect.WRITE, "حذف") { it["path"].orEmpty() }

    @Test
    fun unknownActionNeverRuns() {
        val body = Body()
        val out = actions(PermissionGate()).invoke("rm_rf", mapOf("path" to "/"), body.commit())
        assertTrue(out is NovaOutcome.Unknown)
        assertEquals(0, body.runs)
    }

    @Test
    fun blockedCategoryNeverRuns() {
        val body = Body()
        val gate = PermissionGate()
        val money = NovaAction("pay", GateCategory.MONEY, GateEffect.EXECUTE, "دفع") { "wallet" }
        val out = actions(gate, catalog(listOf(money))).invoke("pay", emptyMap(), body.commit())
        assertTrue(out is NovaOutcome.Blocked)
        assertEquals(0, body.runs)
    }

    @Test
    fun allowedRunsOnce() {
        val body = Body()
        val out = actions(PermissionGate()).invoke(NovaCatalog.SAVE_FILE, mapOf("mime" to "image/png"), body.commit())
        assertTrue(out is NovaOutcome.Ran)
        assertTrue((out as NovaOutcome.Ran).ok)
        assertEquals(1, body.runs)
    }

    @Test
    fun askRunsNothingUntilTheOwnerAnswers() {
        val body = Body()
        val delete = NovaAction("delete_file", GateCategory.DELETE, GateEffect.WRITE, "حذف") { it["path"].orEmpty() }
        val a = actions(PermissionGate(), catalog(listOf(delete)))
        val asked = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), body.commit())
        assertTrue(asked is NovaOutcome.NeedsApproval)
        assertEquals(0, body.runs)
        assertEquals(1, a.pendingCount())
        // السؤال بياخد وسايط الفعل معاه، عشان الصفحة تعيد نفس النداء بعد الموافقة.
        assertEquals("/sdcard/x", (asked as NovaOutcome.NeedsApproval).question.args["path"])

        val ok = a.answer(asked.id, asked.token, GateAnswer.ONCE)
        assertTrue(ok is NovaOutcome.Ran)
        assertEquals(1, body.runs)
        assertEquals(0, a.pendingCount())
    }

    @Test
    fun oneShotApprovalForATextToolRunsOnTheRetryAndOnlyOnce() {
        // أداة بترجع نص (زي أدوات الجهاز): الموافقة بتمنح سماح مرة واحدة، والنداء اللي بعدها هو اللي بينفّذ.
        var runs = 0
        val a = actions(PermissionGate())
        val first = a.invoke(NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs"), Commit { runs++; true }, DraftSink { }, permitOnly = true)
        assertTrue(first is NovaOutcome.NeedsApproval)
        assertEquals(0, runs)

        assertTrue(a.answer((first as NovaOutcome.NeedsApproval).id, (first as NovaOutcome.NeedsApproval).token, GateAnswer.ONCE) is NovaOutcome.Granted)
        assertEquals(0, runs)

        val retry = a.invoke(NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs"), Commit { runs++; true })
        assertTrue(retry is NovaOutcome.Ran)
        assertEquals(1, runs)

        // السماح اتاكل: المرة اللي بعدها بتسأل تاني.
        val third = a.invoke(NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs"), Commit { runs++; true })
        assertTrue(third is NovaOutcome.NeedsApproval)
        assertEquals(1, runs)
    }

    @Test
    fun rejectionRunsNothingAndLeavesNoRule() {
        val body = Body()
        val delete = NovaAction("delete_file", GateCategory.DELETE, GateEffect.WRITE, "حذف") { it["path"].orEmpty() }
        val gate = PermissionGate()
        val a = actions(gate, catalog(listOf(delete)))
        val asked = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), body.commit()) as NovaOutcome.NeedsApproval
        val out = a.answer(asked.id, asked.token, GateAnswer.REJECT)
        assertTrue(out is NovaOutcome.Denied)
        assertEquals(0, body.runs)
        assertTrue(gate.rules().isEmpty())
        // سؤال اتشال: الجواب التاني مش هينفّذ حاجة.
        assertTrue(a.answer(asked.id, asked.token, GateAnswer.ONCE) is NovaOutcome.Denied)
        assertEquals(0, body.runs)
    }

    @Test
    fun alwaysBecomesADurableRuleAndStopsAsking() {
        val store = Store()
        val gate = PermissionGate(store, store)
        val delete = NovaAction("delete_file", GateCategory.DELETE, GateEffect.WRITE, "حذف") { it["path"].orEmpty() }
        val a = actions(gate, catalog(listOf(delete)))
        val first = Body()
        val asked = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), first.commit()) as NovaOutcome.NeedsApproval
        assertTrue(a.answer(asked.id, asked.token, GateAnswer.ALWAYS) is NovaOutcome.Ran)
        assertEquals(1, first.runs)
        assertEquals(1, gate.rules().size)

        val second = Body()
        val again = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), second.commit())
        assertTrue(again is NovaOutcome.Ran)
        assertEquals(1, second.runs)

        // القاعدة عاشت بعد إعادة التحميل، ومربوطة بنفس الوسايط.
        val reloaded = PermissionGate(store, store)
        assertEquals(GateState.ALLOWED, reloaded.decide(GateCategory.DELETE, "/sdcard/x", GateEffect.WRITE, mapOf("path" to "/sdcard/x")).state)
    }


    /**
     * الحالة السلبية اللي المراجعة طلبتها: موافقة «مرة واحدة» على أمر بمعاملات (أ) ما تفتحش الباب
     * لأمر تاني بنفس الأداة بمعاملات (ب). قبل الإصلاح كان السماح مربوط باسم الأداة بس.
     */
    @Test
    fun oneShotApprovalIsBoundToTheExactArguments() {
        var runs = 0
        val a = actions(PermissionGate())
        val first = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { runs++; true }, DraftSink { }, permitOnly = true
        )
        assertTrue(first is NovaOutcome.NeedsApproval)
        assertTrue(a.answer((first as NovaOutcome.NeedsApproval).id, (first as NovaOutcome.NeedsApproval).token, GateAnswer.ONCE) is NovaOutcome.Granted)
        assertEquals(0, runs)

        val other = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "pm"),
            Commit { runs++; true }, DraftSink { }, permitOnly = true
        )
        assertTrue(other is NovaOutcome.NeedsApproval)
        assertEquals(0, runs)

        val same = a.invoke(NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"), Commit { runs++; true })
        assertTrue(same is NovaOutcome.Ran)
        assertEquals(1, runs)
    }

    @Test
    fun oneShotApprovalIsNotFooledByArgumentOrder() {
        var runs = 0
        val a = actions(PermissionGate())
        val first = a.invoke(
            NovaCatalog.DEVICE_COMMAND, linkedMapOf("tool" to "revoke", "arg" to "com.x", "perm" to "op:CAMERA"),
            Commit { runs++; true }, DraftSink { }, permitOnly = true
        ) as NovaOutcome.NeedsApproval
        a.answer(first.id, first.token, GateAnswer.ONCE)
        val same = a.invoke(
            NovaCatalog.DEVICE_COMMAND, linkedMapOf("perm" to "op:CAMERA", "arg" to "com.x", "tool" to "revoke"),
            Commit { runs++; true }
        )
        assertTrue(same is NovaOutcome.Ran)
        assertEquals(1, runs)
    }

    @Test
    fun alwaysForOneCommandDoesNotCoverDifferentArguments() {
        val store = Store()
        val gate = PermissionGate(store, store)
        val a = actions(gate)
        val asked = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { true }, DraftSink { }, permitOnly = true
        ) as NovaOutcome.NeedsApproval
        assertTrue(a.answer(asked.id, asked.token, GateAnswer.ALWAYS) is NovaOutcome.Granted)
        assertEquals(1, gate.rules().size)
        assertEquals(GateState.ALLOWED, gate.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE, mapOf("tool" to "labs", "arg" to "appops")).state)
        assertEquals(GateState.ASK, gate.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE, mapOf("tool" to "labs", "arg" to "pm")).state)
        val reloaded = PermissionGate(store, store)
        assertEquals(GateState.ALLOWED, reloaded.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE, mapOf("tool" to "labs", "arg" to "appops")).state)
        assertEquals(GateState.ASK, reloaded.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE, mapOf("tool" to "labs", "arg" to "pm")).state)
    }

    @Test
    fun theQuestionShowsTheArgumentsBeingApproved() {
        val a = actions(PermissionGate())
        val asked = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { true }, DraftSink { }, permitOnly = true
        ) as NovaOutcome.NeedsApproval
        val text = asked.question.text()
        assertTrue(text, text.contains("arg = appops"))
        assertTrue(text, text.contains("tool = labs"))
    }

    @Test
    fun rulesCanBeListedAndRevoked() {
        val store = Store()
        val gate = PermissionGate(store, store)
        val a = actions(gate)
        val asked = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { true }, DraftSink { }, permitOnly = true
        ) as NovaOutcome.NeedsApproval
        a.answer(asked.id, asked.token, GateAnswer.ALWAYS)
        assertEquals(1, gate.rules().size)
        assertEquals("labs", gate.rules()[0].resource)
        assertEquals(mapOf("arg" to "appops", "tool" to "labs"), gate.rules()[0].args)

        assertTrue(gate.revoke(0))
        assertTrue(gate.rules().isEmpty())
        /* الموافقة نفسها سابت سماح مرة واحدة لسه معلّق، وبيمشي مرة واحدة زي أي «مرة واحدة»،
           وبعد كده السؤال بيرجع لأن القاعدة اتشالت. */
        val pendingOnce = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { true }
        )
        assertTrue(pendingOnce is NovaOutcome.Ran)
        val again = a.invoke(
            NovaCatalog.DEVICE_COMMAND, mapOf("tool" to "labs", "arg" to "appops"),
            Commit { true }, DraftSink { }, permitOnly = true
        )
        assertTrue(again is NovaOutcome.NeedsApproval)
    }

    @Test
    fun sendToolHasNoPathToExecuteWithoutTheOwnerTappingSend() {
        val body = Body()
        val gate = PermissionGate()
        val a = actions(gate)
        val drafts = ArrayList<SendDraft>()
        val out = a.invoke(
            NovaCatalog.SEND_SMS,
            mapOf("target" to "+201061435100", "text" to "تمام"),
            body.commit(),
            DraftSink { drafts.add(it) }
        )
        assertTrue(out is NovaOutcome.Drafted)
        assertEquals(0, body.runs)
        assertEquals(1, drafts.size)
        assertEquals("+201061435100", drafts[0].target)
        assertEquals("تمام", drafts[0].body)
        assertEquals(0, a.pendingCount())
    }

    @Test
    fun evenAFullAllowRuleNeverTurnsASendIntoAnExecution() {
        val body = Body()
        val store = Store()
        val gate = PermissionGate(store, store)
        assertTrue(gate.remember(GateCategory.SEND, "*", GateState.ALLOWED))
        val a = actions(gate)
        for (id in listOf(NovaCatalog.SHARE, NovaCatalog.SEND_SMS, NovaCatalog.SEND_WHATSAPP, NovaCatalog.SEND_EMAIL)) {
            val out = a.invoke(id, mapOf("target" to "x", "text" to "y"), body.commit())
            assertTrue(id, out is NovaOutcome.Drafted)
        }
        assertEquals(0, body.runs)
    }

    @Test
    fun aBlockedSendProducesNoDraftAtAll() {
        val gate = PermissionGate()
        assertTrue(gate.remember(GateCategory.SEND, "*", GateState.BLOCKED))
        val drafts = ArrayList<SendDraft>()
        val body = Body()
        val out = actions(gate).invoke(NovaCatalog.SHARE, mapOf("text" to "x"), body.commit(), DraftSink { drafts.add(it) })
        assertTrue(out is NovaOutcome.Blocked)
        assertEquals(0, drafts.size)
        assertEquals(0, body.runs)
    }

    @Test
    fun deviceToolsAskByDefaultAndReturnAnApprovalLine() {
        var ran = 0
        NovaGate.reset()
        NovaGate.install(Store(), Store(), null)
        try {
            val text = NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", "labs"), TextBody { ran++; "x" })
            assertTrue(text.startsWith("محتاج موافقة"))
            assertEquals(0, ran)
        } finally {
            NovaGate.reset()
        }
    }

    @Test
    fun readingASecretFileAsksEvenThoughFilesAreAllowed() {
        val body = Body()
        val out = actions(PermissionGate()).invoke(
            NovaCatalog.READ_FILE,
            mapOf("path" to "/data/data/com.builder.htmlapp/files/nova-memory.enc"),
            body.commit()
        )
        assertTrue(out is NovaOutcome.NeedsApproval)
        assertEquals(0, body.runs)
    }

    @Test
    fun commitThatThrowsIsReportedNotPropagated() {
        val out = actions(PermissionGate()).invoke(NovaCatalog.SAVE_FILE, emptyMap(), Commit { throw IllegalStateException("boom") })
        assertTrue(out is NovaOutcome.Ran)
        assertFalse((out as NovaOutcome.Ran).ok)
    }

    @Test
    fun pendingQuestionsAreCapped() {
        val delete = NovaAction("delete_file", GateCategory.DELETE, GateEffect.WRITE, "حذف") { it["path"].orEmpty() }
        val a = actions(PermissionGate(), catalog(listOf(delete)))
        var last: NovaOutcome? = null
        repeat(NovaActions.MAX_PENDING + 1) {
            last = a.invoke("delete_file", mapOf("path" to "/sdcard/$it"), Commit { true })
        }
        assertTrue(last is NovaOutcome.Denied)
        assertEquals(NovaActions.MAX_PENDING, a.pendingCount())
    }

    @Test
    fun gatedTextRunsOnlyOnAllowAndReportsTheReason() {
        var ran = 0
        val body = TextBody { ran++; "تم" }
        val store = Store()
        NovaGate.reset()
        NovaGate.install(store, store, null)
        val allowed = try {
            // «أوامر» بيسأل افتراضياً: قاعدة صريحة بتسمح، وبعدها النص بيرجع.
            NovaGate.gate()!!.remember(GateCategory.COMMANDS, "appops", GateState.ALLOWED)
            NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", "appops"), body)
        } finally {
            NovaGate.reset()
        }
        assertEquals("تم", allowed)
        assertEquals(1, ran)

        // ممنوع بقاعدة: مفيش تنفيذ، والنص بيقول ليه.
        NovaGate.reset()
        NovaGate.install(Store(), Store(), null)
        try {
            NovaGate.gate()!!.remember(GateCategory.COMMANDS, "labs", GateState.BLOCKED)
            val blocked = NovaGate.gatedText(NovaCatalog.DEVICE_COMMAND, NovaGate.args("tool", "labs"), body)
            assertTrue(blocked.startsWith("ممنوع"))
            assertEquals(1, ran)
        } finally {
            NovaGate.reset()
        }
    }

    @Test
    fun uninstalledGateRefusesEverything() {
        NovaGate.reset()
        val body = Body()
        val out = NovaGate.invoke(NovaCatalog.SAVE_FILE, emptyMap(), body.commit())
        assertTrue(out is NovaOutcome.Denied)
        assertEquals(0, body.runs)
        assertFalse(NovaGate.installed())
        assertNull(NovaGate.gate())
    }

    @Test
    fun installedGateRunsTheSameOrderAndKeepsItsRules() {
        val store = Store()
        NovaGate.reset()
        NovaGate.install(store, store, null)
        try {
            assertTrue(NovaGate.installed())
            val body = Body()
            assertTrue(NovaGate.invoke(NovaCatalog.SAVE_FILE, emptyMap(), body.commit()) is NovaOutcome.Ran)
            assertEquals(1, body.runs)
            assertTrue(NovaGate.args("target", "+20", "text", "hi").size == 2)
            assertTrue(NovaGate.gate()!!.remember(GateCategory.COMMANDS, "labs", GateState.BLOCKED))
            assertTrue(store.text.contains("COMMANDS\tBLOCKED\tlabs"))
        } finally {
            NovaGate.reset()
        }
    }

    @Test
    fun aQuestionIsOnlyAnsweredByItsOwnTicket() {
        // رقم السؤال لوحده ما بقاش كفاية: الجواب لازم يجيب البصمة اللي السؤال اتبعت بيها.
        val body = Body()
        val a = actionsAt({ 1_000L }, list = catalog(listOf(deleteAction())))
        val asked = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), body.commit()) as NovaOutcome.NeedsApproval
        assertTrue(asked.token.isNotEmpty())
        assertEquals(0, body.runs)

        // بلا token
        assertTrue(a.answer(asked.id, "", GateAnswer.ONCE) is NovaOutcome.Denied)
        assertEquals(0, body.runs)

        // ببصمة فعل تاني
        val other = a.invoke("delete_file", mapOf("path" to "/sdcard/y"), body.commit()) as NovaOutcome.NeedsApproval
        assertTrue(a.answer(asked.id, other.token, GateAnswer.ONCE) is NovaOutcome.Denied)
        assertEquals(0, body.runs)

        // بالبصمة الصح
        val ok = a.answer(asked.id, asked.token, GateAnswer.ONCE)
        assertTrue(ok is NovaOutcome.Ran)
        assertEquals(1, body.runs)
    }

    @Test
    fun aQuestionThatWaitedTooLongIsRefusedAndDropped() {
        var t = 1_000L
        val body = Body()
        val a = actionsAt({ t }, list = catalog(listOf(deleteAction())))
        val asked = a.invoke("delete_file", mapOf("path" to "/sdcard/x"), body.commit()) as NovaOutcome.NeedsApproval
        assertEquals(1, a.pendingCount())

        t += GateTicket.TTL_MS + 1
        assertTrue(a.answer(asked.id, asked.token, GateAnswer.ONCE) is NovaOutcome.Denied)
        assertEquals(0, body.runs)
        assertEquals(0, a.pendingCount())
    }

    @Test
    fun anExpiredQuestionIsPrunedBeforeTheNextOneIsAsked() {
        var t = 1_000L
        val body = Body()
        val a = actionsAt({ t }, list = catalog(listOf(deleteAction())))
        a.invoke("delete_file", mapOf("path" to "/sdcard/1"), body.commit())
        t += GateTicket.TTL_MS + 1
        val fresh = a.invoke("delete_file", mapOf("path" to "/sdcard/2"), body.commit()) as NovaOutcome.NeedsApproval
        assertEquals(1, a.pendingCount())
        assertTrue(a.answer(fresh.id, fresh.token, GateAnswer.ONCE) is NovaOutcome.Ran)
    }
}

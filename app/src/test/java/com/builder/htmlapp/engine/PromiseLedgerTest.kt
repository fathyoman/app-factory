package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الوعود والبوابة: الحاجات اللي الطبقة الأصلية بتملكها (٢٤ ديسمبر).
 *
 * اللي بيتقاس هنا:
 *  - الوعد بيتطلع من الكلام العادي بس لما يكون فيه فعل مستقبلي **و** وقت مفهوم.
 *  - الوعد بيفضل بعد إغلاق التطبيق: بنكتب ملف وبنقراه من نسخة جديدة.
 *  - الملف بيتكتب atomic، فمفيش ملف نص-مكتوب.
 *  - إنشاء أداة (TOOLS) بيسأل دايماً، ومفيش قاعدة بتقدر تسمح بيه.
 *
 * اللي مابيتقاسش: الجدولة الفعلية (AlarmManager) والتنفيذ في وقته — دول على الجهاز.
 */
class PromiseLedgerTest {

    private fun dir(): File = File(System.getProperty("java.io.tmpdir"), "nova-promises-" + System.nanoTime())

    @Test fun aPromiseNeedsBothAFutureActionAndATime() {
        val l = PromiseLedger(dir()) { 1_000_000L }
        assertNotNull("وعد فيه فعل ووقت", l.extract("هبعتلك الملف بعد ساعة", 1_000_000L))
        assertNull("فعل من غير وقت", l.extract("هبعتلك الملف", 1_000_000L))
        assertNull("وقت من غير فعل", l.extract("بكرة", 1_000_000L))
        assertNull("أمر مش وعد", l.extract("ابعتلي الملف بكرة", 1_000_000L))
    }

    @Test fun theTimeComesFromTheWordsNotFromAGuess() {
        val l = PromiseLedger(dir()) { 0L }
        val base = 1_700_000_000_000L
        assertEquals(base + 30 * 60_000L, l.extract("هفكرك بعد ٣٠ دقيقة", base)!!.dueAt)
        assertEquals(base + 2 * 3_600_000L, l.extract("هكلمك بعد ساعتين", base)?.dueAt ?: -1)
        assertNull("وقت مش مفهوم مابيتخمّنش", l.extract("هبعتلك قريب", base))
    }

    @Test fun aPromiseSurvivesARestart() {
        val d = dir()
        val first = PromiseLedger(d) { 5_000L }
        val p = first.add(first.extract("هبعتلك التقرير بعد ساعة", 5_000L)!!, 5_000L)!!
        assertTrue(p.id > 0)
        /* نسخة جديدة من نفس المجلد = نفس الملف: الوعد لازم يفضل. */
        val second = PromiseLedger(d) { 5_000L }
        assertEquals(1, second.all().size)
        assertEquals("هبعتلك التقرير بعد ساعة", second.all()[0].text)
        assertEquals(p.dueAt, second.all()[0].dueAt)
        assertEquals(PromiseLedger.State.PENDING, second.all()[0].state)
    }

    @Test fun dueReturnsOnlyWhatIsActuallyDue() {
        val d = dir()
        val l = PromiseLedger(d) { 1_000L }
        val p = l.add(l.extract("هبعتلك الملف بعد ساعة", 1_000L)!!, 1_000L)!!
        assertTrue("قبل الوقت مفيش استحقاق", l.due(p.dueAt - 1).isEmpty())
        assertEquals(1, l.due(p.dueAt).size)
        l.mark(p.id, PromiseLedger.State.DONE)
        assertTrue("بعد ما اتعمل مابقاش مستحق", l.due(p.dueAt + 10).isEmpty())
    }

    @Test fun secretsAndCardsAreNeverStored() {
        val l = PromiseLedger(dir()) { 0L }
        assertNull(l.extract("هبعتلك رقم الكارت 4111111111111111 بعد ساعة", 0L))
        assertNull(l.extract("هبعتلك كلمة السر بعد ساعة", 0L))
    }

    @Test fun theFileIsWrittenWholeOrNotAtAll() {
        val d = dir()
        val l = PromiseLedger(d) { 0L }
        l.add(PromiseLedger.Due("هبعتلك أ بعد ساعة", 3_600_000L), 0L)
        l.add(PromiseLedger.Due("هبعتلك ب بعد ساعة", 3_600_000L), 0L)
        val f = File(d, "promises.json")
        assertTrue("الملف مش مكتوب", f.exists())
        assertTrue("فيه ملف tmp سايب", !File(d, "promises.json.tmp").exists())
        val text = f.readText()
        assertTrue("الملف ناقص", text.trimEnd().endsWith("]}"))
        assertTrue("الوعود مش جواه", text.contains("هبعتلك أ") && text.contains("هبعتلك ب"))
    }

    @Test fun theLedgerIsBounded() {
        val d = dir()
        val l = PromiseLedger(d) { 0L }
        repeat(PromiseLedger.MAX + 20) { i ->
            l.add(PromiseLedger.Due("هبعتلك رقم $i بعد ساعة", 3_600_000L), i.toLong())
        }
        assertTrue("مفيش سقف", l.all().size <= PromiseLedger.MAX)
    }

    /* ------------------------------------------------------------------ البوابة */

    private class Store : GateLoad, GateSave {
        var text = ""
        override fun read(): String = text
        override fun write(text: String) { this.text = text }
    }

    private fun gate(loaded: String = ""): PermissionGate = PermissionGate(
        object : GateLoad { override fun read(): String = loaded },
        object : GateSave { override fun write(text: String) { } }
    )

    @Test fun creatingAToolAlwaysAsks() {
        val g = gate()
        val d = g.decide(GateCategory.TOOLS, "make_tool", GateEffect.WRITE)
        assertEquals(GateState.ASK, d.state)
        assertTrue("السبب مش مكتوب", d.why.isNotBlank())
    }

    @Test fun aRememberedAlwaysCannotSilenceToolCreation() {
        /* قاعدة «دايماً» على TOOLS لازم تترفض وقت التحميل — وإلا تبقى باب خلفي. */
        val g = gate("TOOLS\tALLOWED\tmake_tool")
        val d = g.decide(GateCategory.TOOLS, "make_tool", GateEffect.WRITE)
        assertEquals(GateState.ASK, d.state)
        assertTrue("القاعدة اتقبلت", g.rules().none { it.category == GateCategory.TOOLS })
    }

    @Test fun theCommandLineAddsAndListsAndCloses() {
        val d = dir()
        val base = 1_700_000_000_000L
        val added = PromiseLedger.handle(d, "add هبعتلك الملف بعد ساعة", base)
        assertTrue("ردّ التسجيل بيقول إيه اللي اتسجل: $added", added.contains("سجّلت"))
        assertTrue("الوعد المفتوح بيتعرض", PromiseLedger.handle(d, "list", base).contains("هبعتلك"))
        assertTrue("الوعد اللي وقته جه بيتعرض", PromiseLedger.handle(d, "due", base + 3_600_000L).contains("هبعتلك"))
        assertEquals("مفيش وعد وقته جه قبل وقته", "مفيش وعد وقته جه.", PromiseLedger.handle(d, "due", base))
        assertTrue("الإغلاق بيرجّع تأكيد", PromiseLedger.handle(d, "done 1", base).contains("اتظبط"))
        assertEquals("بعد الإغلاق مابقاش مفتوح", "مفيش وعود مفتوحة.", PromiseLedger.handle(d, "list", base))
    }

    @Test fun theCommandLineRefusesWhatIsNotAPromise() {
        val d = dir()
        assertTrue(PromiseLedger.handle(d, "add بكرة", 1_700_000_000_000L).contains("مش وعد"))
        assertTrue(PromiseLedger.handle(d, "add", 1_700_000_000_000L).contains("اكتب"))
        assertTrue(PromiseLedger.handle(d, "xyz", 1_700_000_000_000L).contains("مش معروف"))
        assertTrue(PromiseLedger.handle(d, "done abc", 1_700_000_000_000L).contains("رقم"))
        assertTrue(PromiseLedger.handle(d, "done 99", 1_700_000_000_000L).contains("مفيش وعد"))
    }

    @Test fun onlyPendingPromisesGetAnAlarm() {
        val d = dir()
        val l = PromiseLedger(d) { 0L }
        val a = l.add(PromiseLedger.Due("هبعتلك أ بعد ساعة", 3_600_000L), 0L)!!
        l.add(PromiseLedger.Due("هبعتلك ب بعد ساعة", 3_600_000L), 0L)
        assertEquals(2, l.pending().size)
        l.mark(a.id, PromiseLedger.State.DONE)
        assertEquals("الوعد اللي اتعمل مش بياخد منبه", 1, l.pending().size)
    }

    @Test fun missedIsRecordedOnlyAfterTheGrace() {
        val d = dir()
        val l = PromiseLedger(d) { 0L }
        val p = l.add(PromiseLedger.Due("هبعتلك الملف بعد ساعة", 3_600_000L), 0L)!!
        assertEquals("جوّه فترة السماح مفيش MISSED", 0, l.sweepMissed(p.dueAt + 5 * 60_000L))
        assertEquals(PromiseLedger.State.PENDING, l.all()[0].state)
        assertEquals("بعد السماح بيتسجّل فايت", 1, l.sweepMissed(p.dueAt + 20 * 60_000L))
        assertEquals(PromiseLedger.State.MISSED, l.all()[0].state)
        assertEquals("مابيتسجّلش مرتين", 0, l.sweepMissed(p.dueAt + 60 * 60_000L))
    }

    @Test fun whatWasMarkedMissedStaysMissedAfterRestart() {
        val d = dir()
        val l = PromiseLedger(d) { 0L }
        val p = l.add(PromiseLedger.Due("هكلمك بعد ساعتين", 7_200_000L), 0L)!!
        l.sweepMissed(p.dueAt + 3_600_000L)
        val after = PromiseLedger(d) { 0L }
        assertEquals(PromiseLedger.State.MISSED, after.all()[0].state)
        assertTrue("الوعد الفايت مش هيتعمّله منبه", after.pending().isEmpty())
    }
}

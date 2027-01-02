package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أداة الكتب: بتفرّق بين «مفيش في الكتب» و«الكتب مش منزّلة» و«البحث وقع»، ومابتقولش نجحت من
 * غير مقطع.
 */
class NativeBookSkillsTest {

    private fun tool(json: String) = NativeBookSkills.build { json }

    private fun run(json: String, q: String = "التوبة") = tool(json).execute(mapOf("query" to q))

    @Test
    fun passagesComeBackAsTheAnswer() {
        val (ok, text) = run("{\"ok\":true,\"inBooks\":true,\"answer\":\"[1] التوبة — باب التوبة\\nومعناه الرجوع\"}")
        assertTrue(text, ok)
        assertTrue(text, text.contains("باب التوبة"))
    }

    @Test
    fun booksThatAreNotInstalledSaySoInsteadOfNothingFound() {
        val (ok, text) = run("{\"ok\":false,\"inBooks\":false,\"reason\":\"corpus-not-installed\",\"answer\":\"الكتب مش منزّلة على الموبايل.\"}")
        assertTrue(!ok)
        assertTrue(text, text.contains("مش منزّلة"))
        assertTrue("مايقولش إن السؤال مش في الكتب: " + text, !text.contains("مفيش مقطع"))
    }

    @Test
    fun aQuestionTheBooksDoNotHaveSaysThatAndNotTheOther() {
        val (ok, text) = run("{\"ok\":true,\"inBooks\":false,\"reason\":\"not-in-books\",\"answer\":\"\"}")
        assertTrue(!ok)
        assertTrue(text, text.contains("مفيش مقطع"))
        assertTrue(text, !text.contains("مش منزّلة"))
    }

    @Test
    fun aBrokenSearchIsReportedWithItsReason() {
        val (ok, text) = run("{\"ok\":false,\"inBooks\":false,\"reason\":\"search-failed: no such module: fts5\"}")
        assertTrue(!ok)
        assertTrue(text, text.contains("ماقدرش يشتغل"))
        assertTrue(text, text.contains("fts5"))
    }

    @Test
    fun anUnreadableReplyIsNotCountedAsAFinding() {
        val (ok, text) = run("مش JSON")
        assertTrue(!ok)
        assertTrue(text, text.contains("مش مفهوم"))
    }

    @Test
    fun anEmptyQueryIsRefusedBeforeAnySearch() {
        var called = false
        val t = NativeBookSkills.build { called = true; "{}" }
        val (ok, _) = t.execute(mapOf("query" to "  "))
        assertTrue(!ok)
        assertTrue("مايلمسش الفهرس بكلمة فاضية", !called)
    }

    @Test
    fun aLookupThatThrowsIsAFailureNotAEmptyResult() {
        val t = NativeBookSkills.build { throw IllegalStateException("db closed") }
        val (ok, text) = t.execute(mapOf("query" to "التوبة"))
        assertTrue(!ok)
        assertTrue(text, text.contains("وقع"))
    }

    @Test
    fun theToolIsReadOnly() {
        assertEquals(Risk.SAFE, tool("{}").risk(emptyMap()))
        assertEquals(NativeBookSkills.ID, tool("{}").id)
    }

    /* مفيش بواب بالكلمات: كل سؤال بيدخل البحث. اللي بيفرّق نتيجة البحث، مش صياغة السؤال. */
    @Test
    fun everyQuestionGoesThroughTheBooksFirst() {
        val asked = ArrayList<String>()
        val found = NativeBookSkills.searchFirst({ q -> asked.add(q); "{\"ok\":true,\"inBooks\":false,\"reason\":\"not-in-books\"}" }, "افتح الكاميرا", 500)
        assertTrue(found is NativeBookSkills.Lookup.NotFound)
        assertEquals(listOf("افتح الكاميرا"), asked)
    }

    @Test
    fun thePassagesComeBackStructuredWithTheSameSearch() {
        val found = NativeBookSkills.searchFirst(
            { "{\"ok\":true,\"inBooks\":true,\"answer\":\"[1] التوبة — باب التوبة\",\"citations\":[" +
                "{\"book\":\"إحياء علوم الدين\",\"heading\":\"باب التوبة\",\"text\":\"التوبة أول المنازل\"}]}" },
            "التوبة",
            2_000L
        )
        assertTrue(found is NativeBookSkills.Lookup.Found)
        val f = found as NativeBookSkills.Lookup.Found
        assertTrue("النص للرد المحلي", f.text.contains("باب التوبة"))
        assertEquals(1, f.passages.size)
        assertEquals("إحياء علوم الدين", f.passages[0].book)
        assertEquals("باب التوبة", f.passages[0].heading)
        assertEquals("التوبة أول المنازل", f.passages[0].text)
    }

    @Test
    fun aSearchWithoutCitationsHasNoPassages() {
        val found = NativeBookSkills.searchFirst(
            { "{\"ok\":true,\"inBooks\":true,\"answer\":\"جواب مختصر\"}" },
            "سؤال",
            2_000L
        )
        val f = found as NativeBookSkills.Lookup.Found
        assertTrue("مايخترعش مقطع من النص", f.passages.isEmpty())
    }
}

/** الشكل اللي بيروح الطابور: عناوين ومواضع، الأفضل الأول، ومقصوص على السقف. */
class NativeBookQueueAnswerTest {

    private fun json(vararg cites: Pair<String, String>): String {
        val arr = StringBuilder()
        for ((i, c) in cites.withIndex()) {
            if (i > 0) arr.append(",")
            arr.append("{\"book\":\"").append(c.first).append("\",\"heading\":\"باب ").append(i + 1)
                .append("\",\"text\":\"").append(c.second).append("\"}")
        }
        return "{\"ok\":true,\"inBooks\":true,\"reason\":\"passages\",\"answer\":\"مقاطع\",\"citations\":[" + arr + "]}"
    }

    @Test
    fun passagesComeBackWithTheirBookAndHeadingBestFirst() {
        val a = NativeBookSkills.queueAnswer(json("إحياء علوم الدين" to "التوبة أول المنازل", "منهاج العابدين" to "الصبر نصف الإيمان"))
        assertTrue(a.ok)
        assertTrue(a.output, a.output.contains("إحياء علوم الدين"))
        assertTrue(a.output, a.output.contains("التوبة أول المنازل"))
        assertTrue("الترتيب زي ما جه من البحث", a.output.indexOf("إحياء") < a.output.indexOf("منهاج"))
    }

    @Test
    fun theAnswerIsCutAtTheLastWholePassageUnderTheCap() {
        val long = "كلمة ".repeat(120)
        val a = NativeBookSkills.queueAnswer(json("كتاب أ" to long, "كتاب ب" to long, "كتاب ج" to long), limit = 6, cap = 900)
        assertTrue(a.ok)
        assertTrue("لازم يفضل تحت السقف: " + a.output.length, a.output.length <= 900)
        assertTrue("مايقطعش في نص مقطع", !a.output.endsWith("كلم"))
    }

    @Test
    fun theLimitIsRespected() {
        val a = NativeBookSkills.queueAnswer(json("أ" to "نص ١", "ب" to "نص ٢", "ج" to "نص ٣"), limit = 2)
        assertTrue(a.ok)
        assertEquals(2, a.output.lines().size)
    }

    @Test
    fun nothingFoundIsAFailureWithAReasonNotAnInventedAnswer() {
        val a = NativeBookSkills.queueAnswer("{\"ok\":true,\"inBooks\":false,\"reason\":\"not-in-books\",\"answer\":\"\"}")
        assertTrue(!a.ok)
        assertTrue(a.output, a.output.contains("مفيش مقطع"))
    }

    @Test
    fun aMissingPackIsAFailureThatNamesThePack() {
        val a = NativeBookSkills.queueAnswer("{\"ok\":false,\"inBooks\":false,\"reason\":\"corpus-not-installed\"}")
        assertTrue(!a.ok)
        assertTrue(a.output, a.output.contains("مش منزّلة"))
    }

    @Test
    fun aSearchThatThrowsIsAFailureNotSilence() {
        val a = NativeBookSkills.queueSearch({ throw IllegalStateException("db closed") }, "التوبة")
        assertTrue(!a.ok)
        assertTrue(a.output, a.output.contains("وقع"))
    }

    @Test
    fun anEmptyQueryNeverReachesTheSearch() {
        var called = false
        val a = NativeBookSkills.queueSearch({ called = true; json() }, "  ")
        assertTrue(!a.ok)
        assertTrue(!called)
    }
}

/** الكتب الأول: نتيجة البحث هي اللي بتقرر، والميزانية بتمنع سؤال يستنى بحث بطيء. */
class NativeBookFirstTest {

    private fun hit() = "{\"ok\":true,\"inBooks\":true,\"reason\":\"passages\",\"answer\":\"[1] التوبة — باب التوبة\"}"
    private fun miss() = "{\"ok\":true,\"inBooks\":false,\"reason\":\"not-in-books\",\"answer\":\"\"}"

    @Test
    fun aPassageFoundIsTheAnswer() {
        val r = NativeBookSkills.searchFirst({ hit() }, "ايه التوبة", 500)
        assertTrue(r is NativeBookSkills.Lookup.Found)
        assertTrue((r as NativeBookSkills.Lookup.Found).text.contains("باب التوبة"))
    }

    @Test
    fun booksThatDoNotHaveItFallThroughToTheModel() {
        assertTrue(NativeBookSkills.searchFirst({ miss() }, "ازيك", 500) is NativeBookSkills.Lookup.NotFound)
    }

    @Test
    fun aSearchThatTakesTooLongFallsThroughInsteadOfHoldingTheTurn() {
        val started = System.currentTimeMillis()
        val r = NativeBookSkills.searchFirst({ Thread.sleep(3000); hit() }, "ايه التوبة", 150)
        val took = System.currentTimeMillis() - started
        assertTrue("لازم يرجع بعد الميزانية مش بعد البحث: $took", took < 1500)
        assertTrue(r is NativeBookSkills.Lookup.TooSlow)
    }

    @Test
    fun aMissingPackIsReportedAsAFailureWithItsReason() {
        val r = NativeBookSkills.searchFirst({ "{\"ok\":false,\"inBooks\":false,\"reason\":\"corpus-not-installed\"}" }, "سؤال", 500)
        assertTrue(r is NativeBookSkills.Lookup.Failed)
        assertTrue((r as NativeBookSkills.Lookup.Failed).reason.contains("مش منزّلة"))
    }

    @Test
    fun aSearchThatThrowsIsAFailureNotASilentMiss() {
        val r = NativeBookSkills.searchFirst({ throw IllegalStateException("db closed") }, "سؤال", 500)
        assertTrue(r is NativeBookSkills.Lookup.Failed)
    }

    @Test
    fun anEmptyQuestionDoesNotSearchAtAll() {
        var called = false
        val r = NativeBookSkills.searchFirst({ called = true; hit() }, "   ", 500)
        assertTrue(r is NativeBookSkills.Lookup.NotFound)
        assertTrue(!called)
    }
}

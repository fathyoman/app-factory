package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تنفيذ أمر جاي من الطابور: المدمّر بيسأل، والمكتوب بيروح لبحث الكتب، والحر بيروح لمسار الأدوات،
 * والبلاغ بيتبعت في كل الحالات.
 */
class CommandRunnerTest {

    private class Fake {
        val calls = ArrayList<Pair<String, String?>>()
        fun http(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return 200 to "{\"ok\":true}"
        }
        fun resultBodies(): List<String> = calls.filter { it.first.endsWith("/result") }.map { it.second ?: "" }
    }

    private fun cmd(id: Long = 1, text: String = "افتح الكاميرا", destructive: Boolean = false, type: String = "", query: String = "", limit: Int = 6) =
        CommandQueueClient.Command(id, text, destructive, type, query, limit)

    private fun runner(
        f: Fake,
        confirmed: MutableList<CommandQueueClient.Command> = ArrayList(),
        searched: MutableList<String> = ArrayList(),
        ran: MutableList<String> = ArrayList(),
        searchOk: Boolean = true,
        ids: RanIds? = null,
        report: ((Long, Boolean, String) -> Boolean)? = null
    ) = CommandRunner(
        CommandQueueClient("https://q.example", "T", f::http),
        { 0L },
        { c -> confirmed.add(c) },
        { q, _ -> searched.add(q); CommandRunner.NativeBookQueueAnswer(searchOk, if (searchOk) "مقاطع" else "مفيش مقطع") },
        { raw -> ran.add(raw); CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") },
        ids,
        report
    )

    @Test
    fun aSearchBooksCommandRunsTheSameBookSearchAndPostsThePassages() {
        val f = Fake()
        val searched = ArrayList<String>()
        val out = runner(f, searched = searched).handle(cmd(text = "{\"type\":\"search_books\",\"query\":\"التوبة\",\"limit\":4}", type = "search_books", query = "التوبة", limit = 4))
        assertTrue(out.ok)
        assertEquals(listOf("التوبة"), searched)
        assertTrue(f.resultBodies()[0].contains("مقاطع"))
        assertTrue(f.resultBodies()[0].contains("\"ok\":true"))
    }

    @Test
    fun aSearchThatFindsNothingIsReportedAsAFailureWithAReason() {
        val f = Fake()
        val out = runner(f, searchOk = false).handle(cmd(type = "search_books", query = "كيميا"))
        assertTrue(!out.ok)
        assertTrue(f.resultBodies()[0].contains("\"ok\":false"))
        assertTrue(f.resultBodies()[0].contains("مفيش مقطع"))
    }

    @Test
    fun aDestructiveCommandIsNeverRunFromTelegram() {
        val f = Fake()
        val confirmed = ArrayList<CommandQueueClient.Command>()
        val ran = ArrayList<String>()
        val out = runner(f, confirmed = confirmed, ran = ran).handle(cmd(text = "امسح كل الملاحظات", destructive = true))
        assertTrue("مايتنفّذش", ran.isEmpty())
        assertTrue("مايقولش نجح", !out.ok)
        assertEquals("لازم يتعمل كارت تأكيد", 1, confirmed.size)
        assertTrue(f.resultBodies()[0], f.resultBodies()[0].contains("محتاج تأكيدك"))
    }

    @Test
    fun aFreeTextCommandRunsThroughTheAppToolPath() {
        val f = Fake()
        val ran = ArrayList<String>()
        val out = runner(f, ran = ran).handle(cmd(text = "افتح الكاميرا"))
        assertTrue(out.ok)
        assertEquals(listOf("افتح الكاميرا"), ran)
        assertTrue(f.resultBodies()[0].contains("اتنفّذ"))
    }

    @Test
    fun aCommandThatThrowsIsReportedAndStillPosted() {
        val f = Fake()
        val r = CommandRunner(
            CommandQueueClient("https://q.example", "T", f::http),
            { 0L },
            { },
            { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "") },
            { throw IllegalStateException("boom") }
        ).handle(cmd(text = "أمر"))
        assertTrue(!r.ok)
        assertTrue(r.posted)
        assertTrue(f.resultBodies()[0].contains("وقع"))
    }

    @Test
    fun theSameCommandIdIsNotRunTwice() {
        val f = Fake()
        val searched = ArrayList<String>()
        val r = runner(f, searched = searched, ids = RanIds(RanIds.Memory()))
        val c = cmd(id = 8, type = "search_books", query = "التوبة")
        assertTrue(r.handle(c).ok)
        val second = r.handle(c)
        assertEquals("البحث اتنفّذ مرة واحدة", 1, searched.size)
        assertTrue("مش هيتنفّذ تاني", second.output.contains("قبل كده"))
        assertEquals("البلاغ بيتبعت في المرتين", 2, f.resultBodies().size)
    }

    @Test
    fun aDuplicateOfAFailedCommandIsReportedAsFailedAgain() {
        val f = Fake()
        val r = runner(f, searchOk = false, ids = RanIds(RanIds.Memory()))
        val c = cmd(id = 5, type = "search_books", query = "كيميا")
        assertTrue(!r.handle(c).ok)
        val second = r.handle(c)
        assertTrue("الفشل مايتحولش لنجاح", !second.ok)
        assertTrue(f.resultBodies()[1].contains("\"ok\":false"))
    }

    @Test
    fun theReportGoesWhereItIsTold() {
        val f = Fake()
        val posts = ArrayList<String>()
        val r = CommandRunner(
            CommandQueueClient("https://q.example", "T", f::http),
            { 0L },
            { },
            { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "مقاطع") },
            { CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") },
            null,
            { id, ok, _ -> posts.add(id.toString() + ":" + ok); true }
        )
        assertTrue(r.handle(cmd(id = 7)).posted)
        assertEquals(listOf("7:true"), posts)
        assertTrue("مفيش HTTP لما البلاغ مشي على السوكت", f.resultBodies().isEmpty())
    }
}

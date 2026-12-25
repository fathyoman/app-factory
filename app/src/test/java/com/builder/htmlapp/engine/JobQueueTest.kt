package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الطابور الدائم: الأمر بيتكتب قبل ما يتنفّذ، فلو العملية اتقتلت مفيش أمر بيضيع.
 *
 * «العملية اتقتلت» بيتحاكى هنا بمثيل جديد من نفس الملف (مفيش ذاكرة مشتركة، القرص بس).
 */
class JobQueueTest {

    private fun temp(): File = File.createTempFile("nova-jobs", ".jsonl").also { it.delete() }

    @Test
    fun aQueuedJobSurvivesTheProcessDying() {
        val f = temp()
        JobQueue(f).append("افتح يوتيوب", 1000L, "j1")
        val afterRestart = JobQueue(f)
        assertEquals(1, afterRestart.pending().size)
        assertEquals("افتح يوتيوب", afterRestart.pending()[0].raw)
        assertEquals(JobQueue.QUEUED, afterRestart.pending()[0].state)
    }

    @Test
    fun aFinishedJobIsNotPendingAndItsAnswerIsKept() {
        val f = temp()
        val q = JobQueue(f)
        q.append("status", 1000L, "j1")
        q.markRunning("j1", 1100L, "status")
        q.finish("j1", 1200L, "status", "alive", JobQueue.DONE)
        val restarted = JobQueue(f)
        assertTrue(restarted.pending().isEmpty())
        assertEquals(JobQueue.DONE, restarted.state("j1"))
        assertEquals("alive", restarted.all()[0].answer)
    }

    @Test
    fun aJobThatWasRunningWhenTheProcessDiedIsReportedNotReRun() {
        val f = temp()
        JobQueue(f).apply {
            append("مهمة طويلة", 1000L, "j1")
            markRunning("j1", 1100L, "مهمة طويلة")
        }
        val restarted = JobQueue(f)
        assertEquals(1, restarted.pending().size)
        assertEquals(JobQueue.RUNNING, restarted.pending()[0].state)
        /* بلاغ للمستخدم بدل تنفيذ تاني: التنفيذ مرتين أخطر من البلاغ. */
        restarted.finish("j1", 1300L, "مهمة طويلة", "انقطع قبل ما يخلص", JobQueue.INTERRUPTED)
        assertTrue(JobQueue(f).pending().isEmpty())
        assertEquals(JobQueue.INTERRUPTED, JobQueue(f).state("j1"))
    }

    @Test
    fun theNewestStateWinsAndNothingIsTruncated() {
        val f = temp()
        val long = "سؤال طويل ".repeat(500)
        val q = JobQueue(f)
        q.append(long, 1L, "j1")
        q.finish("j1", 2L, long, "جواب ".repeat(400), JobQueue.DONE)
        val back = JobQueue(f)
        assertEquals(1, back.all().size)
        assertEquals(long, back.all()[0].raw)
        assertEquals("جواب ".repeat(400), back.all()[0].answer)
    }

    @Test
    fun tabsAndNewlinesInTheTextDoNotBreakTheLine() {
        val f = temp()
        val raw = "سطر أول\nسطر\tتاني \\ شرطة"
        val q = JobQueue(f)
        q.append(raw, 1L, "j1")
        q.finish("j1", 2L, raw, "جواب\nفيه سطرين", JobQueue.DONE)
        val back = JobQueue(f).all()[0]
        assertEquals(raw, back.raw)
        assertEquals("جواب\nفيه سطرين", back.answer)
        assertEquals(1, JobQueue(f).all().size)
    }

    @Test
    fun twoJobsKeepTheirOrderAndIds() {
        val f = temp()
        val q = JobQueue(f)
        q.append("أول", 1L, "j1")
        q.append("تاني", 2L, "j2")
        val p = JobQueue(f).pending()
        assertEquals(listOf("j1", "j2"), p.map { it.id })
        assertEquals(listOf("أول", "تاني"), p.map { it.raw })
    }
}

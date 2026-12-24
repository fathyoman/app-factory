package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * نوفا بتتعلم من شغلها (٢٤ ديسمبر).
 *
 * اللي بيتقاس: التكرار الحقيقي (كود ثابت مش نص حر)، عتبة ٣، نافذة أسبوع،
 * إن الدرس مايتقالش مرتين، الحدود، البقاء بعد الريستارت، ورفض الأسرار.
 * اللي مابيتقاسش: إن الدرس بيحسّن الرد — ده سلوك على جهاز.
 */
class FailureLedgerTest {

    private fun dir(): File = File(System.getProperty("java.io.tmpdir"), "nova-fail-" + System.nanoTime())
    private val t0 = 1_700_000_000_000L

    @Test fun oneFailureIsNotALesson() {
        val l = FailureLedger(dir()) { t0 }
        l.record("tool_fail", "الأداة رجعت فاضي", t0)
        l.record("tool_fail", "الأداة رجعت فاضي", t0 + 20 * 60_000L)
        assertTrue("درسين مش درس", l.lessons(t0 + 21 * 60_000L).isEmpty())
    }

    @Test fun threeRealFailuresMakeOneLesson() {
        val l = FailureLedger(dir()) { t0 }
        for (i in 0..2) l.record("tool_fail", "الأداة رجعت فاضي", t0 + i * 20 * 60_000L)
        val lessons = l.lessons(t0 + 60 * 60_000L)
        assertEquals(1, lessons.size)
        assertTrue("الدرس مش بيقول التكرار: ${lessons[0]}", lessons[0].contains("3"))
        assertTrue("الدرس مش بيقول الكود", lessons[0].contains("tool_fail"))
    }

    @Test fun theSameFailureWithinTenMinutesCountsOnce() {
        val l = FailureLedger(dir()) { t0 }
        l.record("x", "نفس الحاجة", t0)
        assertFalse("اتسجل مرتين", l.record("x", "نفس الحاجة", t0 + 60_000L))
        assertEquals(1, l.all().first().count)
    }

    @Test fun oldFailuresFallOutOfTheWindow() {
        val l = FailureLedger(dir()) { t0 }
        for (i in 0..4) l.record("old", "قديم", t0 + i * 20 * 60_000L)
        assertTrue("القديم لسه بيعدّ", l.lessons(t0 + FailureLedger.WEEK + 86_400_000L).isEmpty())
    }

    @Test fun aLessonIsSaidOnce() {
        val d = dir()
        val l = FailureLedger(d) { t0 }
        for (i in 0..2) l.record("y", "حاجة", t0 + i * 20 * 60_000L)
        assertEquals(1, l.lessons(t0 + 3_600_000L).size)
        l.markTaught("y")
        assertTrue("اتقال تاني", l.lessons(t0 + 3_600_000L).isEmpty())
        /* وبيفضل متعلم بعد الريستارت. */
        assertTrue(FailureLedger(d) { t0 }.lessons(t0 + 3_600_000L).isEmpty())
    }

    @Test fun secretsAreNeverRecorded() {
        val l = FailureLedger(dir()) { t0 }
        assertFalse(l.record("card", "4111111111111111", t0))
        assertFalse(l.record("pw", "كلمة السر بتاعت الحساب", t0))
        assertTrue(l.all().isEmpty())
    }

    @Test fun theLedgerIsBounded() {
        val d = dir()
        val l = FailureLedger(d) { t0 }
        for (i in 0 until FailureLedger.MAX + 50) l.record("c" + i, "d", t0 + i * 60_000L)
        assertTrue(l.all().size <= FailureLedger.MAX)
        assertTrue("أقدم واحد لسه موجود", l.all().none { it.code == "c0" })
    }

    @Test fun theLessonTextIsBoundedAndSaysWhatHappened() {
        val l = FailureLedger(dir()) { t0 }
        val long = "ط".repeat(500)
        val hit = FailureLedger.Hit("code", 4, long, t0)
        val s = l.lessonFor(hit)
        assertTrue(s.length <= FailureLedger.MAX_LESSON)
        assertTrue(s.contains("4"))
    }
}

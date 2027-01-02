package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * نتيجة تنزيل الحزمة كانت بتتمسح بـ`render()`: النتيجة بتتكتب في الـTextView، وبعدها `render()`
 * بيحط سطر الأعداد في نفس المكان. التستات دي بتثبّت إن الاتنين بيتكتبوا مع بعض.
 */
class PackNoteTest {

    @Test
    fun noStatusMeansTheCountsAlone() {
        val counts = PackNote.counts(4, 2)
        assertEquals("المتاح: 4 · المتسطّب: 2", counts)
        assertEquals(counts, PackNote.text(counts, null))
        assertEquals(counts, PackNote.text(counts, "   "))
    }

    /** نتيجة التنزيل لازم تفضل معروضة، والأعداد تفضل تحتها. */
    @Test
    fun theDownloadResultSurvivesAndTheCountsStay() {
        val counts = PackNote.counts(4, 3)
        val out = PackNote.text(counts, "اتسطّبت «أوراد» · نسخة 2")
        assertTrue(out, out.startsWith("اتسطّبت «أوراد»"))
        assertTrue(out, out.endsWith(counts))
        assertTrue("سطرين، مش سطر واحد يمسح التاني", out.contains("\n"))
    }

    @Test
    fun anEmptyRegistrySaysNothingRatherThanZero() {
        assertEquals("", PackNote.counts(0, 0))
        assertEquals("بينزّل «أوراد»…", PackNote.text("", "بينزّل «أوراد»…"))
    }
}

package com.builder.htmlapp.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حلقة فك الترميز في NawahAsr (٢٤ ديسمبر).
 *
 * العيب المحتمل: مدة صفر لتوكن مش فاضي كانت بتخلّي t ثابت، وemitted بيتصفّر عند
 * MAX_SYMBOLS، فالحلقة تقدر تلف للأبد. ما حصلش في ٣٦ دقيقة صوت، فده احتمال مش حادثة.
 *
 * اللي بيتقاس: قاعدة التقدّم نفسها (advanceFrame) — نفس الدالة اللي الحلقة بتستخدمها.
 * اللي مابيتقاسش: النص اللي بيطلع من موديل حقيقي — ده محتاج onnx وصوت.
 */
class NawahAsrGuardTest {

    private val max = NawahAsr.MAX_SYMBOLS

    @Test fun aZeroDurationTokenCannotHoldTheFrameForever() {
        /* المدة صفر مسموحة توكن أو اتنين على نفس الإطار (ده سلوك TDT الطبيعي)،
           بس مش مسموحة تمنع التقدّم للأبد: بعد سقف التوكنات الإطار بيتقدّم إجباريًا. */
        val first = NawahAsr.advanceFrame(5, 0, 0, blank = false)
        assertEquals("أول توكن مدة صفر: نفس الإطار والعدّاد +1", Pair(5, 1), first)
        val atCeiling = NawahAsr.advanceFrame(5, 0, max - 1, blank = false)
        assertTrue("سقف التوكنات ماجبرش تقدّم", atCeiling.first > 5)
        assertEquals(0, atCeiling.second)
    }

    @Test fun theNormalCaseIsUnchanged() {
        /* مدة ٣ وتوكن: t + 3 والعدّاد + 1 — نفس الحساب القديم بالحرف. */
        assertEquals(Pair(8, 3), NawahAsr.advanceFrame(5, 3, 2, blank = false))
        /* إطار فاضي بمدة ٢: max(dur,1) والعدّاد صفر. */
        assertEquals(Pair(7, 0), NawahAsr.advanceFrame(5, 2, 4, blank = true))
        /* إطار فاضي بمدة صفر: خطوة واحدة. */
        assertEquals(Pair(6, 0), NawahAsr.advanceFrame(5, 0, 4, blank = true))
    }

    @Test fun theSymbolCeilingForcesProgressEvenAtZeroDuration() {
        val (t, e) = NawahAsr.advanceFrame(5, 0, max - 1, blank = false)
        assertTrue("سقف التوكنات ماجبرش تقدّم", t > 5)
        assertEquals(0, e)
    }

    @Test fun aLoopOfZeroDurationTokensTerminates() {
        var t = 0
        var e = 0
        var iter = 0
        val size = 200
        while (t < size && iter < 100_000) {
            val step = NawahAsr.advanceFrame(t, 0, e, blank = false)
            t = step.first; e = step.second
            iter++
        }
        assertTrue("الحلقة لفت ١٠٠ ألف مرة من غير ما تخلص", iter < 100_000)
        assertTrue("t وقف مكانه", t >= size)
    }

    @Test fun normalSpeechKeepsItsTextAndEndsEarly() {
        /* مدة ٢ لكل توكن، ٥ توكنات: ١٠ إطارات وخلاص — مفيش تقدّم زيادة. */
        var t = 0
        var e = 0
        var n = 0
        while (t < 100) {
            val step = NawahAsr.advanceFrame(t, 2, e, blank = false)
            t = step.first; e = step.second
            n++
            if (n >= 5) break
        }
        assertEquals(10, t)
        assertEquals(5, e)
    }
}

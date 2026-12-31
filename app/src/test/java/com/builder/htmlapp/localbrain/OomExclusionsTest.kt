package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ٣١ ديسمبر: استبعاد الذاكرة بيفضل طول الجلسة، وإعادة المحاولة محتاجة **تحسّن مقاس في الرام**
 * وسقف كلي للمحاولات — مش مجرد إن الوقت عدّى. اللي بيتقاس هنا هو السلوك: مفيش حلقة تحميل.
 */
class OomExclusionsTest {

    /* رام كفاية: ٣ جيجا فاضية والمطلوب ١ جيجا. */
    private val enoughRam = 3_000_000_000L
    private val need = 1_000_000_000L

    @Test fun everyFailedTierStaysExcludedForTheSession() {
        val oom = OomExclusions()
        oom.add("large")
        oom.add("medium")
        assertEquals(setOf("large", "medium"), oom.snapshot())
        assertTrue(oom.contains("large"))
        assertTrue(oom.contains("medium"))
        assertFalse(oom.contains("small"))
        assertEquals(2, oom.size())
    }

    @Test fun ownerChoiceClearsTheExclusions() {
        val oom = OomExclusions()
        oom.add("large")
        oom.add("medium")
        oom.clear()
        assertTrue("قرار المالك بيمسح الاستبعادات", oom.snapshot().isEmpty())
        assertFalse(oom.contains("large"))
        assertEquals("ويمسح عدّاد المحاولات", 0, oom.retriesUsed())
    }

    @Test fun retryNeedsTheCooldownAndEnoughFreeRam() {
        val oom = OomExclusions(retryAfterMs = 90_000L)
        oom.add("large")
        oom.add("medium")
        oom.noteRefused(1_000L)
        assertFalse("قبل المهلة مفيش محاولة", oom.retryDue(1_000L + 89_999L, enoughRam, need))
        assertFalse(
            "بعد المهلة والرام مش كفاية: مفيش محاولة",
            oom.retryDue(1_000L + 90_001L, need - 1L, need)
        )
        assertFalse("والاستبعادات زي ما هي", oom.snapshot().isEmpty())
        assertTrue("رام كفاية بعد المهلة: محاولة واحدة", oom.retryDue(1_000L + 90_001L, enoughRam, need))
        assertTrue("الاستبعادات اتمسحت للمحاولة", oom.snapshot().isEmpty())
        assertFalse("مفيش محاولة تانية على طول — مفيش حلقة", oom.retryDue(1_000L + 90_002L, enoughRam, need))
    }

    @Test fun unreadableRamIsNotAnImprovement() {
        val oom = OomExclusions(retryAfterMs = 1L)
        oom.add("large")
        oom.noteRefused(1_000L)
        assertFalse("رام مش مقروءة (-1) مش تحسّن", oom.retryDue(999_999L, -1L, need))
        assertFalse("ومطلوب مش معروف كمان مش تحسّن", oom.retryDue(999_999L, enoughRam, 0L))
    }

    @Test fun theSessionCapHoldsEvenWhenEveryRetryFailsAgain() {
        /* الحالة اللي بيان خاف منها: التير بيقع، المهلة بتخلص، محاولة، يقع تاني... السقف بيوقفها. */
        val oom = OomExclusions(retryAfterMs = 1L, maxRetries = 3)
        var now = 1_000L
        var attempts = 0
        for (round in 0 until 20) {
            oom.add("large")
            oom.noteRefused(now)
            now += 10_000L
            if (oom.retryDue(now, enoughRam, need)) attempts++
        }
        assertEquals("٣ محاولات بالظبط في الجلسة، مش ٢٠", 3, attempts)
        assertEquals(3, oom.retriesUsed())
        assertTrue("والتير لسه مستبعد بعد السقف", oom.contains("large"))
    }

    @Test fun addDoesNotResetTheCap() {
        val oom = OomExclusions(retryAfterMs = 1L, maxRetries = 2)
        oom.add("large"); oom.noteRefused(1_000L)
        assertTrue(oom.retryDue(10_000L, enoughRam, need))
        oom.add("large"); oom.noteRefused(20_000L)
        assertTrue(oom.retryDue(30_000L, enoughRam, need))
        oom.add("large"); oom.noteRefused(40_000L)
        assertFalse("السقف اتمسح مع add؟ لأ", oom.retryDue(50_000L, enoughRam, need))
        assertEquals(2, oom.retriesUsed())
        oom.clear()
        assertEquals("قرار المالك بس هو اللي بيصفّر السقف", 0, oom.retriesUsed())
    }

    @Test fun nothingExcludedMeansNoRetry() {
        val oom = OomExclusions(retryAfterMs = 1L)
        oom.noteRefused(1_000L)
        assertFalse(oom.retryDue(999_999L, enoughRam, need))
    }
}

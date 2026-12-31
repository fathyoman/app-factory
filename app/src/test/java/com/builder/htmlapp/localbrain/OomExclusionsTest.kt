package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ٣١ ديسمبر: استبعاد الذاكرة بيفضل طول الجلسة، والمحاولة المحدودة بعد مهلة — مش حلقة تحميل. */
class OomExclusionsTest {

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
    }

    @Test fun retryHappensOnceAfterTheCooldownNotBefore() {
        val oom = OomExclusions(retryAfterMs = 90_000L)
        oom.add("large")
        oom.add("medium")
        oom.noteRefused(1_000L)
        assertFalse("قبل المهلة مفيش محاولة", oom.retryDue(1_000L + 89_999L))
        assertTrue("بعد المهلة محاولة واحدة", oom.retryDue(1_000L + 90_001L))
        assertTrue("الاستبعادات اتمسحت للمحاولة", oom.snapshot().isEmpty())
        assertFalse("مفيش محاولة تانية على طول — مفيش حلقة", oom.retryDue(1_000L + 90_002L))
    }

    @Test fun aFreshFailureReArmsTheRetryAfterTheNextCooldown() {
        val oom = OomExclusions(retryAfterMs = 90_000L)
        oom.add("large")
        oom.noteRefused(1_000L)
        assertTrue(oom.retryDue(200_000L))
        oom.add("large")
        oom.noteRefused(300_000L)
        assertFalse("لسه في المهلة", oom.retryDue(300_001L))
        assertTrue("مهلة جديدة = محاولة واحدة", oom.retryDue(400_000L))
    }

    @Test fun nothingExcludedMeansNoRetry() {
        val oom = OomExclusions(retryAfterMs = 1L)
        oom.noteRefused(1_000L)
        assertFalse(oom.retryDue(999_999L))
    }
}

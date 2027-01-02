package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** «اتنفّذ قبل كده؟»: بيحفظ، بيعدّي إعادة التشغيل، وبيحفظ النتيجة مش الرقم بس. */
class RanIdsTest {

    @Test
    fun anUnseenIdHasNoOutcome() {
        assertNull(RanIds(RanIds.Memory()).outcomeOf(8))
    }

    @Test
    fun whatRanIsRememberedWithItsOutcome() {
        val store = RanIds.Memory()
        RanIds(store).mark(8, true)
        RanIds(store).mark(9, false)
        val again = RanIds(store)
        assertEquals(true, again.outcomeOf(8))
        assertEquals(false, again.outcomeOf(9))
        assertNull(again.outcomeOf(10))
    }

    @Test
    fun markingAgainKeepsOneRowAndTheLatestOutcome() {
        val store = RanIds.Memory()
        val ids = RanIds(store)
        ids.mark(8, true)
        ids.mark(8, false)
        assertEquals(1, store.load().size)
        assertEquals(false, ids.outcomeOf(8))
    }

    @Test
    fun theOldestIsDroppedWhenTheCapIsReached() {
        val store = RanIds.Memory()
        val ids = RanIds(store, cap = 3)
        for (i in 1L..5L) ids.mark(i, true)
        assertNull("الأقدم اتشال", ids.outcomeOf(1))
        assertEquals(true, ids.outcomeOf(5))
        assertEquals(3, store.load().size)
    }

    @Test
    fun aZeroIdIsNotStored() {
        val store = RanIds.Memory()
        RanIds(store).mark(0, true)
        assertEquals(0, store.load().size)
    }
}

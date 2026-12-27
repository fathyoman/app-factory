package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test

/**
 * «إيقاف» لازم يبقى إلغاء الطلب نفسه — مش وقف انتظار الصفحة بس.
 *
 * العيب (٢٧ ديسمبر): `abandonJob` كان بيوقف انتظار الصفحة والديكود بيكمّل، فالسؤال اللي بعده
 * بيلاقي المحرك مشغول ويرد `busy` بعد ١٥٠٠ مللي.
 */
class GenEpochTest {

    @Test fun aTicketIsWantedUntilSomeoneCancels() {
        val e = GenEpoch()
        val at = e.ticket()
        assertTrue(e.stillWanted(at))
        e.cancel()
        assertFalse("بعد الإلغاء الطلب مش مطلوب", e.stillWanted(at))
    }

    @Test fun aNewTicketAfterACancelIsWantedAgain() {
        val e = GenEpoch()
        val old = e.ticket()
        e.cancel()
        val fresh = e.ticket()
        assertTrue(e.stillWanted(fresh))
        assertFalse("التذكرة القديمة بقت ملغية", e.stillWanted(old))
    }

    @Test fun twoCancelsInARowStillLeaveTheOldTicketsDead() {
        val e = GenEpoch()
        val at = e.ticket()
        e.cancel(); e.cancel()
        assertFalse(e.stillWanted(at))
    }
}

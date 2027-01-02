package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * طلب واحد في المرة، والمهلة بتلغي فعلًا.
 *
 * العيوب اللي بيمنعها: سؤال تاني يصطف بصمت ورا توليد علّق؛ ومهلة بتقول «اتأخر» والمحرك بيكمّل
 * شغل مفيش حد عايزه، فالسؤال اللي بعده بيصطدم بنفس الحالة.
 */
class BrainAskTest {

    @Test
    fun busyAndTimeoutSayDifferentThings() {
        assertNotEquals(BrainAsk.busyText(), BrainAsk.timeoutText())
        assertTrue(BrainAsk.busyText().contains("وقّف"))
        assertTrue(BrainAsk.timeoutText().contains("وقفت"))
        assertNotEquals(BrainAsk.KIND_BUSY, BrainAsk.KIND_TIMEOUT)
    }
}

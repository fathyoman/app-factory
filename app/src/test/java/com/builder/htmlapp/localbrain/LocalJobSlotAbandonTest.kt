package com.builder.htmlapp.localbrain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * إثبات سلوك «قطع المهمة» على مستوى المكان الوحيد اللي بيتنفّذ فيه شغل نيتف.
 *
 * الحقيقة المقاسة: [NovaBrain.jobAbandon] بيفضّي **حساب** المهمة (النتيجة بتترمي، والجديد مابيترفضش
 * بسببها)، لكن **المكان** (native slot) بيفضل ماسك لحد ما الشغل اللي جوّه النيتف يرجع — لأن
 * التوليد اللي ابتدى في النيتف مابيتقطعش. علشان كده [LocalJobSlot.tryAcquireWithin] موجود:
 * استنى لحظة قصيرة بدل رفض فوري، وبعدها ارفض بسبب صريح.
 */
class LocalJobSlotAbandonTest {

    @Test fun abandonedJobThatFinishesFreesTheSlotForTheNextOne() {
        val slot = LocalJobSlot()
        val first = Any()
        assertTrue(slot.tryAcquire(first))
        /* العامل بيسيب المكان بعد لحظة (زي ما بيحصل لما التوليد يخلص). */
        Thread {
            Thread.sleep(120)
            slot.release(first)
        }.start()
        assertTrue("الطلب اللي بعده لازم يبدأ لما المهمة القديمة تخلص", slot.tryAcquireWithin(Any(), 1500L))
    }

    @Test fun whileNativeWorkStillRunsTheNextOneIsRefusedWithNoSlot() {
        val slot = LocalJobSlot()
        assertTrue(slot.tryAcquire(Any()))
        val t0 = System.currentTimeMillis()
        assertFalse("ممنوع نشغل نداءين نيتف في نفس الوقت", slot.tryAcquireWithin(Any(), 250L))
        val took = System.currentTimeMillis() - t0
        assertTrue("الاستناد لازم يكون محدود مش مفتوح (خد $took مللي)", took in 200..2000)
    }

    @Test fun aLateWorkerCannotFreeANewerClaim() {
        val slot = LocalJobSlot()
        val old = Any()
        val fresh = Any()
        assertTrue(slot.tryAcquire(old))
        slot.release(old)
        assertTrue(slot.tryAcquire(fresh))
        slot.release(old) // العامل القديم رجع متأخر
        assertTrue("العامل القديم مافضّاش مكان الجديد", slot.isOccupied())
    }
}

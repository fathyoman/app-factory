package com.builder.htmlapp.packs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** قفل واحد للحزمة، وقفل عام للتثبيت: التانية بتترفض فورًا ومابتستناش. */
class PackLocksTest {

    @Test fun oneInstallAtATime() {
        val a = PackLocks.acquire("a")
        assertNotNull(a)
        assertNull("حزمة تانية اشتغلت في نفس الوقت", PackLocks.acquire("b"))
        a?.close()
        val b = PackLocks.acquire("b")
        assertNotNull(b)
        b?.close()
        assertTrue(PackLocks.busy().isEmpty())
    }

    @Test fun theSamePackTwiceIsRefused() {
        val a = PackLocks.acquire("a")
        assertNull(PackLocks.acquire("a"))
        a?.close()
        assertFalse(PackLocks.isBusy("a"))
    }

    @Test fun closingTwiceDoesNotFreeSomebodyElsesLock() {
        val a = PackLocks.acquire("a")
        a?.close()
        val b = PackLocks.acquire("a")
        a?.close()
        assertTrue("قفل حد تاني اتفك بالغلط", PackLocks.isBusy("a"))
        b?.close()
    }
}

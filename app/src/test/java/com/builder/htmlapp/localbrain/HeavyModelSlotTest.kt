package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test

/**
 * The one-heavy-model-at-a-time rule (security item 8).
 *
 * Two on-device models in one process is what makes a phone run out of memory, so the slot decides
 * before anything is loaded and the refusal has to be readable. What this cannot show: the memory
 * saving itself, which needs a real phone.
 */
class HeavyModelSlotTest {
    @Test fun theFirstOwnerHoldsIt() {
        val slot = HeavyModelSlot()
        assertFalse(slot.isHeld())
        assertNull(slot.holderLabel())
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        assertTrue(slot.isHeld())
        assertEquals("دماغ نوفا", slot.holderLabel())
    }

    @Test fun aSecondOwnerIsRefusedAndTheMessageNamesTheFirst() {
        val slot = HeavyModelSlot()
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        assertFalse(slot.tryReserve("llama-jni", "موديل الأوامر المحلي"))
        assertEquals("the refused owner must not take over", "دماغ نوفا", slot.holderLabel())
        val msg = HeavyModelSlot.busyMessage(slot.holderLabel()!!)
        assertTrue("the message must name the loaded model: " + msg, msg.contains("دماغ نوفا"))
        assertTrue("the message must say two do not run together: " + msg, msg.contains("اتنين مع بعض"))
    }

    @Test fun theSameOwnerMayReserveAgain() {
        /* A manager calls load() on every message; re-reserving its own slot is not a conflict. */
        val slot = HeavyModelSlot()
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        assertEquals("دماغ نوفا", slot.holderLabel())
    }

    @Test fun onlyTheHolderCanReleaseIt() {
        val slot = HeavyModelSlot()
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        slot.release("llama-jni")
        assertTrue("a stranger must not free another owner's model", slot.isHeld())
        slot.release("brain#1")
        assertFalse(slot.isHeld())
        assertNull(slot.holderLabel())
    }

    @Test fun afterReleaseTheNextOwnerGetsIt() {
        val slot = HeavyModelSlot()
        assertTrue(slot.tryReserve("brain#1", "دماغ نوفا"))
        slot.release("brain#1")
        assertTrue(slot.tryReserve("llama-jni", "موديل الأوامر المحلي"))
        assertEquals("موديل الأوامر المحلي", slot.holderLabel())
    }

    @Test fun theProcessSlotIsOneInstance() {
        assertSame(HeavyModelSlot.process, HeavyModelSlot.process)
    }
}

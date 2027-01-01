package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** المسح بدوستين: دوسة واحدة مايمسحش، والدوسة القديمة مابتبقاش موافقة. */
class DeleteConfirmTest {

    @Test
    fun theFirstTapOnlyArms() {
        val c = DeleteConfirm(windowMs = 6000)
        c.arm("1.7b", 1000)
        assertTrue(c.armed("1.7b", 2000))
        assertEquals("1.7b", c.armedTier(2000))
    }

    @Test
    fun anotherTierIsNotArmed() {
        val c = DeleteConfirm()
        c.arm("1.7b", 1000)
        assertFalse(c.armed("4b", 2000))
    }

    @Test
    fun theWindowExpires() {
        val c = DeleteConfirm(windowMs = 6000)
        c.arm("1.7b", 1000)
        assertFalse(c.armed("1.7b", 9000))
        assertNull(c.armedTier(9000))
    }

    @Test
    fun clearingDisarms() {
        val c = DeleteConfirm()
        c.arm("1.7b", 1000)
        c.clear()
        assertFalse(c.armed("1.7b", 1500))
    }
}

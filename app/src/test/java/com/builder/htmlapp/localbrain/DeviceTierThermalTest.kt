package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Heat is a phone state, and a phone state that only gets written down is a bug.
 *
 * The values are PowerManager's: 0 NONE, 1 LIGHT, 2 MODERATE, 3 SEVERE, 4 CRITICAL, 5 EMERGENCY,
 * 6 SHUTDOWN. -1 is "could not be read", and it has to behave exactly like no reading at all - the
 * one thing it must never do is pass for cool.
 */
class DeviceTierThermalTest {

    private val gib = DeviceFacts.GIB

    /** POCO C85: 7.4 GB reported, eight cores, room on disk. */
    private fun phone(thermal: Int, totalGb: Double = 7.4, availGb: Double = 3.0, freeGb: Double = 13.0) = DeviceFacts(
        totalRamBytes = (totalGb * gib).toLong(),
        availRamBytes = (availGb * gib).toLong(),
        cores = 8,
        sdkInt = 35,
        abi = "arm64-v8a",
        totalStorageBytes = (256.0 * gib).toLong(),
        freeStorageBytes = (freeGb * gib).toLong(),
        lowRamDevice = false,
        model = "POCO C85",
        thermalStatus = thermal
    )

    @Test fun anUnreadThermalStatusIsNotCoolButChangesNothing() {
        val p = DeviceTier.plan(phone(-1))
        assertFalse("an unread thermal status is not a hot phone", p.closed)
        assertEquals("and it does not move the rung either", "t1", p.level.id)
        assertFalse("but it is not reported as a real reading", p.fingerprint.isEmpty())
    }

    @Test fun moderateHeatLeavesThePlanAlone() {
        val cool = DeviceTier.plan(phone(0))
        val moderate = DeviceTier.plan(phone(2))
        assertEquals("MODERATE is not a reason to drop a rung", cool.level.id, moderate.level.id)
        assertFalse(moderate.closed)
    }

    @Test fun severeHeatStepsOneRungDown() {
        val cool = DeviceTier.plan(phone(0))
        val hot = DeviceTier.plan(phone(3))
        assertEquals("cold phone runs its physical rung", "t1", cool.level.id)
        assertEquals("SEVERE takes one rung away", "t0", hot.level.id)
        assertTrue("and says why", hot.notes.any { it.contains("سخن") })
        assertFalse("SEVERE is slower, not stopped", hot.closed)
    }

    @Test fun severeHeatAlsoTakesTheThreadsWithIt() {
        val cool = DeviceTier.plan(phone(0))
        val hot = DeviceTier.plan(phone(3))
        assertTrue("a hot phone must open the model with fewer threads", hot.threads < cool.threads)
    }

    @Test fun criticalHeatClosesTheModel() {
        val p = DeviceTier.plan(phone(4))
        assertTrue("CRITICAL heat means no model runs", p.closed)
        assertEquals("and nothing above the smallest rung is planned", "t0", p.level.id)
        assertTrue("with the reason attached", p.notes.any { it.contains("سخن جدًا") })
    }

    @Test fun criticalHeatIsTheSameAnswerAsRunningOutOfMemory() {
        val hot = DeviceTier.plan(phone(4))
        val starved = DeviceTier.plan(phone(0), pressure = DeviceTier.Pressure.CRITICAL)
        assertTrue("both end in a closed model", hot.closed && starved.closed)
    }

    @Test fun severeHeatOnTheSmallestPhoneCannotGoLowerThanTheSmallestRung() {
        val small = phone(3, totalGb = 3.4, availGb = 1.2)
        val p = DeviceTier.plan(small)
        assertEquals("there is no rung below the smallest one", "t0", p.level.id)
        assertFalse("and the phone still answers", p.closed)
    }

    @Test fun theCeilingItselfIsHeatAware() {
        val facts = phone(3)
        assertEquals("the physical ceiling is unchanged", "t1", DeviceTier.ceiling(facts, respectHeat = false).id)
        assertEquals("the ceiling under heat is a rung lower", "t0", DeviceTier.ceiling(facts).id)
    }

    @Test fun theStatusLineCarriesTheHeatAndSaysWhetherItWasRead() {
        val read = phone(2).json()
        assertTrue("the value is in the status line", read.contains("\"thermal\":2"))
        assertTrue("and it is marked as a real reading", read.contains("\"thermalKnown\":true"))
        val unread = phone(-1).json()
        assertTrue("an unread value stays -1", unread.contains("\"thermal\":-1"))
        assertTrue("and is not claimed as read", unread.contains("\"thermalKnown\":false"))
    }
}

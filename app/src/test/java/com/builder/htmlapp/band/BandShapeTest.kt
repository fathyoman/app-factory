package com.builder.htmlapp.band

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live band's decisions, on a desktop JVM.
 *
 * What is proved here: the band falls back to the page when the status bar cannot show it, the line
 * carries the step and the count, and the band is ongoing only while the task runs. What is not
 * proved here: that a notification actually appears on a phone - that needs the phone.
 */
class BandShapeTest {

    @Test
    fun aPhoneThatWillNotShowNotificationsGetsTheBandInThePage() {
        assertEquals(BandShape.IN_APP, BandShape.choose(34, true, false))
        assertEquals(BandShape.IN_APP, BandShape.choose(34, false, true))
        assertEquals(BandShape.IN_APP, BandShape.choose(33, false, true))
    }

    @Test
    fun anOlderPhoneDoesNotNeedThePermissionItWasNeverAskedFor() {
        assertEquals(BandShape.NOTIFICATION, BandShape.choose(30, false, true))
        assertEquals(BandShape.NOTIFICATION, BandShape.choose(32, false, true))
    }

    @Test
    fun aGrantedPhoneGetsTheStatusBar() {
        assertEquals(BandShape.NOTIFICATION, BandShape.choose(34, true, true))
    }

    @Test
    fun theLineSaysTheStepAndTheCount() {
        assertEquals("2/5 · بقرا الإيصال", BandShape.line(2, 5, "بقرا الإيصال"))
        assertEquals("بقرا الإيصال", BandShape.line(2, 0, "بقرا الإيصال"))
        assertEquals("5/5 · خلصت", BandShape.line(9, 5, "خلصت"))
    }

    @Test
    fun theBarIsTheShareOfStepsDone() {
        assertEquals(40, BandShape.percent(2, 5))
        assertEquals(0, BandShape.percent(0, 0))
        assertEquals(100, BandShape.percent(5, 5))
    }

    @Test
    fun theBandIsOngoingWhileTheTaskRunsAndNotAfter() {
        assertTrue(BandShape.ongoing(true))
        assertFalse(BandShape.ongoing(false))
    }
}

package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أرقام الإشعارات: رقم لكل إشعار (مايغطيش على اللي قبله)، ورقم لكل مكان
 * (تنبيه مكاني مايلغيش تنبيه مكان تاني).
 */
class NovaIdsTest {

    @Test
    fun everyNotificationGetsItsOwnNumber() {
        val a = NovaIds.notification()
        val b = NovaIds.notification()
        val c = NovaIds.notification()
        assertNotEquals(a, b)
        assertNotEquals(b, c)
        assertTrue(a >= 100_000)
    }

    @Test
    fun twoDifferentPlacesGetTwoDifferentNumbers() {
        val home = NovaIds.place("البيت", 31.2001, 29.9187)
        val work = NovaIds.place("الشغل", 31.2150, 29.9550)
        assertNotEquals(home, work)
        assertTrue(home >= 200_000)
    }

    @Test
    fun theSamePlaceKeepsTheSameNumberSoItCanBeUpdated() {
        val a = NovaIds.place("البيت", 31.2001, 29.9187)
        val b = NovaIds.place("البيت", 31.2001, 29.9187)
        assertEquals(a, b)
    }

    @Test
    fun aTinyCoordinateDifferenceStillCountsAsAnotherPlace() {
        val a = NovaIds.place("البيت", 31.20010, 29.91870)
        val b = NovaIds.place("البيت", 31.20020, 29.91870)
        assertNotEquals(a, b)
    }
}

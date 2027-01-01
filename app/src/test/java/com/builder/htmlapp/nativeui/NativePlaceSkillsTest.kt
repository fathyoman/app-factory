package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** التنبيه المكاني: إحداثيات صريحة، إذن، وكارت قبل أي ظبط. */
class NativePlaceSkillsTest {

    private class Fake(var ok: Boolean = true, var perm: Boolean = true, var bg: Boolean = false) : NativePlaceSkills.Places {
        override fun backgroundPermitted() = bg
        val armed = ArrayList<Triple<String, Double, Double>>()
        var lastRadius = 0f
        override fun permitted() = perm
        override fun arm(label: String, lat: Double, lon: Double, radius: Float): Boolean {
            armed.add(Triple(label, lat, lon))
            lastRadius = radius
            return ok
        }
    }

    private val now = 7_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(p: Fake, args: Map<String, String>): Pair<Boolean, String> =
        NativePlaceSkills.build(true, p) { now }.single().execute(args)

    private val home = mapOf("place" to "البيت", "lat" to "31.2001", "lon" to "29.9187")

    @Test
    fun theToolIsOffWithoutLocation() {
        assertEquals(0, NativePlaceSkills.build(true, null) { now }.size)
        assertEquals(0, NativePlaceSkills.build(false, Fake()) { now }.size)
        assertEquals(listOf("add_place_alert"), NativePlaceSkills.build(true, Fake()) { now }.map { it.id })
    }

    @Test
    fun anAlertNeedsExplicitCoordinates() {
        val p = Fake()
        assertTrue(!run(p, mapOf("place" to "البيت")).first)
        assertTrue(!run(p, mapOf("lat" to "31", "lon" to "29")).first)
        assertTrue(!run(p, mapOf("place" to "البيت", "lat" to "مش رقم", "lon" to "29")).first)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun coordinatesOutOfRangeAreRefused() {
        val p = Fake()
        assertTrue(!run(p, mapOf("place" to "x", "lat" to "120", "lon" to "29")).first)
        assertTrue(!run(p, mapOf("place" to "x", "lat" to "31", "lon" to "200")).first)
        assertTrue(p.armed.isEmpty())
    }

    @Test
    fun withoutLocationPermissionNothingIsArmed() {
        val p = Fake(perm = false)
        val (ok, text) = run(p, home)
        assertTrue(!ok)
        assertTrue(text.contains("إذن الموقع"))
        assertTrue(p.armed.isEmpty())
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun armingGoesThroughTheCardAndReportsTheSystemAnswer() {
        val p = Fake()
        val (ok, text) = run(p, home)
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(p.armed.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("النظام قبل التنبيه"))
        assertEquals(1, p.armed.size)
        assertEquals("البيت", p.armed.single().first)
        assertEquals(150f, p.lastRadius, 0.01f)
    }

    @Test
    fun aRefusedAlertIsNotReportedAsArmed() {
        val p = Fake(ok = false)
        run(p, home)
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("رفض"))
    }

    @Test
    fun theRadiusIsClampedToSomethingUsable() {
        val p = Fake()
        run(p, home + ("radius" to "5"))
        PendingActions.approve(PendingActions.pending(now).single().id, now)
        assertEquals(50f, p.lastRadius, 0.01f)

        val p2 = Fake()
        run(p2, home + ("radius" to "99999"))
        PendingActions.approve(PendingActions.pending(now).single().id, now)
        assertEquals(5_000f, p2.lastRadius, 0.01f)
    }

    /* ٩: من غير إذن «دائماً» التنبيه مايشتغلش والتطبيق مقفول — لازم تتقال، مش تتخبّى. */
    @Test
    fun aPlaceAlertSaysWhenItCannotFireWhileTheAppIsClosed() {
        val p = Fake(bg = false)
        run(p, home)
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("دائماً"))
        assertTrue(said.contains("مقفول"))
    }

    @Test
    fun withBackgroundLocationTheReplyHasNoCaveat() {
        val p = Fake(bg = true)
        run(p, home)
        val (_, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!said.contains("دائماً"))
    }
}

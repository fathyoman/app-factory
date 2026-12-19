package com.builder.htmlapp.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The fallback press lands in the middle of the thing TapGuard already approved, and nowhere else:
 * a box that is off the screen, inside out or too thin to aim at is refused instead of guessed.
 */
class FallbackTapTest {

    private fun point(l: Int, t: Int, r: Int, b: Int, w: Int = 1_080, h: Int = 2_400) =
        FallbackTap.point(l, t, r, b, w, h)

    @Test
    fun the_press_lands_in_the_middle_of_the_control() {
        val p = point(10, 20, 50, 30)
        assertArrayEquals(intArrayOf(324, 600), p)
    }

    @Test
    fun a_full_screen_control_lands_in_the_middle_of_the_screen() {
        assertArrayEquals(intArrayOf(540, 1_200), point(0, 0, 100, 100))
    }

    @Test
    fun a_control_inside_out_is_refused() {
        assertNull(point(60, 20, 40, 30))
        assertNull(point(10, 60, 50, 30))
    }

    @Test
    fun a_control_too_thin_to_aim_at_is_refused() {
        assertNull(point(10, 20, 10, 30))
        assertNull(point(10, 20, 50, 20))
    }

    @Test
    fun a_screen_that_is_not_measured_yet_is_refused() {
        assertNull(FallbackTap.point(10, 20, 50, 30, 0, 2_400))
        assertNull(FallbackTap.point(10, 20, 50, 30, 1_080, 0))
    }

    @Test
    fun a_box_outside_the_screen_is_clamped_to_the_edge_not_aimed_past_it() {
        val p = point(-20, -20, 20, 20)
        assertArrayEquals(intArrayOf(108, 240), p)
        val q = point(80, 80, 140, 140)
        assertArrayEquals(intArrayOf(972, 2_160), q)
        assertEquals(2, q!!.size)
    }
}

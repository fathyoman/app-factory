package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The four ways a press goes wrong, on a synthetic screen: the element is gone, there are two of it,
 * it is not shown, or something is lying on top of it. Plus the case that must still work.
 */
class TapGuardTest {

    private fun id(
        resId: String? = "com.shop:id/pay",
        text: String = "ادفع",
        cls: String = "android.widget.Button",
        l: Int = 40, t: Int = 70, r: Int = 60, b: Int = 76
    ) = TapIdentity("com.shop", resId, text, cls, l, t, r, b)

    private fun cand(
        resId: String? = "com.shop:id/pay",
        text: String = "ادفع",
        cls: String = "android.widget.Button",
        l: Int = 40, t: Int = 70, r: Int = 60, b: Int = 76,
        visible: Boolean = true,
        clickable: Boolean = true,
        pkg: String = "com.shop"
    ) = TapCand(pkg, resId, text, cls, l, t, r, b, visible, clickable)

    @Test
    fun the_same_button_in_the_same_place_is_pressed() {
        val screen = listOf(cand(l = 2, t = 2, r = 20, b = 8), cand())
        val choice = TapGuard.choose(id(), screen)
        assertEquals(TapChoice.Hit(1), choice)
    }

    @Test
    fun a_button_that_is_gone_is_refused_and_named() {
        val screen = listOf(cand(resId = "com.shop:id/cancel", text = "إلغاء", l = 2, t = 2, r = 20, b = 8))
        val choice = TapGuard.choose(id(), screen)
        assertTrue("got $choice", choice is TapChoice.Refused)
        assertEquals(TapGuard.DISAPPEARED, (choice as TapChoice.Refused).reason)
        assertTrue("the refusal must say what it looked for: " + choice.detail,
            choice.detail.contains("com.shop") && choice.detail.contains("android.widget.Button"))
    }

    @Test
    fun two_matching_buttons_are_refused_as_ambiguous() {
        val screen = listOf(cand(), cand(l = 41, t = 71, r = 61, b = 77))
        val choice = TapGuard.choose(id(), screen)
        assertTrue("got $choice", choice is TapChoice.Refused)
        val r = choice as TapChoice.Refused
        assertEquals(TapGuard.AMBIGUOUS, r.reason)
        assertTrue("the refusal must say how many: " + r.detail, r.detail.contains("2"))
    }

    @Test
    fun a_button_that_is_not_visible_is_refused() {
        val screen = listOf(cand(visible = false))
        val choice = TapGuard.choose(id(), screen)
        assertTrue("got $choice", choice is TapChoice.Refused)
        assertEquals(TapGuard.HIDDEN, (choice as TapChoice.Refused).reason)
    }

    @Test
    fun a_button_under_something_else_is_refused() {
        /* A sheet drawn after the button and covering it: the press would land on the sheet. */
        val sheet = cand(resId = "com.shop:id/sheet", text = "عرض", cls = "android.widget.FrameLayout",
            l = 0, t = 0, r = 100, b = 100)
        val choice = TapGuard.choose(id(), listOf(cand(), sheet))
        assertTrue("got $choice", choice is TapChoice.Refused)
        val r = choice as TapChoice.Refused
        assertEquals(TapGuard.OBSTRUCTED, r.reason)
        assertTrue("the refusal must name what covers it: " + r.detail,
            r.detail.contains("FrameLayout"))
    }

    @Test
    fun a_button_that_moved_a_few_percent_is_still_the_same_button() {
        val screen = listOf(cand(l = 43, t = 72, r = 63, b = 78))
        assertEquals(TapChoice.Hit(0), TapGuard.choose(id(), screen))
    }

    @Test
    fun a_button_that_moved_far_away_is_a_different_button() {
        val screen = listOf(cand(l = 40, t = 10, r = 60, b = 16))
        val choice = TapGuard.choose(id(), screen)
        assertTrue("got $choice", choice is TapChoice.Refused)
        assertEquals(TapGuard.DISAPPEARED, (choice as TapChoice.Refused).reason)
    }

    @Test
    fun a_different_app_is_never_pressed() {
        val screen = listOf(cand(pkg = "com.bank"))
        val choice = TapGuard.choose(id(), screen)
        assertEquals(TapGuard.DISAPPEARED, (choice as TapChoice.Refused).reason)
    }
}

package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Standing still is told apart from moving.
 *
 * The loop used to compare whole screen texts, which fails on any screen with a clock or a feed: every
 * read differs, so "the screen did not change" never fired. The shape signature ignores runs of digits
 * for exactly that reason, and the counter acts on it: a warning at two repeats and four idle steps, a
 * stop at three repeats.
 */
class StagnationTest {

    private fun sig(text: String) = ScreenSignature.ofText(text)

    @Test
    fun a_clock_that_ticks_is_the_same_screen() {
        val a = sig("foreground: com.app\n[0] Text \"9:41\"\n[1] Button \"التالي\"")
        val b = sig("foreground: com.app\n[0] Text \"9:42\"\n[1] Button \"التالي\"")
        assertTrue("a ticking clock is not a screen change", a.sameShapeAs(b))
        assertFalse("but the content is not identical either", a.identicalTo(b))
    }

    @Test
    fun a_dialog_on_top_is_a_different_screen() {
        val a = sig("foreground: com.app\n[0] Button \"التالي\"")
        val b = sig("foreground: com.app\n[0] Button \"التالي\"\n[1] Text \"متأكد؟\"")
        assertFalse("a dialog is a different screen", a.sameShapeAs(b))
    }

    @Test
    fun the_same_action_on_the_same_screen_warns_then_stops() {
        val st = Stagnation()
        val s = sig("foreground: com.app\n[0] Button \"التالي\"")
        assertEquals(Stagnation.Verdict.PROGRESS, st.step("tap[0]", s))
        assertEquals(Stagnation.Verdict.REPEAT_WARNING, st.step("tap[0]", s))
        assertEquals(Stagnation.Verdict.STOP, st.step("tap[0]", s))
    }

    @Test
    fun a_different_action_on_the_same_screen_does_not_count_as_a_repeat() {
        val st = Stagnation()
        val s = sig("foreground: com.app\n[0] Button \"التالي\"")
        assertEquals(Stagnation.Verdict.PROGRESS, st.step("tap[0]", s))
        assertEquals(Stagnation.Verdict.PROGRESS, st.step("scroll", s))
        assertEquals(Stagnation.Verdict.PROGRESS, st.step("tap[1]", s))
    }

    @Test
    fun four_steps_on_the_same_screen_warn_without_stopping() {
        val st = Stagnation()
        val s = sig("foreground: com.app\n[0] Text \"جاهز\"")
        val verdicts = (1..4).map { st.step("tap[" + it + "]", s) }
        assertEquals("nothing stops inside four idle steps", Stagnation.Verdict.PROGRESS, verdicts[2])
        assertEquals(Stagnation.Verdict.IDLE_WARNING, verdicts[3])
        assertTrue("and the note says the screen has not moved", st.note(verdicts[3], "tap[4]").contains("ما اتغيرتش"))
    }

    @Test
    fun a_screen_that_moves_resets_the_idle_count() {
        val st = Stagnation()
        st.step("tap[0]", sig("شاشة أولى"))
        st.step("tap[0]", sig("شاشة أولى"))
        st.step("tap[0]", sig("شاشة أولى"))
        assertEquals("progress on the fourth step, not an idle warning",
            Stagnation.Verdict.PROGRESS, st.step("tap[0]", sig("شاشة تانية")))
    }

    /**
     * The case the whole thing exists for: a screen whose text moves on its own (a clock, a counter, a
     * feed) is the same screen, so four steps on it is a warning - but it is not the same dead end, so
     * the action is not counted as a repeat and the loop is not stopped by it.
     */
    @Test
    fun a_screen_that_moves_on_its_own_warns_without_counting_as_a_repeat() {
        val st = Stagnation()
        var clock = 0
        val verdicts = (1..5).map { i ->
            clock++
            st.step("tap[0]", sig("foreground: com.app\n[0] Text \"$clock:0$clock\"\n[1] Button \"التالي\""))
        }
        assertTrue("no stop from a screen that keeps ticking: " + verdicts,
            verdicts.none { it == Stagnation.Verdict.STOP })
        assertEquals("the fourth step on the same screen warns", Stagnation.Verdict.IDLE_WARNING, verdicts[3])
        assertEquals("and the fifth keeps warning", Stagnation.Verdict.IDLE_WARNING, verdicts[4])
    }

    /**
     * The loop must put that warning in front of the model, and it must not stop a loop that is only
     * standing on one screen: stopping is [ReflectionStep]'s job for a screen that does not move at all.
     */
    @Test
    fun the_loop_tells_the_model_the_screen_has_not_moved() {
        var calls = 0
        var clock = 0
        val ui = object : AgentLoop.UiController {
            /* The text changes every read and the shape never does: a clock on a frozen screen. */
            override fun screenText() = "foreground: com.app\n[0] Text \"" + (++clock) + "\"\n[1] Button \"التالي\""
            override fun tap(index: Int) = true
            override fun type(text: String) = false
            override fun scroll() = false
            override fun back() = false
            override fun home() = false
            override fun openApp(name: String) = false
        }
        val prompts = ArrayList<String>()
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String {
                prompts.add(user)
                calls++
                return """{"action":"tap","index":0,"why":"دوس"}"""
            }
        }
        val r = AgentLoop(client, ui, maxSteps = 6, settleMs = 0).run("كمّل") { }
        assertTrue("the loop runs to its own limit: " + r, r.contains("وقفت بعد 6 خطوة"))
        assertTrue("the warning reaches the model: " + prompts.last(),
            prompts.last().contains("الشاشة ما اتغيرتش"))
    }

    /**
     * On a screen that does not move at all, [ReflectionStep] gives up first inside the loop (two
     * attempts), so the counter's own stop is what the unit tests above pin. What the loop adds is the
     * warning for the screen that keeps ticking, which is the case text comparison could never see.
     */
    @Test
    fun a_stop_verdict_carries_the_count_and_the_action() {
        val st = Stagnation()
        val s = sig("foreground: com.app\n[0] Button \"التالي\"")
        st.step("tap[0]", s); st.step("tap[0]", s)
        val verdict = st.step("tap[0]", s)
        assertEquals(Stagnation.Verdict.STOP, verdict)
        assertTrue("the note names the count: " + st.note(verdict, "tap[0]"),
            st.note(verdict, "tap[0]").contains(Stagnation.REPEAT_STOP.toString()))
    }
}

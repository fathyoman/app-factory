package com.builder.htmlapp.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A press is aimed at one read of the screen.
 *
 * The screen text numbers its elements, and those numbers only mean something against the read they
 * came from. Between the read the model was shown and the press, anything can read the screen again -
 * a settle check, a second look, another caller - and then the same number is a different control.
 * The press therefore carries the number of the read it was aimed at, and a press from an older read
 * is refused by name instead of landing somewhere else.
 */
class TapVersionTest {

    private open class N(
        override val text: String? = "زر",
        override val contentDescription: String? = null,
        override val hint: String? = null,
        override val isPassword: Boolean = false
    ) : DslNode {
        override val packageName = "com.example"
        override val className = "android.widget.Button"
        override val isVisible = true
        override val clickable = true
        override val editable = false
        override val scrollable = false
        override val checked = false
        override val enabled = true
        override val left = 0
        override val top = 0
        override val right = 100
        override val bottom = 50
        override val childCount = 0
        override fun child(index: Int): DslNode? = null
    }

    @Test
    fun a_press_aimed_at_the_screen_in_front_of_it_is_not_refused() {
        assertNull("the current read is the one the press belongs to", TapGuard.refuseStale(4, 4))
    }

    @Test
    fun a_press_aimed_at_an_older_screen_is_refused_by_name() {
        val no = TapGuard.refuseStale(4, 5)
        assertTrue("a stale press is refused, not re-aimed: " + no, no is TapChoice.Refused)
        assertEquals(TapGuard.VERSION_MISMATCH, (no as TapChoice.Refused).reason)
        assertTrue("the reason names the read it was aimed at: " + no.detail,
            no.detail.contains("aimed at screen 4"))
        assertTrue("and the one the screen is at now: " + no.detail, no.detail.contains("is at 5"))
    }

    @Test
    fun the_rendered_screen_carries_the_number_of_the_read_it_came_from() {
        assertEquals("a caller that does not number its reads gets zero",
            0L, ScreenDsl.render(N(), 1080, 1920).version)
        val r = ScreenDsl.render(N(), 1080, 1920, version = 7)
        assertEquals("the read keeps its own number", 7L, r.version)
        assertEquals("and the screen itself is unchanged by the numbering", 1, r.nodes.size)
    }

    /**
     * The loop must hand the press the number of the read it put in front of the model, not whatever
     * the screen happens to be at when the press runs. The fake bumps its number on every read, the
     * way the service does, so a loop that read the number late would fail here.
     */
    @Test
    fun the_loop_hands_the_press_the_number_of_the_screen_it_showed() {
        var reads = 0L
        var shown = 0L
        val presses = ArrayList<Long>()
        var plainPresses = 0
        var n = 0
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String {
                n++
                return if (n == 1) """{"action":"tap","index":1,"why":"افتح"}"""
                else """{"action":"done","why":"خلصت"}"""
            }
        }
        val ui = object : AgentLoop.UiController {
            override fun screenText(): String {
                reads++
                shown = reads
                return "الشاشة $reads"
            }
            override fun screenVersion(): Long = shown
            override fun tap(index: Int): Boolean {
                plainPresses++
                return true
            }
            override fun tap(index: Int, version: Long): Boolean {
                presses.add(version)
                return true
            }
            override fun type(text: String): Boolean = false
            override fun scroll() = false
            override fun back() = false
            override fun home() = false
            override fun openApp(name: String) = false
        }
        AgentLoop(client, ui, maxSteps = 3, settleMs = 0).run("افتح الإعدادات") { }
        assertEquals("one press, aimed at the read the model was shown", listOf(1L), presses)
        assertEquals("the unversioned press is not used by the loop", 0, plainPresses)
    }

    /**
     * The refusal has to happen before the service looks the control up, otherwise it would be a
     * check that runs after the decision it is supposed to prevent. Read from the source because the
     * service needs a device to run.
     */
    @Test
    fun the_service_checks_the_number_before_it_looks_the_control_up() {
        val src = File(System.getProperty("user.dir")).walk()
            .firstOrNull { it.name == "NovaAccessibilityService.java" }
        assertTrue("NovaAccessibilityService.java not found", src != null)
        val text = src!!.readText()
        val body = text.substringAfter("public synchronized boolean tap(int index, long version)")
            .substringBefore("private static TapIdentity identityOf")
        val at = body.indexOf("refuseStale")
        assertTrue("the press must check the read it was aimed at: " + body.take(200), at >= 0)
        val lookup = body.indexOf("indexedIds.get")
        assertTrue("and the control is looked up after that check", lookup > at)
        assertTrue("every read is numbered", text.contains("renderVersion++"))
        assertTrue("and the number is what the press carries", text.contains("ScreenDsl.MAX_TEXT, renderVersion"))
    }
}

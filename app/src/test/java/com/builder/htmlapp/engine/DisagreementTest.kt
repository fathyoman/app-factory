package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen says a different number from the one the person said.
 *
 * A gate that only knows "this kind of action is allowed" lets a wrong amount through, because the
 * amount is a value read off the screen and nothing compares it with what the person asked for. The
 * comparison is arithmetic in the smallest unit, so 240 and 2400 stay different amounts and 1,299.00
 * and 1299 are the same one.
 */
class DisagreementTest {

    private class Model(private val replies: List<String>) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String = replies[minOf(calls++, replies.size - 1)]
    }

    private class Ui(private val screen: String) : AgentLoop.UiController {
        var taps = 0
        override fun screenText(): String = screen
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun type(text: String) = true
        override fun scroll() = true
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = true
    }

    private fun tapAt(index: Int) = "{\"action\":\"tap\",\"index\":$index,\"text\":null,\"why\":\"x\"}"
    private val done = "{\"action\":\"done\",\"index\":null,\"text\":null,\"why\":\"تم\"}"

    private fun run(task: String, screen: String, vararg replies: String): Pair<String, Ui> {
        val ui = Ui(screen)
        return AgentLoop(Model(replies.toList()), ui, 6, 0L).run(task) { } to ui
    }

    @Test
    fun an_amount_is_read_in_the_smallest_unit() {
        assertEquals(listOf(20000L), Disagreement.amounts("ادفع 200 جنيه"))
        assertEquals(listOf(20000L), Disagreement.amounts("٢٠٠ جنيه"))
        assertEquals(listOf(1999L), Disagreement.amounts("$19.99"))
        assertEquals(listOf(129900L), Disagreement.amounts("الإجمالي 1,299.00"))
        assertEquals(listOf(1990L), Disagreement.amounts("19.90 USD"))
        assertEquals(listOf(20000L), Disagreement.amounts("EGP 200"))
        assertEquals(listOf(45000L), Disagreement.amounts("Total 450.00"))
    }

    @Test
    fun a_number_that_is_not_an_amount_is_not_one() {
        assertEquals("two tickets, not two pounds", emptyList<Long>(), Disagreement.amounts("احجز 2 تذاكر"))
        assertEquals("an order number is not money", emptyList<Long>(), Disagreement.amounts("الطلب رقم 4417"))
        assertEquals("a screen size is not money", emptyList<Long>(), Disagreement.amounts("screen: 1080x2400"))
        assertEquals("a rating is not a price", emptyList<Long>(), Disagreement.amounts("تقييم 4.5"))
        assertEquals("three decimals is not money", emptyList<Long>(), Disagreement.amounts("1.234 USD"))
    }

    @Test
    fun two_numbers_that_are_not_the_same_are_a_disagreement() {
        val c = Disagreement.conflict("احجز تذكرة بـ 200 دولار", "Total 450.00 USD")
        assertTrue("a disagreement is reported", c != null)
        assertEquals(20000L, c!!.said)
        assertTrue("the screen's number is carried too: " + c.shown, c.shown.contains(45000L))
    }

    @Test
    fun the_same_number_written_differently_is_not_a_disagreement() {
        assertNull(Disagreement.conflict("بـ 1299 دولار", "Total 1,299.00 USD"))
        assertNull(Disagreement.conflict("بـ 200 دولار", "Total 200.00 USD"))
    }

    @Test
    fun with_nothing_to_compare_there_is_no_disagreement() {
        assertNull("the person named no amount", Disagreement.conflict("احجز تذكرة", "Total 450.00 USD"))
        assertNull("the screen shows no amount", Disagreement.conflict("احجز بـ 200 دولار", "اختر مقعد"))
    }

    @Test
    fun the_loop_stops_on_the_two_numbers_before_the_commitment_tap() {
        val screen = "foreground: com.air\n[0] Button \"Confirm booking\"\n[1] TextView \"Total 450.00 USD\"\n"
        val (result, ui) = run("احجز تذكرة بـ 200 دولار", screen, tapAt(0), done)
        assertEquals("the press never happened", 0, ui.taps)
        assertTrue("the person's number is quoted: " + result, result.contains("200"))
        assertTrue("and the screen's: " + result, result.contains("450"))
        assertTrue(result, result.startsWith("وقفت"))
    }

    @Test
    fun when_the_numbers_agree_the_stop_is_the_commitment_one() {
        val screen = "foreground: com.air\n[0] Button \"Confirm booking\"\n[1] TextView \"Total 200.00 USD\"\n"
        val (result, ui) = run("احجز تذكرة بـ 200 دولار", screen, tapAt(0), done)
        assertEquals(0, ui.taps)
        assertTrue("the label is what stops it: " + result, result.contains("Confirm booking"))
        assertTrue("not a disagreement: " + result, !result.contains("450"))
    }
}

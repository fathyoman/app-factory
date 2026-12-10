package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A press on a control that commits something is not the loop's decision to make.
 *
 * The loop used to judge only the model's own words, so a tap was judged by nothing at all: whatever
 * the button under the number said, it was pressed. Now the label of the element being pressed is
 * read out of the same screen text the model was shown, and a label that commits stops the loop
 * before the press.
 *
 * The other half matters just as much: a row that merely shares the word ("Your Orders",
 * "Order status", "طلباتي") is navigation, and stopping on it would stop the agent on the way to the
 * thing it was asked to do.
 */
class TapCommitmentTest {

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
        val result = AgentLoop(Model(replies.toList()), ui, 6, 0L).run(task) { }
        return result to ui
    }

    private val shop = "foreground: com.shop\nscreen: 1080x2400\n[0] Button \"Place your order\"\n"

    @Test
    fun a_button_that_commits_is_not_pressed() {
        val (result, ui) = run("افتح السلة", shop, tapAt(0), done)
        assertEquals("the press never happened", 0, ui.taps)
        assertTrue(result, result.startsWith("وقفت قبل ضغط"))
        assertTrue("the stop names the label: " + result, result.contains("Place your order"))
    }

    @Test
    fun a_money_word_on_the_button_is_refused_outright() {
        val screen = "foreground: com.shop\n[0] Button \"Buy now\"\n"
        val (result, ui) = run("افتح السلة", screen, tapAt(0), done)
        assertEquals(RiskGate.MONEY_REFUSAL, result)
        assertEquals(0, ui.taps)
    }

    @Test
    fun a_delete_button_stops_before_the_press_and_says_which_word() {
        val screen = "foreground: com.gallery\n[0] Button \"احذف الصورة\"\n"
        val (result, ui) = run("افتح المعرض", screen, tapAt(0), done)
        assertEquals(0, ui.taps)
        assertTrue(result, result.contains("احذف"))
        assertTrue("the category is named: " + result, result.contains(Risk.DELETE.toString()))
    }

    @Test
    fun a_navigation_row_that_shares_the_word_is_pressed() {
        val screen = "foreground: com.shop\n[0] TextView \"Your Orders\"\n[1] Button \"رجوع\"\n"
        val (result, ui) = run("افتح طلباتي", screen, tapAt(0), done)
        assertEquals("navigation is not a commitment: " + result, 1, ui.taps)
    }

    @Test
    fun a_heading_that_starts_with_the_word_is_not_a_button() {
        val screen = "foreground: com.shop\n[0] TextView \"Order status\"\n"
        val (result, ui) = run("افتح الطلب", screen, tapAt(0), done)
        assertEquals("a heading is not a button: " + result, 1, ui.taps)
    }

    @Test
    fun a_control_with_no_text_is_not_judged() {
        val screen = "foreground: com.shop\n[0] ImageView\n"
        val (result, ui) = run("افتح السلة", screen, tapAt(0), done)
        assertEquals("nothing to read, nothing to claim: " + result, 1, ui.taps)
    }

    @Test
    fun the_number_pressed_is_the_number_read() {
        val screen = "foreground: com.shop\n[11] Button \"Place your order\"\n[1] Button \"رجوع\"\n"
        val (result, ui) = run("افتح السلة", screen, tapAt(1), done)
        assertEquals("element 1 is the back button, not the order button: " + result, 1, ui.taps)
        assertTrue(result, result.startsWith("خلصت"))
    }

    @Test
    fun a_commit_word_opens_or_closes_a_label_but_not_the_middle_of_a_sentence() {
        assertEquals("place your order", CommitmentGate.commitmentIn("Place your order")?.word)
        assertTrue(CommitmentGate.commitmentIn("Buy now") != null)
        assertTrue(CommitmentGate.commitmentIn("تأكيد الطلب") != null)
        assertTrue(CommitmentGate.commitmentIn("اضغط هنا للشراء") != null)
        assertTrue(CommitmentGate.commitmentIn("احذفها") != null)
        assertNull("a sentence is not a button", CommitmentGate.commitmentIn("اضغط على الزر لتأكيد العملية ثم انتظر قليلا جدا"))
        assertNull("a definite noun is a thing, not an instruction", CommitmentGate.commitmentIn("طرق الدفع"))
        assertNull("cart is navigation", CommitmentGate.commitmentIn("سلة الشراء"))
        assertNull("about is not transfer", CommitmentGate.commitmentIn("حول التطبيق"))
    }

    @Test
    fun the_words_a_permission_dialog_says_are_left_alone() {
        assertNull(CommitmentGate.commitmentIn("Allow"))
        assertNull(CommitmentGate.commitmentIn("Apply"))
        assertNull(CommitmentGate.commitmentIn("Sign in"))
        assertNull(CommitmentGate.commitmentIn("Cancel"))
        assertNull(CommitmentGate.commitmentIn("متابعة"))
        assertNull(CommitmentGate.commitmentIn("إلغاء"))
    }

    @Test
    fun the_label_comes_from_the_line_with_that_exact_number() {
        val screen = "foreground: com.shop\n[0] Button \"رجوع\"\n[12] Button \"Buy now\"\n"
        assertEquals("رجوع", ScreenLabels.labelOf(screen, 0))
        assertEquals("Buy now", ScreenLabels.labelOf(screen, 12))
        assertNull("1 must not answer for 12", ScreenLabels.labelOf("foreground: x\n[12] Button \"Buy now\"\n", 1))
        assertNull(ScreenLabels.labelOf(screen, 7))
        assertNull("a line with no text has no label", ScreenLabels.labelOf("foreground: x\n[3] ImageView\n", 3))
        assertEquals("a rendered centre does not confuse the label",
            "Place your order",
            ScreenLabels.labelOf("[3] Button \"Place your order\" (540,1200) قابل للضغط", 3))
    }
}

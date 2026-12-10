package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the model is shown of the work so far. The transcript used to grow with every step, so a task
 * that read the screen eight times sent eight screens.
 *
 * The assertions are written against the caps the renderer actually uses, so a passing run means the
 * sizes were measured, not assumed.
 */
class ToolLoopTranscriptTest {

    private val t = ToolLoop.Transcript

    private fun turn(tool: String, out: String) = ToolLoop.Transcript.Turn(tool, out)

    /** A screen whose text is [chars] long, with a line break every 30 characters. */
    private fun blob(chars: Int): String {
        val sb = StringBuilder(chars + 40)
        while (sb.length < chars) {
            sb.append("سطر ").append(sb.length).append(" على الشاشة\n")
        }
        return sb.toString()
    }

    @Test
    fun a_short_task_keeps_every_turn() {
        val turns = listOf(turn("screen", "الشاشة الرئيسية"), turn("tap", "تم"))
        val text = t.render("افتح الإعدادات", turns)
        assertTrue(text.startsWith("المهمة: افتح الإعدادات"))
        assertTrue(text.contains("الشاشة الرئيسية"))
        assertTrue(text.contains("tap"))
    }

    @Test
    fun the_newest_output_is_shown_up_to_the_turn_cap_and_no_further() {
        /* Longer than [ToolLoop.Transcript.TURN_CAP], so the cap is what the assertion meets. */
        val long = blob(t.TURN_CAP + 2000)
        val text = t.render("دوّر", listOf(turn("screen", long)))
        assertTrue("the newest output must be there up to the cap",
            text.endsWith(long.take(t.TURN_CAP) + "\n>>>\n"))
        assertFalse("nothing past the turn cap may appear", text.contains(long.take(t.TURN_CAP + 20)))
    }

    /**
     * The earlier cap is [ToolLoop.Transcript.EARLIER_CAP] = 400 characters: an earlier screen is
     * there for the gist, and the newest screen (the one being reasoned about) is the only one shown
     * past that. The two turns carry different text so the assertion can tell which one it read.
     */
    @Test
    fun an_earlier_output_is_clipped_to_the_earlier_cap() {
        val older = "قديم " + blob(3000)
        val newest = "جديد " + blob(3000)
        val text = t.render("دوّر", listOf(turn("screen", older), turn("screen", newest)))
        assertTrue("the earlier turn keeps its first " + t.EARLIER_CAP + " characters",
            text.contains(older.take(t.EARLIER_CAP)))
        assertFalse("the earlier turn must not keep more than the earlier cap",
            text.contains(older.take(t.EARLIER_CAP + 40)))
    }

    @Test
    fun turns_older_than_eight_become_one_line() {
        val turns = ArrayList<ToolLoop.Transcript.Turn>()
        for (i in 0 until 12) turns.add(turn("tool" + i, blob(3000)))
        val text = t.render("مهمة", turns)
        val at = text.indexOf("• tool0 → ")
        assertTrue("the oldest turn must be one line: " + text.take(400), at >= 0)
        val line = text.substring(at, text.indexOf('\n', at))
        assertTrue("the one line was " + line.length + " chars, over the clip",
            line.length <= t.CLIP + 20)
    }

    /**
     * The ceiling is [ToolLoop.Transcript.CAP] = 12,000 characters, and 80 turns are used because the
     * caps alone leave it under that: 71 one-line turns at ~135 characters, 8 turns at the earlier cap
     * and the newest at the turn cap come to roughly 13,000, so the oldest turns must actually go.
     */
    /**
     * The newest result is the one the next decision is made on, so a result of the size a tool
     * actually returns arrives whole. 4000 is what [WebFetchTool] hands back.
     */
    @Test
    fun the_newest_result_of_four_thousand_characters_arrives_whole() {
        val full = blob(4000)
        val text = t.render("اقرا الصفحة", listOf(turn("web_fetch", full)))
        assertTrue("the newest result must arrive whole, the transcript was " + text.length + " chars",
            text.contains(full))
        assertEquals("the whole result is there exactly once", 1,
            Regex(Regex.escape(full)).findAll(text).count())
    }

    /**
     * Raising the newest result to 4000 must not raise the ceiling: with many turns the oldest ones
     * go first, and the whole thing still fits [ToolLoop.Transcript.CAP] = 12,000 characters.
     */
    @Test
    fun a_full_newest_result_still_leaves_the_whole_transcript_under_the_ceiling() {
        val turns = ArrayList<ToolLoop.Transcript.Turn>()
        for (i in 0 until 60) turns.add(turn("tool" + i, blob(3000)))
        turns.add(turn("web_fetch", blob(4000)))
        val text = t.render("مهمة طويلة", turns)
        assertTrue("transcript was " + text.length + " chars, over " + t.CAP, text.length <= t.CAP)
        assertTrue("the newest result is still whole inside the ceiling", text.contains(blob(4000)))
        assertTrue("and it says how many turns went to make room", text.contains("اتقصّت"))
    }

    @Test
    fun the_whole_transcript_stays_under_the_ceiling_and_says_what_it_dropped() {
        val turns = ArrayList<ToolLoop.Transcript.Turn>()
        for (i in 0 until 80) turns.add(turn("tool" + i, blob(3000)))
        val text = t.render("مهمة طويلة", turns)
        assertTrue("transcript was " + text.length + " chars, over " + t.CAP, text.length <= t.CAP)
        assertTrue("it must say that turns were dropped", text.contains("اتقصّت"))
        assertTrue("the newest turn must survive the trim", text.contains("tool79"))
    }
}

package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The whole cycle, with a fake engine: the model asks for a tool, the tool runs, its result goes back
 * into the prompt, and the model answers. No device and no model are involved, so this proves the
 * wiring, not the model's behaviour.
 */
class QwenToolLoopTest {

    private class Clock(private val answer: String = "2026-12-30 21:00") : QwenSkill {
        var runs = 0
        override val id = "clock"
        override val description = "الوقت الحالي"
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            runs++
            return true to answer
        }
    }

    private val callClock = "<tool_call>\n<function=clock>\n<parameter=args>\n{}\n</parameter>\n" +
        "</function>\n</tool_call>"

    @Test
    fun toolRequestRunsTheToolAndTheResultGoesBackToTheModel() {
        val clock = Clock()
        val prompts = ArrayList<String>()
        val loop = QwenToolLoop(
            generate = { p ->
                prompts.add(p)
                if (prompts.size == 1) callClock else "الساعة ٩ بالليل."
            },
            skills = listOf(clock),
            log = {}
        )
        assertEquals("الساعة ٩ بالليل.", loop.run("كام الساعة؟"))
        assertEquals(1, clock.runs)
        assertEquals(2, prompts.size)
        /* The tool is offered as the JSON body inside <tools>; "<function=" only appears in the
           format example the template prints, not in the tool list. */
        assertTrue(prompts[0].contains("\"name\":\"clock\""))
        assertTrue(prompts[1].contains("<|im_start|>user\n<tool_response>\n2026-12-30 21:00\n</tool_response><|im_end|>"))
        assertTrue(prompts[1].contains("<|im_start|>user\nكام الساعة؟<|im_end|>"))
    }

    @Test
    fun aToolOutsideTheListIsNotRun() {
        var ran = false
        val loop = QwenToolLoop(
            generate = { p ->
                if (p.contains("<tool_response>")) "مفيش أداة زي دي." else
                    "<tool_call>\n<function=shell>\n</function>\n</tool_call>"
            },
            skills = listOf(object : QwenSkill {
                override val id = "clock"
                override val description = "الوقت"
                override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                    ran = true; return true to "x"
                }
            }),
            log = {}
        )
        assertEquals("مفيش أداة زي دي.", loop.run("نفّذ أمر"))
        assertTrue(!ran)
    }

    @Test
    fun aCallThatNeedsApprovalIsDeniedWithoutOne() {
        var ran = false
        val loop = QwenToolLoop(
            generate = { p ->
                if (p.contains("<tool_response>")) "مش هينفع." else
                    "<tool_call>\n<function=send>\n</function>\n</tool_call>"
            },
            skills = listOf(object : QwenSkill {
                override val id = "send"
                override val description = "يبعت رسالة"
                override fun needsApproval(args: Map<String, String>) = true
                override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                    ran = true; return true to "sent"
                }
            }),
            approve = { false },
            log = {}
        )
        assertEquals("مش هينفع.", loop.run("ابعت رسالة"))
        assertTrue(!ran)
    }

    @Test
    fun aPlainAnswerNeverRunsATool() {
        val clock = Clock()
        val loop = QwenToolLoop(generate = { "الساعة ٩." }, skills = listOf(clock), log = {})
        assertEquals("الساعة ٩.", loop.run("كام الساعة؟"))
        assertEquals(0, clock.runs)
    }

    @Test
    fun theLoopStopsInsteadOfSpinningWhenTheModelKeepsAsking() {
        val clock = Clock()
        val loop = QwenToolLoop(generate = { callClock }, skills = listOf(clock), log = {}, maxSteps = 2)
        assertTrue(loop.run("كام الساعة؟").startsWith("وقفت بعد"))
        assertEquals(2, clock.runs)
    }
}

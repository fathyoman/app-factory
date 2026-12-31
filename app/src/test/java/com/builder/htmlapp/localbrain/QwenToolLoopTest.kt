package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** A skill that only counts how many times it ran and says so in its result. */
    private class Named(private val name: String) : QwenSkill {
        var runs = 0
        override val id = name
        override val description = "أداة " + name
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            runs++
            return true to (name + " done")
        }
    }

    private fun call(name: String) =
        "<tool_call>\n<function=$name>\n<parameter=args>\n{}\n</parameter>\n</function>\n</tool_call>"

    private val callClock = call("clock")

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
            approve = { Approval.DENIED },
            log = {}
        )
        assertEquals("مش هينفع.", loop.run("ابعت رسالة"))
        assertTrue(!ran)
    }

    /* ٣١ ديسمبر: الأداة اللي مالهاش عاقبة مابتسألش حد. فتحي بيكره يدوس، ولو كل أداة سألت
       هيبقى بيدوس ٢٠ مرة في المحادثة — وده أسوأ من إن الأدوات مش شغالة. */
    @Test
    fun aSafeToolRunsWithoutAskingTheOwner() {
        val clock = Clock()
        var asked = 0
        var step = 0
        val loop = QwenToolLoop(
            /* أول نداء بيطلب الأداة، واللي بعده بيرد. الأدوات بتفضل معروضة كل خطوة، فلو الرد
               فضل يطلبها الحلقة هتلف لحد السقف — والتست بيقيس مرة واحدة. */
            generate = { p -> if (step++ == 0 && p.contains("<tools>")) callClock else "الساعة ٩." },
            skills = listOf(clock),
            approve = { asked++; Approval.DENIED },
            log = {}
        )
        assertEquals("الساعة ٩.", loop.run("كام الساعة؟"))
        assertEquals("مفيش سؤال للمالك على أداة مالهاش عاقبة", 0, asked)
        assertEquals(1, clock.runs)
    }

    @Test
    fun anApprovedToolRunsOnce() {
        val clock = Clock()
        var asked = 0
        var step = 0
        val loop = QwenToolLoop(
            generate = { p -> if (step++ == 0 && p.contains("<tools>")) callClock else "الساعة ٩." },
            skills = listOf(Approving(clock)),
            approve = { asked++; Approval.APPROVED },
            log = {}
        )
        assertEquals("الساعة ٩.", loop.run("كام الساعة؟"))
        assertEquals(1, asked)
        assertEquals("الأداة اتنفّذت مرة واحدة بس", 1, clock.runs)
    }

    /* ٣١ ديسمبر: الموافقة بقت بتنفّذ. فلو الموديل كرر نفس النداء، الرسالة كانت هتتبعت مرتين. */
    @Test
    fun theSameCallTwiceRunsOnce() {
        val clock = Clock()
        var asked = 0
        var step = 0
        val loop = QwenToolLoop(
            /* الرد بيطلب نفس الأداة مرتين ورا بعض، وبعدها بيجاوب. */
            generate = { p -> if (step++ < 2) callClock else "الساعة ٩." },
            skills = listOf(Approving(clock)),
            approve = { asked++; Approval.APPROVED },
            log = {},
            maxSteps = 6
        )
        assertEquals("الساعة ٩.", loop.run("كام الساعة؟"))
        assertEquals("نداء واحد اتنفّذ، والتاني اتقاله النتيجة الأولى", 1, clock.runs)
        assertEquals("سؤال واحد بس", 1, asked)
    }

    /* أداة قراءة بنفس الوسايط مرتين لازم تتنفّذ مرتين: الشاشة ممكن تكون اتغيّرت. */
    @Test
    fun aReadOnlyToolRunsEveryTimeItIsAsked() {
        val screen = Named("read_screen")
        var step = 0
        val loop = QwenToolLoop(
            generate = { p -> if (step++ < 2) call("read_screen") else "خلصت." },
            skills = listOf(screen), log = {}, maxSteps = 6)
        assertEquals("خلصت.", loop.run("اقرا الشاشة"))
        assertEquals("القراءة مش تكرار: كل نداء بيقرا من جديد", 2, screen.runs)
    }

    @Test
    fun aSendToolNeverRunsTwiceInOneRequest() {
        val send = Sender()
        var asked = 0
        var step = 0
        val loop = QwenToolLoop(
            generate = { p ->
                if (step++ == 0) sendCall("أ") else sendCall("ب")
            },
            skills = listOf(send),
            approve = { asked++; Approval.APPROVED },
            log = {},
            maxSteps = 6
        )
        loop.run("ابعت لسلمى")
        assertEquals("إرسال مرة واحدة بالكتير في الطلب، حتى لو الوسايط اتغيّرت", 1, send.runs)
    }

    /** أداة إرسال: بتعدّ كام مرة اتنفّذت. */
    private class Sender : QwenSkill {
        override val id = "send"
        override val description = "بيبعت رسالة"
        var runs = 0
        override fun needsApproval(args: Map<String, String>) = true
        override fun execute(args: Map<String, String>): Pair<Boolean, String> { runs++; return true to "اتبعتت" }
    }

    private fun sendCall(body: String) =
        "<tool_call>\n<function=send>\n<parameter=args>\n" +
            "{\"to\":\"سلمى\",\"text\":\"" + body + "\"}\n</parameter>\n</function>\n</tool_call>"

    /** أداة بتقول إنها محتاجة موافقة، وبتنفّذ اللي جواها. */
    private class Approving(private val inner: Clock) : QwenSkill {
        override val id = inner.id
        override val description = inner.description
        override fun needsApproval(args: Map<String, String>) = true
        override fun execute(args: Map<String, String>) = inner.execute(args)
    }

    /* ٣١ ديسمبر: «مفيش جواب» مش رفض. الحلقة بتقف وتقول للمالك يستنى إيه وفين يدوس، ومفيش تنفيذ
       وراه لو رد متأخر. */
    @Test
    fun noAnswerStopsTheLoopAndSaysWhereToAnswer() {
        val clock = Clock()
        val prompts = ArrayList<String>()
        val loop = QwenToolLoop(
            generate = { p -> prompts.add(p); callClock },
            skills = listOf(Approving(clock)),
            approve = { Approval.NO_ANSWER },
            log = {},
            maxSteps = 8
        )
        val out = loop.run("كام الساعة؟")
        assertTrue("الرسالة بتقول إننا مستنيين", out.startsWith("مستني موافقتك"))
        assertTrue("الرسالة بتسمّي الفعل", out.contains("clock"))
        assertTrue("الرسالة بتقول يدوس من الإشعار", out.contains("الإشعار"))
        assertEquals("الأداة ماتنفّذتش", 0, clock.runs)
        assertEquals("الحلقة وقفت عند أول طلب موافقة", 1, prompts.size)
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
        var step = 0
        /* كل نداء بوسايط مختلفة: اللي بيتقاس هنا السقف، مش منع التكرار (ده له تست لوحده). */
        val loop = QwenToolLoop(
            generate = { callClockWith(step++) }, skills = listOf(clock), log = {}, maxSteps = 2)
        assertTrue(loop.run("كام الساعة؟").startsWith("وقفت بعد"))
        assertEquals(2, clock.runs)
    }

    private fun callClockWith(n: Int) =
        "<tool_call>\n<function=clock>\n<parameter=args>\n" +
            "{\"n\":\"" + n + "\"}\n</parameter>\n</function>\n</tool_call>"

    /* ٣١ ديسمبر: «افتح واتساب وابعت لسلمى» بيرجع نداءين في خطوة واحدة. كان الأول بس بيتنفّذ
       والتاني بيتشال بلا ما الموديل يعرف، فالتطبيق يفتح واتساب ويسكت. */
    @Test
    fun twoCallsInOneStepBothRunInOrder() {
        val open = Named("open")
        val send = Named("send")
        val prompts = ArrayList<String>()
        val loop = QwenToolLoop(
            generate = { p ->
                prompts.add(p)
                if (prompts.size == 1) call("open") + "\n" + call("send") else "فتحت واتساب وبعتّ لسلمى."
            },
            skills = listOf(open, send),
            log = {}
        )
        assertEquals("فتحت واتساب وبعتّ لسلمى.", loop.run("افتح واتساب وابعت لسلمى"))
        assertEquals("النداء الأول اتنفّذ", 1, open.runs)
        assertEquals("النداء التاني اتنفّذ كمان", 1, send.runs)
        val back = prompts[1]
        assertTrue("نتيجة open رجعت للموديل", back.contains("open done"))
        assertTrue("نتيجة send رجعت للموديل", back.contains("send done"))
        assertTrue("open قبل send", back.indexOf("open done") < back.indexOf("send done"))
    }

    /* ٣١ ديسمبر: مهمة أطول من السقف كانت بتخلص بـ«وقفت بعد ٤ خطوات» والشغل نصه. المطلوب نداء
       ختامي **بلا أدوات** يقول اللي حصل. */
    @Test
    fun theClosingCallIsAskedWithNoToolsAndItsTextIsTheAnswer() {
        val clock = Clock()
        val prompts = ArrayList<String>()
        val loop = QwenToolLoop(
            generate = { p ->
                prompts.add(p)
                if (p.contains("<tools>")) callClock else "الساعة اتقرت، ولسه محتاج تبعت الرسالة."
            },
            skills = listOf(clock),
            log = {},
            maxSteps = 2
        )
        assertEquals("الساعة اتقرت، ولسه محتاج تبعت الرسالة.", loop.run("كام الساعة؟"))
        assertEquals("النداء الختامي مالوش <tools>", false, prompts.last().contains("<tools>"))
        /* سؤال + نداءين (السقف ٢) + النداء الختامي = ٤ */
        assertEquals(4, prompts.size)
    }

    /* ٣١ ديسمبر: إجابة جاهزة على آخر خطوة مسموحة كانت بتترمي، والمستخدم يشوف «وقفت بعد» بدالها. */
    @Test
    fun anAnswerOnTheLastAllowedStepIsNotDiscarded() {
        val clock = Clock()
        val prompts = ArrayList<String>()
        val loop = QwenToolLoop(
            generate = { p ->
                prompts.add(p)
                if (prompts.size == 1) callClock else "الساعة ٩."
            },
            skills = listOf(clock),
            log = {},
            maxSteps = 1
        )
        assertEquals("الساعة ٩.", loop.run("كام الساعة؟"))
        assertEquals(1, clock.runs)
    }

    @Test
    fun theStopSentenceCarriesTheRealStepCount() {
        /* السقف الحقيقي ٨ في NovaCommands، مش الافتراضي ٤: الرسالة لازم تقول الرقم اللي اشتغل. */
        val loop = QwenToolLoop(generate = { callClock }, skills = listOf(Clock()), log = {}, maxSteps = 8)
        assertEquals("وقفت بعد 8 خطوات من غير إجابة نهائية.", loop.run("كام الساعة؟"))
    }

    /* ٣١ ديسمبر: سبب فشل المحرك كان بيوصل للمستخدم خام بالإنجليزي جوه جملة عربية. */
    @Test
    fun anEngineReasonIsTranslatedAndNeverShownRaw() {
        val loop = QwenToolLoop(
            generate = { throw IllegalStateException("busy with another reply") },
            skills = emptyList(),
            log = {}
        )
        val out = loop.run("كام الساعة؟")
        assertTrue("لسه بيقول إن الموديل مردّش", out.startsWith("الموديل مردّش: "))
        assertFalse("مفيش إنجليزي خام", out.contains("busy"))
        assertFalse("مفيش اسم استثناء", out.contains("IllegalState"))
        assertFalse(
            "«room» مش «oom»: أي كلمة فيها الحروف دي مش معناها إن الذاكرة خلصت",
            QwenToolLoop.humanReason("room service failed").contains("ذاكرة")
        )
        assertEquals(
            "الترجمة نفسها",
            "فيه رد تاني شغال على الموديل دلوقتي. استنى الرد يخلص واسأل تاني.",
            QwenToolLoop.humanReason("engine: busy with another reply")
        )
    }
}

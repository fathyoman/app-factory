package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.PermissionGate

/**
 * What the owner said about a call that needs permission.
 *
 * Three outcomes, not two: a refused call is a decision, and a call nobody answered is **not** one.
 * Treating "nobody answered" as a refusal is how the app ends up telling the owner his request was
 * denied while the question is still on his screen (٣١ ديسمبر).
 */
enum class Approval { APPROVED, DENIED, NO_ANSWER }

/** A tool the loop may run. Same shape as the agent's `ToolSkill`, kept here so this file needs no Android. */
interface QwenSkill {
    val id: String
    val description: String
    /** True when the call needs the owner's approval before it runs. */
    fun needsApproval(args: Map<String, String>): Boolean = false
    fun execute(args: Map<String, String>): Pair<Boolean, String>
}

/**
 * The agent loop for a local Qwen model: the model asks for a tool, the tool runs, its result goes
 * back inside `<tool_response>`, and the model answers. That is the cycle the app's `ToolLoop` runs
 * for the JSON protocol, spoken in Qwen's own `<tool_call>` format instead.
 *
 * The prompt and the parsing are [QwenToolChat]'s; this class only decides what to do with a request:
 * an unknown tool is told back to the model instead of being run, an approval-needing call is denied
 * when [approve] says no, and the loop stops at [maxSteps] instead of spinning.
 */
class QwenToolLoop(
    private val generate: (String) -> String,
    skills: List<QwenSkill>,
    private val approve: (String) -> Approval = { Approval.DENIED },
    private val log: (String) -> Unit = {},
    private val maxSteps: Int = 4,
    private val system: String? = null
) {
    private val skillMap = skills.associateBy { it.id }
    private val chat = QwenToolChat(
        generate = generate,
        system = system,
        tools = skills.map { skill ->
            QwenTool(
                name = skill.id,
                description = skill.description,
                params = listOf(QwenToolParam("args", "object", "the tool arguments", required = false))
            )
        }
    )

    /** The whole cycle. Returns the model's final text, or a plain sentence saying why it stopped. */
    fun run(task: String): String {
        var step = chat.ask(task)
        var n = 0
        /* ذاكرة الطلب الواحد، للأدوات اللي بتغيّر حاجة بره بس (إرسال/حذف/تغيير جهاز): مرة واحدة
           بالكتير في الطلب — لو الموديل عايز تاني، صاحب الجهاز هو اللي يطلب تاني. من غير ده،
           الموافقة بقت بتنفّذ، والنداء المكرر بيبعت الرسالة مرتين. أداة قراءة بتتنفّذ كل مرة:
           نفس النداء على شاشة اتغيّرت لازم يرجّع الشاشة الجديدة. */
        val ran = HashMap<String, String>()
        val answered = HashMap<String, Approval>()
        val sideRan = HashSet<String>()
        while (true) {
            when (val out = step) {
                is QwenStep.Answer -> return out.text
                is QwenStep.Failed -> {
                    log("step $n: " + out.reason)
                    return "الموديل مردّش: " + humanReason(out.reason)
                }
                is QwenStep.ToolCalls -> {
                    /* السقف: الرد اللي جه في آخر خطوة مسموحة بيتقرا قبل أي حاجة، فإجابة جاهزة
                       كانت بتترمي والناس بتشوف «وقفت بعد N خطوات» بدالها (٣١ ديسمبر). */
                    if (n >= maxSteps) return close(n)
                    n++
                    /* كل نداء في الخطوة بيتنفّذ بالترتيب، مش الأول بس: «افتح واتساب وابعت لسلمى»
                       بيرجع نداءين في خطوة واحدة، وكان التاني بيتشال بلا ما الموديل يعرف —
                       فالتطبيق بيفتح واتساب ويسكت، وفتحي مستني الاتنين (٣١ ديسمبر). */
                    for (call in out.calls) {
                        val stopped = runOne(call, n, ran, answered, sideRan)
                        if (stopped != null) return stopped
                    }
                    step = chat.next()
                }
            }
        }
    }

    /**
     * One tool call. Returns the sentence to stop the loop with, or null to carry on.
     *
     * Unknown, denied and crashed calls end as a result the model can read, not as silence. A call
     * waiting for the owner's answer **stops the loop**: the request stays unanswered on his screen,
     * and a late tap must not run a tool inside a conversation that has moved on (٣١ ديسمبر).
     */
    private fun runOne(
        call: QwenToolCall,
        step: Int,
        ran: MutableMap<String, String>,
        answered: MutableMap<String, Approval>,
        sideRan: MutableSet<String>
    ): String? {
        val args = argsOf(call.arg("args") ?: call.arguments.values.firstOrNull())
        val shown = args.entries.joinToString(", ") { it.key + "=" + it.value }
        val skill = skillMap[call.name]
        if (skill == null) {
            log("step $step: unknown tool " + call.name)
            chat.toolResult(call.name, "أداة مش موجودة: " + call.name + ". اختار من الأدوات المتاحة.")
            return null
        }
        val side = skill.needsApproval(args)
        val key = call.name + "|" + PermissionGate.fingerprint(args)
        /* المنع للأدوات اللي بتغيّر حاجة بره بس. أداة قراءة بنفس الوسايط مرتين مش تكرار:
           `read_screen` بنفس الوسايط بعد ما الشاشة اتغيّرت لازم تقرا الشاشة الجديدة، مش ترجّع
           نتيجة قديمة من الذاكرة. */
        if (side) {
            ran[key]?.let { first ->
                log("step $step: repeat of " + call.name + " skipped")
                chat.toolResult(call.name, "الأداة دي اتنفّذت خلاص في الطلب ده بنفس الوسايط. النتيجة: " + first)
                return null
            }
            /* واللي بيغيّر حاجة بره مرة واحدة بس في الطلب، حتى لو الوسايط اتغيّرت. */
            if (sideRan.contains(skill.id)) {
                log("step $step: second side-effecting call to " + skill.id + " refused")
                chat.toolResult(call.name,
                    "الأداة «" + skill.id + "» اتنفّذت مرة واحدة خلاص في الطلب ده، ومش هتنفّذها تاني. " +
                        "لو صاحب الجهاز عايز ينفّذها تاني، يطلبها هو من جديد.")
                return null
            }
            /* الموافقة بتتسأل مرة واحدة لكل (أداة، وسايط) في الطلب، والباقي بياخد نفس الجواب. */
            val answer = answered[key] ?: approve(skill.id + " " + shown).also { answered[key] = it }
            when (answer) {
                Approval.DENIED -> {
                    log("step $step: denied " + skill.id)
                    chat.toolResult(call.name, "الأداة " + skill.id + " محتاجة موافقة، والموافقة اترفضت.")
                    return null
                }
                Approval.NO_ANSWER -> {
                    log("step $step: waiting for the owner on " + skill.id)
                    return waitingFor(skill.id)
                }
                Approval.APPROVED -> Unit
            }
        }
        val (ok, text) = try {
            skill.execute(args)
        } catch (t: Throwable) {
            false to ("الأداة وقعت: " + (t.message ?: t.javaClass.simpleName))
        }
        log("step $step: " + skill.id + " ok=" + ok)
        if (side) {
            sideRan.add(skill.id)
            ran[key] = text
        }
        chat.toolResult(call.name, text)
        return null
    }

    /**
     * What the owner reads while his answer is still missing: the action by name, where to answer,
     * and that a late tap needs the request again — no tool runs behind his back.
     */
    private fun waitingFor(id: String): String =
        "مستني موافقتك على «" + id + "» — دوس من الإشعار. لو ردت بعد كده، اكتب الطلب تاني وأنا أنفّذه." 

    /**
     * The last step. A task that needs more steps than the ceiling used to end on a sentence of
     * despair with the work half done and no summary; now the model is asked once more, with **no
     * tools offered**, for one line about what happened, so the owner reads where the task stands
     * instead of a bare count (٣١ ديسمبر).
     */
    private fun close(steps: Int): String {
        val prompt = QwenToolPrompt.build(system, chat.history() + QwenTurn.User(CLOSING), emptyList(), false)
        val reply = try {
            generate(prompt)
        } catch (t: Throwable) {
            log("closing: " + (t.message ?: t.javaClass.simpleName))
            ""
        }
        val text = when (val parsed = QwenToolCallParser.parse(reply)) {
            is QwenReply.Text -> parsed.text.trim()
            else -> ""
        }
        if (text.isNotEmpty()) return text
        return "وقفت بعد " + steps + " خطوات من غير إجابة نهائية."
    }

    /** `{"args":{"q":"..."}}` from the model, or the bare value it sent. */
    private fun argsOf(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { MiniJson.parseObject(raw) }.getOrNull() ?: return mapOf("q" to raw)
        return obj.mapValues { (_, v) -> MiniJson.text(v) }
    }

    companion object {
        /** The closing instruction. It goes to the model, never to the screen. */
        private const val CLOSING =
            "لخّص في سطر واحد اللي اتعمل لحد دلوقتي، ولو فيه خطوة ناقصة قولها. مفيش أدوات متاحة في الرد ده."

        /**
         * The reason an engine or parser failure turns into words the owner reads.
         *
         * The raw reason is the engine's own English (`busy with another reply`, an exception name, a
         * diagnostic with ids in it). It stays in the log; the screen gets one Arabic sentence with no
         * brackets and no numbers (٣١ ديسمبر).
         */
        fun humanReason(reason: String): String {
            val body = reason.trim().removePrefix("engine:").trim()
            val low = body.lowercase()
            return when {
                low.contains("busy") ->
                    "فيه رد تاني شغال على الموديل دلوقتي. استنى الرد يخلص واسأل تاني."
                low.contains("out of memory") || low.contains("outofmemory") ->
                    "ذاكرة الموبايل مش كفاية للموديل دلوقتي. اقفل تطبيقين وجرّب تاني."
                low.contains("malformed") ->
                    "الموديل طلب أداة بصيغة مش مفهومة. اكتب الطلب تاني بصيغة أوضح."
                low.contains("timeout") || low.contains("timed out") ->
                    "الرد أخد وقت أطول من المسموح. جرّب تاني."
                low.contains("cancel") -> "الطلب اتلغى قبل ما يخلص."
                low.contains("not available") || low.contains("not loaded") || low.contains("not ready") ->
                    "المحرك المحلي مش جاهز دلوقتي. جرّب تاني بعد لحظة."
                else -> "حصلت مشكلة والموديل مارجعش برد. جرّب تاني."
            }
        }
    }
}

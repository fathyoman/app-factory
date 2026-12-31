package com.builder.htmlapp.localbrain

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
    private val approve: (String) -> Boolean = { false },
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
                    for (call in out.calls) runOne(call, n)
                    step = chat.next()
                }
            }
        }
    }

    /** One tool call: unknown, unapproved or crashed ends as a result the model can read, not as silence. */
    private fun runOne(call: QwenToolCall, step: Int) {
        val args = argsOf(call.arg("args") ?: call.arguments.values.firstOrNull())
        val shown = args.entries.joinToString(", ") { it.key + "=" + it.value }
        val skill = skillMap[call.name]
        if (skill == null) {
            log("step $step: unknown tool " + call.name)
            chat.toolResult(call.name, "أداة مش موجودة: " + call.name + ". اختار من الأدوات المتاحة.")
            return
        }
        if (skill.needsApproval(args) && !approve(skill.id + " " + shown)) {
            log("step $step: denied " + skill.id)
            chat.toolResult(call.name, "الأداة " + skill.id + " محتاجة موافقة، والموافقة مش موجودة.")
            return
        }
        val (ok, text) = try {
            skill.execute(args)
        } catch (t: Throwable) {
            false to ("الأداة وقعت: " + (t.message ?: t.javaClass.simpleName))
        }
        log("step $step: " + skill.id + " ok=" + ok)
        chat.toolResult(call.name, text)
    }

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
                low.contains("out of memory") || low.contains("outofmemory") || low.contains("oom") ->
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

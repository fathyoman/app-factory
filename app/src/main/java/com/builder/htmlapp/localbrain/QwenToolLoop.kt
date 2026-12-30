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
    system: String? = null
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
        while (n < maxSteps) {
            n++
            when (val out = step) {
                is QwenStep.Answer -> return out.text
                is QwenStep.Failed -> {
                    log("step $n: " + out.reason)
                    return "الموديل مردّش: " + out.reason
                }
                is QwenStep.ToolCalls -> {
                    val call = out.calls.first()
                    val args = argsOf(call.arg("args") ?: call.arguments.values.firstOrNull())
                    val shown = args.entries.joinToString(", ") { it.key + "=" + it.value }
                    val skill = skillMap[call.name]
                    if (skill == null) {
                        log("step $n: unknown tool " + call.name)
                        chat.toolResult(call.name, "أداة مش موجودة: " + call.name + ". اختار من الأدوات المتاحة.")
                        step = chat.next()
                        continue
                    }
                    if (skill.needsApproval(args) && !approve(skill.id + " " + shown)) {
                        log("step $n: denied " + skill.id)
                        chat.toolResult(call.name, "الأداة " + skill.id + " محتاجة موافقة، والموافقة مش موجودة.")
                        step = chat.next()
                        continue
                    }
                    val (ok, text) = try {
                        skill.execute(args)
                    } catch (t: Throwable) {
                        false to ("الأداة وقعت: " + (t.message ?: t.javaClass.simpleName))
                    }
                    log("step $n: " + skill.id + " ok=" + ok)
                    chat.toolResult(call.name, text)
                    step = chat.next()
                }
            }
        }
        return "وقفت بعد " + maxSteps + " خطوات من غير إجابة نهائية."
    }

    /** `{"args":{"q":"..."}}` from the model, or the bare value it sent. */
    private fun argsOf(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { MiniJson.parseObject(raw) }.getOrNull() ?: return mapOf("q" to raw)
        return obj.mapValues { (_, v) -> MiniJson.text(v) }
    }
}

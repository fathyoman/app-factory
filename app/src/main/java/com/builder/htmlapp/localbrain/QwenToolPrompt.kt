package com.builder.htmlapp.localbrain

/**
 * Qwen3.5 tool-calling prompt, built by hand in Kotlin.
 *
 * Why by hand: the app's native path (`llama_jni.c` -> `nativeApplyChatTemplate`) calls
 * `llama_chat_apply_template`, which has no `tools` argument at all (llama.h) and is handed exactly
 * two messages (system + user). So the tool block can never reach the model through that call, and
 * llama.cpp's Jinja engine (`common/jinja`, minja) is not part of this build. Building the text here
 * needs no native change at all: the engine already accepts a ready prompt (`generate(prompt, ...)`).
 *
 * The text below mirrors the official Qwen3.5 chat template byte for byte
 * (https://huggingface.co/Qwen/Qwen3.5-2B/raw/main/chat_template.jinja, read 2026-12-30), with
 * `enable_thinking=false`:
 *
 *   <|im_start|>system
 *   # Tools ... <tools>{json per tool}</tools> ... <IMPORTANT>...</IMPORTANT>
 *
 *   {system}<|im_end|>
 *   <|im_start|>user
 *   {text}<|im_end|>
 *   <|im_start|>assistant
 *    thinking
 *
 *   </think>
 *
 * Every content string is trimmed, exactly as the template's `|trim` does.
 *
 * Note on the tool-call shape: Qwen3.5 does NOT use the Hermes JSON body that Qwen2.5 used. Its
 * official template asks for `<tool_call>` + `<function=NAME>` + `<parameter=NAME>` lines. The
 * parser accepts that shape first and still understands the old Hermes JSON body, so a Qwen2.5 or
 * Qwen3 GGUF keeps working with the same code.
 */
data class QwenToolParam(
    val name: String,
    val type: String = "string",
    val description: String = "",
    val required: Boolean = true
)

data class QwenTool(
    val name: String,
    val description: String,
    val params: List<QwenToolParam> = emptyList()
) {
    /** The `tool | tojson` body the template puts inside `<tools>`. */
    fun toJson(): String = buildString {
        append("{\"type\":\"function\",\"function\":{\"name\":").append(quote(name))
        append(",\"description\":").append(quote(description))
        append(",\"parameters\":{\"type\":\"object\",\"properties\":{")
        append(params.joinToString(",") { p ->
            quote(p.name) + ":{\"type\":" + quote(p.type) + ",\"description\":" + quote(p.description) + "}"
        })
        append("},\"required\":[")
        append(params.filter { it.required }.joinToString(",") { quote(it.name) })
        append("]}}}")
    }

    companion object {
        fun quote(s: String): String = buildString {
            append('"')
            for (c in s) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
            append('"')
        }
    }
}

/** One turn of the conversation, in the roles the Qwen3.5 template knows. */
sealed class QwenTurn {
    data class User(val text: String) : QwenTurn()
    /** [calls] is what the model asked for on this turn; empty for a plain answer. */
    data class Assistant(val text: String, val calls: List<QwenToolCall> = emptyList()) : QwenTurn()
    /** A tool result. The template renders it as a user turn inside `<tool_response>`. */
    data class Tool(val name: String, val content: String) : QwenTurn()
}

object QwenToolPrompt {
    const val IM_START = "<|im_start|>"
    const val IM_END = "<|im_end|>"

    /** From the official template, `{%- if tools ... %}` branch. */
    const val TOOLS_HEAD = "# Tools\n\nYou have access to the following functions:\n\n<tools>"

    /** From the same branch: closing `<tools>`, the format example and the reminders. */
    const val TOOLS_TAIL = "\n</tools>" +
        "\n\nIf you choose to call a function ONLY reply in the following format with NO suffix:\n\n" +
        "<tool_call>\n<function=example_function_name>\n<parameter=example_parameter_1>\nvalue_1\n" +
        "</parameter>\n<parameter=example_parameter_2>\nThis is the value for the second parameter\n" +
        "that can span\nmultiple lines\n</parameter>\n</function>\n</tool_call>\n\n<IMPORTANT>\n" +
        "Reminder:\n- Function calls MUST follow the specified format: an inner <function=...></function> " +
        "block must be nested within <tool_call></tool_call> XML tags\n- Required parameters MUST be " +
        "specified\n- You may provide optional reasoning for your function call in natural language " +
        "BEFORE the function call, but NOT after\n- If there is no function call available, answer the " +
        "question like normal with your current knowledge and do not tell the user about function calls\n" +
        "</IMPORTANT>"

    /**
     * The whole prompt: system (+ tools), the turns so far, then the assistant generation prompt.
     * [thinking] false is the app's setting; it closes the think block before the model speaks.
     */
    fun build(
        system: String?,
        turns: List<QwenTurn>,
        tools: List<QwenTool> = emptyList(),
        thinking: Boolean = false
    ): String = buildString {
        val sys = system.orEmpty().trim()
        if (tools.isNotEmpty()) {
            append(IM_START).append("system\n")
            append(TOOLS_HEAD)
            for (t in tools) append('\n').append(t.toJson())
            append(TOOLS_TAIL)
            if (sys.isNotEmpty()) append("\n\n").append(sys)
            append(IM_END).append('\n')
        } else if (sys.isNotEmpty()) {
            append(IM_START).append("system\n").append(sys).append(IM_END).append('\n')
        }

        var i = 0
        while (i < turns.size) {
            when (val turn = turns[i]) {
                is QwenTurn.User ->
                    append(IM_START).append("user\n").append(turn.text.trim()).append(IM_END).append('\n')

                is QwenTurn.Assistant -> {
                    append(IM_START).append("assistant\n").append(turn.text.trim())
                    turn.calls.forEachIndexed { index, call ->
                        append(if (index == 0) {
                            if (turn.text.trim().isNotEmpty()) "\n\n<tool_call>\n" else "<tool_call>\n"
                        } else "\n<tool_call>\n")
                        append("<function=").append(call.name).append(">\n")
                        for ((k, v) in call.arguments) {
                            append("<parameter=").append(k).append(">\n").append(v).append("\n</parameter>\n")
                        }
                        append("</function>\n</tool_call>")
                    }
                    append(IM_END).append('\n')
                }

                is QwenTurn.Tool -> {
                    /* Consecutive tool results share one user turn, like the template's loop.previtem check. */
                    append(IM_START).append("user")
                    while (i < turns.size && turns[i] is QwenTurn.Tool) {
                        val r = turns[i] as QwenTurn.Tool
                        append("\n<tool_response>\n").append(r.content.trim()).append("\n</tool_response>")
                        i++
                    }
                    append(IM_END).append('\n')
                    continue
                }
            }
            i++
        }

        append(IM_START).append("assistant\n")
        append(if (thinking) " thinking\n" else " thinking\n\n</think>\n\n")
    }
}

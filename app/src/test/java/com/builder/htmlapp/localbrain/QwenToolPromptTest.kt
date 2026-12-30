package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The prompt text is checked against the official Qwen3.5 template's own wording, hard-coded here so
 * a change in the builder cannot quietly pass by comparing the builder to itself.
 * Source: https://huggingface.co/Qwen/Qwen3.5-2B/raw/main/chat_template.jinja (read 2026-12-30).
 */
class QwenToolPromptTest {

    private val openApp = QwenTool(
        "open_app", "افتح تطبيق", listOf(QwenToolParam("arg", "string", "اسم التطبيق"))
    )

    private val tail = "\n</tools>" +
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

    private val toolJson = "{\"type\":\"function\",\"function\":{\"name\":\"open_app\"," +
        "\"description\":\"افتح تطبيق\",\"parameters\":{\"type\":\"object\",\"properties\":{" +
        "\"arg\":{\"type\":\"string\",\"description\":\"اسم التطبيق\"}},\"required\":[\"arg\"]}}}"

    @Test
    fun promptWithToolsMatchesTheQwen35Template() {
        val got = QwenToolPrompt.build(
            "أنت نوفا", listOf(QwenTurn.User("افتح الحاسبة")), listOf(openApp)
        )
        val want = "<|im_start|>system\n" +
            "# Tools\n\nYou have access to the following functions:\n\n<tools>" +
            "\n" + toolJson + tail +
            "\n\nأنت نوفا<|im_end|>\n" +
            "<|im_start|>user\nافتح الحاسبة<|im_end|>\n" +
            "<|im_start|>assistant\n thinking\n\n</think>\n\n"
        assertEquals(want, got)
    }

    @Test
    fun promptWithoutToolsIsPlainSystemAndUser() {
        val got = QwenToolPrompt.build("أنت نوفا", listOf(QwenTurn.User("إيه الأخبار؟")))
        assertEquals(
            "<|im_start|>system\nأنت نوفا<|im_end|>\n" +
                "<|im_start|>user\nإيه الأخبار؟<|im_end|>\n" +
                "<|im_start|>assistant\n thinking\n\n</think>\n\n",
            got
        )
    }

    @Test
    fun historyCarriesTheAssistantToolCallAndTheToolResponse() {
        val call = QwenToolCall("open_app", mapOf("arg" to "calculator"))
        val got = QwenToolPrompt.build(
            "نوفا",
            listOf(
                QwenTurn.User("افتح الحاسبة"),
                QwenTurn.Assistant("", listOf(call)),
                QwenTurn.Tool("open_app", "opened")
            ),
            emptyList()
        )
        assertEquals(
            "<|im_start|>system\nنوفا<|im_end|>\n" +
                "<|im_start|>user\nافتح الحاسبة<|im_end|>\n" +
                "<|im_start|>assistant\n<tool_call>\n<function=open_app>\n<parameter=arg>\ncalculator\n" +
                "</parameter>\n</function>\n</tool_call><|im_end|>\n" +
                "<|im_start|>user\n<tool_response>\nopened\n</tool_response><|im_end|>\n" +
                "<|im_start|>assistant\n thinking\n\n</think>\n\n",
            got
        )
    }

    @Test
    fun aSaidSomethingBeforeTheCallKeepsTheBlankLineTheTemplateAdds() {
        val call = QwenToolCall("home", emptyMap())
        val got = QwenToolPrompt.build(null, listOf(QwenTurn.Assistant("تمام", listOf(call))))
        assertTrue(got.contains("<|im_start|>assistant\nتمام\n\n<tool_call>\n<function=home>\n</function>\n</tool_call><|im_end|>\n"))
    }

    @Test
    fun thinkingOnLeavesTheBlockOpen() {
        val got = QwenToolPrompt.build("نوفا", listOf(QwenTurn.User("سؤال")), emptyList(), thinking = true)
        assertTrue(got.endsWith("<|im_start|>assistant\n thinking\n"))
    }

    @Test
    fun toolJsonEscapesQuotesAndNewlines() {
        val t = QwenTool("x", "say \"hi\"\nnow", emptyList())
        assertEquals(
            "{\"type\":\"function\",\"function\":{\"name\":\"x\",\"description\":\"say \\\"hi\\\"\\nnow\"," +
                "\"parameters\":{\"type\":\"object\",\"properties\":{},\"required\":[]}}}",
            t.toJson()
        )
    }
}

package com.builder.htmlapp.localbrain

/** What one turn produced: an answer to show, or tool calls to hand to the executor. */
sealed class QwenStep {
    data class Answer(val text: String) : QwenStep()
    data class ToolCalls(val calls: List<QwenToolCall>, val textBefore: String) : QwenStep()
    data class Failed(val reason: String) : QwenStep()
}

/**
 * One local conversation that can call tools, without a Jinja template and without touching the JNI.
 *
 * [generate] is the engine's ready-prompt call (`generate(prompt, maxTokens)`), so the whole prompt
 * built here goes in as text. The reply is parsed by [QwenToolCallParser]; a tool request comes back
 * to the caller as [QwenStep.ToolCalls] for the existing executor ([ToolBridge]), and a plain answer
 * comes back as [QwenStep.Answer] unchanged. Nothing here runs a tool itself.
 */
class QwenToolChat(
    private val generate: (String) -> String,
    private val system: String? = null,
    private val tools: List<QwenTool> = emptyList(),
    private val thinking: Boolean = false,
    /** How many turns of history to keep in the prompt. Tool results are short; answers are not. */
    private val maxTurns: Int = 12
) {
    private val turns = ArrayList<QwenTurn>()

    /** The exact text this chat would send for [userText]. Exposed so a test can read it, not guess. */
    fun promptFor(userText: String): String =
        QwenToolPrompt.build(system, turns + QwenTurn.User(userText), tools, thinking)

    fun ask(userText: String): QwenStep {
        turns.add(QwenTurn.User(userText))
        return next()
    }

    /**
     * Ask again over the turns already in the conversation, without adding a user message: this is
     * the step after a tool result, where the `<tool_response>` turn is the last thing the model sees.
     */
    fun next(): QwenStep {
        val prompt = QwenToolPrompt.build(system, turns, tools, thinking)
        val reply = try {
            generate(prompt)
        } catch (t: Throwable) {
            return QwenStep.Failed("engine: " + (t.message ?: t.javaClass.simpleName))
        }
        return when (val parsed = QwenToolCallParser.parse(reply)) {
            is QwenReply.Text -> {
                turns.add(QwenTurn.Assistant(parsed.text))
                trim()
                QwenStep.Answer(parsed.text)
            }
            is QwenReply.Calls -> {
                turns.add(QwenTurn.Assistant(parsed.textBefore, parsed.calls))
                trim()
                QwenStep.ToolCalls(parsed.calls, parsed.textBefore)
            }
            is QwenReply.Malformed -> QwenStep.Failed("malformed tool call: " + parsed.reason)
        }
    }

    /** Feed a tool result back so the next [ask] sees it in the `<tool_response>` turn. */
    fun toolResult(name: String, content: String) {
        turns.add(QwenTurn.Tool(name, content))
        trim()
    }

    fun history(): List<QwenTurn> = turns.toList()

    private fun trim() {
        while (turns.size > maxTurns) turns.removeAt(0)
    }
}

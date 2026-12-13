package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.ActionLog
import com.builder.htmlapp.engine.ModelClient
import com.builder.htmlapp.engine.ToolLoop
import com.builder.htmlapp.engine.ToolSkill

/**
 * One local conversation: stores each turn in [LocalMemory], restores the last 12 messages as context
 * and asks the local model. Used by the developer screen. Does not touch the main chat.
 *
 * With [tools] it runs the same [ToolLoop] the phone agent uses, in discovery mode: the prompt carries
 * `find_tools` + `call_tool` only (the window is 1024 tokens), and the loop's guards apply (5 calls a
 * turn, two failures turn the tools off, a result is cut at 2048 chars, a tool has 10 seconds).
 * With no tools it is the plain conversation it always was.
 */
class LocalChat(
    private val brain: LocalBrainManager,
    private val memory: LocalMemory,
    private val convId: String,
    private val system: String = DEFAULT_SYSTEM,
    private val tools: List<ToolSkill> = emptyList(),
    /* الكشف شغال افتراضي في الدماغ المحلي: ١٠/٢٠ مقابل ٥/٢٠ للكتالوج الكامل، وأسرع ٧×.
       الشات (Gemini) لسه مقفول لحد ما يتقاس. */
    private val discovery: Boolean = true,
    private val approve: (String) -> Boolean = { false },
    private val log: ActionLog = ActionLog(null)
) {
    companion object {
        const val DEFAULT_SYSTEM = "You are Nova's small on-device assistant. Answer briefly. You cannot use tools or the internet."
    }

    /** آخر نتيجة من الموديل، عشان مقاييس الرد تفضل هي هي بعد ما الحلقة تلف. */
    private var lastGen: GenResult? = null

    private inner class BrainClient(private val onChunk: (String) -> Unit) : ModelClient {
        override fun decide(system: String, user: String): String {
            val r = brain.generate(system, user, onChunk)
            lastGen = r
            return if (r is GenResult.Ok) r.text else ""
        }
    }

    fun send(userText: String, onChunk: (String) -> Unit = {}): GenResult {
        val history = memory.context(convId)
        val prompt = buildPrompt(history, userText)
        memory.add(convId, "user", userText)
        if (tools.isEmpty()) {
            val r = brain.generate(system, prompt, onChunk)
            if (r is GenResult.Ok) memory.add(convId, "assistant", r.text)
            return r
        }
        val client = BrainClient(onChunk)
        val text = ToolLoop(
            client, tools, approve, log,
            maxSteps = 4, discovery = discovery
        ).run(prompt)
        val g = lastGen
        return when (g) {
            is GenResult.Ok -> {
                memory.add(convId, "assistant", text)
                GenResult.Ok(text, g.metrics)
            }
            is GenResult.Failed -> g
            null -> GenResult.Failed("النموذج مردّش", FailureKind.ENGINE)
        }
    }

    fun buildPrompt(history: List<StoredMessage>, userText: String): String = buildString {
        if (history.isNotEmpty()) {
            append("Conversation so far:\n")
            for (m in history) append(if (m.role == "user") "User: " else "Assistant: ").append(m.content).append('\n')
            append("\nNew message from the user:\n")
        }
        append(userText)
    }
}

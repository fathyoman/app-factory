package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.Action
import com.builder.htmlapp.engine.ActionGate
import com.builder.htmlapp.engine.GateVerdict
import com.builder.htmlapp.engine.ProductionActionGate
import org.json.JSONObject

/** A validated tool request. Only built by [ToolProtocol.parse]. */
data class ToolRequest(val tool: String, val arg: String?)

sealed class ParseResult {
    data class Valid(val request: ToolRequest) : ParseResult()
    data class Invalid(val reason: String) : ParseResult()
}

sealed class ToolOutcome {
    data class Executed(val request: ToolRequest, val success: Boolean) : ToolOutcome()
    data class Refused(val reason: String) : ToolOutcome()
}

/**
 * Structured tool requests from the local model. Gemma 3 1B has no native tool calling, so the model is
 * asked to answer with one JSON object: {"tool":"open_app","arg":"calculator"}. The reply is parsed and
 * validated here, then checked by the existing ProductionActionGate (RiskGate + AppPolicy + ApprovalGate)
 * before the existing executor runs. Nothing outside [ALLOWED] can run. This layer adds no new tools.
 */
object ToolProtocol {
    /** tool name -> existing Action type it maps to, and whether it needs an argument. */
    val ALLOWED: Map<String, Pair<String, Boolean>> = mapOf(
        "open_app" to ("open_app" to true),
        "home" to ("home" to false),
        "back" to ("back" to false),
        "scroll" to ("scroll" to false)
    )
    const val MAX_ARG = 80
    private val forbiddenChars = Regex("[;&|`$<>\\\\\\n\\r]")
    private val forbiddenWords = listOf(
        "rm ", "sudo", "chmod", "su ", "sh -c", "bash", "/system", "/data", "wget", "curl",
        "delete", "remove", "uninstall", "send", "sms", "whatsapp", "share", "pay", "transfer",
        "احذف", "امسح", "ابعت", "ارسل", "أرسل", "ادفع", "حول"
    )

    const val PROMPT_HINT =
        "If you need a device action, reply with ONLY one JSON object like {\"tool\":\"open_app\",\"arg\":\"calculator\"}. " +
            "Allowed tools: open_app (needs arg), home, back, scroll. Otherwise reply in plain text."

    fun parse(reply: String): ParseResult {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return ParseResult.Invalid("no JSON object")
        val json = try { JSONObject(reply.substring(start, end + 1)) } catch (e: Exception) {
            return ParseResult.Invalid("not valid JSON")
        }
        val keys = json.keys().asSequence().toSet()
        if (!setOf("tool", "arg").containsAll(keys) || "tool" !in keys) return ParseResult.Invalid("unexpected fields")
        val tool = (json.opt("tool") as? String)?.trim() ?: return ParseResult.Invalid("tool must be a string")
        val argRaw = json.opt("arg")
        val arg: String? = when {
            argRaw == null || argRaw == JSONObject.NULL -> null
            argRaw is String -> argRaw.trim()
            else -> return ParseResult.Invalid("arg must be a string")
        }
        return validate(tool, arg)
    }

    /** The same checks for a tool call that arrived in another shape (Qwen's `<tool_call>` blocks). */
    fun validate(tool: String, arg: String?): ParseResult {
        val spec = ALLOWED[tool] ?: return ParseResult.Invalid("tool not allowed")
        if (spec.second && arg.isNullOrEmpty()) return ParseResult.Invalid("arg required")
        if (!spec.second && !arg.isNullOrEmpty()) return ParseResult.Invalid("arg not allowed")
        if (arg != null) {
            if (arg.length > MAX_ARG) return ParseResult.Invalid("arg too long")
            if (forbiddenChars.containsMatchIn(arg)) return ParseResult.Invalid("arg has forbidden characters")
            val low = arg.lowercase()
            if (forbiddenWords.any { low.contains(it) }) return ParseResult.Invalid("arg has a forbidden word")
        }
        return ParseResult.Valid(ToolRequest(tool, arg))
    }
}

/**
 * Connection layer only. [execute] is the app's existing action executor (the same one AgentLoop uses).
 * [gate] defaults to the production gate. ASK is treated as refused unless [confirm] approves it.
 */
class ToolBridge(
    private val execute: (Action) -> Boolean,
    private val gate: ActionGate = ProductionActionGate(),
    private val confirm: (String) -> Boolean = { false }
) {
    fun run(modelReply: String): ToolOutcome {
        val parsed = ToolProtocol.parse(modelReply)
        if (parsed is ParseResult.Invalid) return ToolOutcome.Refused("invalid tool request: ${parsed.reason}")
        return run((parsed as ParseResult.Valid).request)
    }

    /**
     * The Qwen path: the reply carries `<tool_call>` blocks instead of one JSON object. Same
     * validation, same gate, same executor; the first call in the reply is the one that runs.
     */
    fun runQwen(modelReply: String): ToolOutcome {
        val parsed = QwenToolCallParser.parse(modelReply)
        if (parsed is QwenReply.Malformed) return ToolOutcome.Refused("malformed tool call: ${parsed.reason}")
        if (parsed !is QwenReply.Calls) return ToolOutcome.Refused("no tool call in reply")
        val call = parsed.calls.firstOrNull() ?: return ToolOutcome.Refused("no tool call in reply")
        val arg = call.arguments["arg"] ?: call.arguments.values.firstOrNull()
        return when (val v = ToolProtocol.validate(call.name, arg)) {
            is ParseResult.Invalid -> ToolOutcome.Refused("invalid tool request: ${v.reason}")
            is ParseResult.Valid -> run(v.request)
        }
    }

    private fun run(req: ToolRequest): ToolOutcome {
        val type = ToolProtocol.ALLOWED.getValue(req.tool).first
        val description = listOfNotNull(type, req.arg).joinToString(" ")
        when (gate.check(description)) {
            GateVerdict.REFUSE -> return ToolOutcome.Refused("blocked by RiskGate")
            GateVerdict.ASK -> if (!confirm(description)) return ToolOutcome.Refused("needs approval, not given")
            GateVerdict.ALLOW -> {}
        }
        val ok = try { execute(Action(type, null, req.arg, null)) } catch (e: Exception) { false }
        return ToolOutcome.Executed(req, ok)
    }
}

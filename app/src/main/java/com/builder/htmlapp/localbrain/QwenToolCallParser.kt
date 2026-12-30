package com.builder.htmlapp.localbrain

/** One tool request the model asked for: a tool name and its named arguments. */
data class QwenToolCall(val name: String, val arguments: Map<String, String> = emptyMap()) {
    fun arg(key: String): String? = arguments[key]
}

/** What a model reply turned out to be. */
sealed class QwenReply {
    /** A normal answer: no tool call anywhere in it. */
    data class Text(val text: String) : QwenReply()
    /** One or more tool calls, with whatever the model said before them. */
    data class Calls(val textBefore: String, val calls: List<QwenToolCall>) : QwenReply()
    /** A tool-call block that opened and never closed, or had no function name. */
    data class Malformed(val reason: String, val raw: String) : QwenReply()
}

/**
 * Reads tool calls out of a Qwen reply.
 *
 * The Qwen3.5 template asks for:
 *
 *   <tool_call<
 *   <function=open_app>
 *   <parameter=arg>
 *   calculator
 *   </parameter>
 *   </function>
 *   </tool_call>
 *
 * The open tag really does carry a trailing `<` in the official template, so both `<tool_call<` and
 * `<tool_call>` are accepted, and the body may also be the older Hermes JSON object
 * (`{"name":"open_app","arguments":{"arg":"calculator"}}`, what Qwen2.5 and llama.cpp's native Qwen
 * handler emit) or this app's own `{"tool":"open_app","arg":"calculator"}`. A reply with no
 * `<tool_call` in it is returned untouched as [QwenReply.Text], which is the case that must never be
 * mistaken for a tool request.
 */
object QwenToolCallParser {
    private const val OPEN = "<tool_call"
    private const val CLOSE = "</tool_call>"

    fun parse(reply: String): QwenReply {
        val first = reply.indexOf(OPEN)
        if (first < 0) return QwenReply.Text(reply.trim())

        val calls = ArrayList<QwenToolCall>()
        var from = first
        while (true) {
            val open = reply.indexOf(OPEN, from)
            if (open < 0) break
            val close = reply.indexOf(CLOSE, open)
            if (close < 0) return QwenReply.Malformed("tool_call block never closed", reply)
            val body = reply.substring(open + OPEN.length, close)
            val call = parseBody(body)
                ?: return QwenReply.Malformed("tool_call without a function name", reply)
            calls.add(call)
            from = close + CLOSE.length
        }
        if (calls.isEmpty()) return QwenReply.Text(reply.trim())
        return QwenReply.Calls(reply.substring(0, first).trim(), calls)
    }

    /** Body of one `<tool_call ...>` block: Hermes JSON, or the `<function=`/`<parameter=` shape. */
    private fun parseBody(raw: String): QwenToolCall? {
        /* Right after "<tool_call" the text starts with ">" (or "<" on the older tag), then the body. */
        var body = raw.trim()
        if (body.startsWith(">") || body.startsWith("<")) body = body.substring(1).trim()
        if (body.startsWith("{")) return fromJson(body)
        return fromXml(body)
    }

    private fun fromXml(body: String): QwenToolCall? {
        val fAt = body.indexOf("<function=")
        if (fAt < 0) return null
        val nameEnd = body.indexOf('>', fAt)
        if (nameEnd < 0) return null
        val name = body.substring(fAt + "<function=".length, nameEnd).trim()
        if (name.isEmpty()) return null
        val args = LinkedHashMap<String, String>()
        var i = nameEnd + 1
        while (true) {
            val pAt = body.indexOf("<parameter=", i)
            if (pAt < 0) break
            val pEnd = body.indexOf('>', pAt)
            if (pEnd < 0) break
            val key = body.substring(pAt + "<parameter=".length, pEnd).trim()
            val vEnd = body.indexOf("</parameter>", pEnd)
            if (vEnd < 0) break
            args[key] = body.substring(pEnd + 1, vEnd).trim()
            i = vEnd + "</parameter>".length
        }
        return QwenToolCall(name, args)
    }

    private fun fromJson(body: String): QwenToolCall? {
        val obj = runCatching { MiniJson.parseObject(body) }.getOrNull() ?: return null
        val name = (obj["name"] as? String)?.trim()?.ifEmpty { null }
            ?: (obj["tool"] as? String)?.trim()?.ifEmpty { null }
            ?: return null
        val args = LinkedHashMap<String, String>()
        when (val a = obj["arguments"] ?: obj["arg"]) {
            null -> {}
            is Map<*, *> -> for ((k, v) in a) args[k.toString()] = MiniJson.text(v)
            is String -> {
                val inner = runCatching { MiniJson.parseObject(a) }.getOrNull()
                if (inner != null) for ((k, v) in inner) args[k] = MiniJson.text(v) else args["arg"] = a
            }
            else -> args["arg"] = MiniJson.text(a)
        }
        return QwenToolCall(name, args)
    }
}

/**
 * The smallest JSON reader that covers a tool-call body: objects, arrays, strings, numbers, booleans
 * and null. Android's `org.json` is stubbed out in plain JVM unit tests, so the parser carries its own
 * and stays testable without a device.
 */
internal object MiniJson {
    fun parseObject(s: String): Map<String, Any?>? {
        val p = Cursor(s)
        p.skipWs()
        val v = p.value() ?: return null
        p.skipWs()
        if (!p.done()) return null
        @Suppress("UNCHECKED_CAST")
        return v as? Map<String, Any?>
    }

    /** A JSON-ish value back as text: strings as-is, everything else as compact JSON. */
    fun text(v: Any?): String = when (v) {
        null -> ""
        is String -> v
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { QwenTool.quote(it.key.toString()) + ":" + json(it.value) }
        is List<*> -> v.joinToString(",", "[", "]") { json(it) }
        else -> v.toString()
    }

    private fun json(v: Any?): String = when (v) {
        null -> "null"
        is String -> QwenTool.quote(v)
        is Map<*, *>, is List<*> -> text(v)
        else -> v.toString()
    }

    private class Cursor(val s: String) {
        var i = 0
        fun done() = i >= s.length
        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            skipWs()
            if (done()) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> if (s.startsWith("true", i)) { i += 4; true } else null
                'f' -> if (s.startsWith("false", i)) { i += 5; false } else null
                'n' -> if (s.startsWith("null", i)) { i += 4; null } else null
                else -> num()
            }
        }
        private fun obj(): Map<String, Any?>? {
            val m = LinkedHashMap<String, Any?>()
            i++ // {
            skipWs()
            if (!done() && s[i] == '}') { i++; return m }
            while (i < s.length) {
                skipWs()
                val k = str() ?: return null
                skipWs()
                if (done() || s[i] != ':') return null
                i++
                m[k] = value()
                skipWs()
                if (done()) return null
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> return null
                }
            }
            return null
        }
        private fun arr(): List<Any?>? {
            val l = ArrayList<Any?>()
            i++ // [
            skipWs()
            if (!done() && s[i] == ']') { i++; return l }
            while (i < s.length) {
                l.add(value())
                skipWs()
                if (done()) return null
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> return null
                }
            }
            return null
        }
        private fun str(): String? {
            if (done() || s[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '"' -> { i++; return sb.toString() }
                    c == '\\' && i + 1 < s.length -> {
                        i++
                        when (s[i]) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'u' -> {
                                if (i + 4 >= s.length) return null
                                val hex = s.substring(i + 1, i + 5).toIntOrNull(16) ?: return null
                                sb.append(hex.toChar())
                                i += 4
                            }
                            else -> sb.append(s[i])
                        }
                        i++
                    }
                    else -> { sb.append(c); i++ }
                }
            }
            return null
        }
        private fun num(): Any? {
            val start = i
            if (!done() && (s[i] == '-' || s[i] == '+')) i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            if (i == start) return null
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: return null
        }
    }
}

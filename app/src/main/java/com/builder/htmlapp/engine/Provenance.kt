package com.builder.htmlapp.engine

/**
 * Where a value came from.
 *
 * The gate so far answers "is this kind of action allowed on this resource". It does not ask who put
 * the value there, so a recipient, a link or a number that the model read off a page is treated
 * exactly like one the person typed. That is the gap this closes: an argument that names where an
 * action goes has to have been said by the person in their own request, or the loop asks first.
 *
 * Two rules, both from Ultra-Agent's `gate/Origins.kt` and `gate/Contracts.kt` (AGPL-3.0-only, read as
 * a description; nothing copied):
 *
 *  - **whole words, in order**: the value's words have to appear in the request as words, in the same
 *    order. "احمد علي" traces to "ابعت لأحمد علي"; "احمد" alone does not trace to "ابعت لمحمد".
 *  - **a number has to be named as an id**: "13" is not traceable just because the request says 13
 *    somewhere ("الساعة 3" is not a file number). It traces when it is named as what it is: "ملف 13",
 *    "رقم الطلب 4417", "file 13", "order 13". A long number is the exception, because a phone number
 *    written out in full is its own identification.
 *
 * A link is compared by its host: a page the person named is a page, whatever path the model opens on
 * it. Anything else - a link that came out of a tool result, a screen, or the model's own memory - is
 * not something the person asked for, and the loop asks before using it.
 */
object Provenance {

    /**
     * Argument names that say where an action goes. These are the ones a value has to be traceable
     * for; a body, a subject or a query is content, not a destination.
     */
    val destinations = setOf(
        "target", "to", "recipient", "recipients", "phone", "number", "email", "url", "link",
        "domain", "address", "cc", "bcc", "host", "endpoint"
    )

    /** Words that name a number as an id rather than as a count, a time or an amount. */
    private val idWords = setOf(
        "رقم", "ارقم", "ملف", "طلب", "طلبية", "حساب", "مسلسل", "كود", "معرف", "ايدي", "فاتورة",
        "id", "no", "number", "num", "file", "order", "item", "account", "ref", "reference", "ticket"
    )

    /** Arabic clitics that can sit in front of a name without changing which name it is. */
    private val clitics = listOf("ال", "لل", "بال", "كال", "فال", "وال", "و", "ف", "ب", "ل", "ك")

    /** English endings that leave the word the same word: "Ahmeds", "orders". */
    private val inflections = listOf("s", "es")

    /** Digits are the only thing this rule is about; a short number needs an id word beside it. */
    private const val LONG_NUMBER = 7

    /** True when [value] was said in [request]. */
    fun tracesToRequest(value: String, request: String): Boolean {
        val v = IntentRouter.normalize(value)
        val r = IntentRouter.normalize(request)
        if (v.isBlank() || r.isBlank()) return false
        val requestTokens = tokensOf(r)
        val host = hostOf(v)
        if (host != null) {
            val hostTokens = tokensOf(host)
            return hostTokens.isNotEmpty() && requestTokens.containsAll(hostTokens)
        }
        val valueTokens = tokensOf(v)
        if (valueTokens.isEmpty()) return false
        if (valueTokens.all { it.all { c -> c.isDigit() } }) return numericNamed(value, request)
        /* Whole words, in order, anywhere in the request. */
        var at = 0
        for (token in requestTokens) {
            if (at < valueTokens.size && sameWord(token, valueTokens[at])) at++
        }
        return at == valueTokens.size
    }

    /**
     * A number traces when the request names it as what it is: "ملف 13", "order 4417". A phone number
     * written out in full identifies itself, so it only has to be in the request at all.
     */
    fun numericNamed(value: String, request: String): Boolean {
        val digits = digitsOf(IntentRouter.normalize(value))
        if (digits.isEmpty()) return false
        val requestTokens = tokensOf(IntentRouter.normalize(request))
        for (i in requestTokens.indices) {
            if (requestTokens[i] != digits) continue
            if (digits.length >= LONG_NUMBER) return true
            val before = requestTokens.getOrNull(i - 1)
            val after = requestTokens.getOrNull(i + 1)
            if (isIdWord(before) || isIdWord(after)) return true
        }
        return false
    }

    /** "الملف" is the same word as "ملف" for this purpose. */
    private fun isIdWord(token: String?): Boolean {
        if (token == null) return false
        if (token in idWords) return true
        return token.removePrefix("لل").removePrefix("ال") in idWords
    }

    /** The watched arguments whose values are not traceable to [request], as (name, value) pairs. */
    fun untraced(request: String, args: Map<String, String>): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(2)
        for ((name, value) in args) {
            if (name.lowercase() !in destinations) continue
            if (value.isBlank()) continue
            if (tracesToRequest(value, request)) continue
            out.add(name to value)
        }
        return out
    }

    /** What the person is told, in one line, about a value that did not come from them. */
    fun why(untraced: List<Pair<String, String>>): String =
        untraced.joinToString("\n") { (name, value) ->
            "«" + clip(value) + "» ($name) مش من كلامك، جاي من الشاشة أو من نتيجة أداة."
        }

    private fun clip(s: String): String = if (s.length <= 120) s else s.substring(0, 120) + "…"

    /**
     * The same word on both sides. Arabic glues its prepositions to the front, so "احمد" in the
     * request is often written "لأحمد"; the clitic is not a different name.
     */
    private fun sameWord(token: String, word: String): Boolean {
        if (token == word) return true
        if (word.all { it.code < 128 }) {
            if (!token.startsWith(word)) return false
            return token.removePrefix(word) in inflections
        }
        return clitics.any { token.startsWith(it + word) }
    }

    /** Letters and digits only, so punctuation cannot join two words into one. */
    private fun tokensOf(norm: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(norm).map { it.value }.toList()

    private fun digitsOf(norm: String): String {
        val sb = StringBuilder()
        for (c in norm) if (c.isDigit()) sb.append(c)
        return sb.toString()
    }

    /** The host of a link, or null when the value is not a link. */
    private fun hostOf(norm: String): String? {
        val cut = norm.indexOf("://")
        val afterScheme = if (cut >= 0) norm.substring(cut + 3) else norm
        val looksLikeLink = cut >= 0 || (afterScheme.contains('.') && afterScheme.contains('/'))
        if (!looksLikeLink) return null
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.ifBlank { null }
    }
}

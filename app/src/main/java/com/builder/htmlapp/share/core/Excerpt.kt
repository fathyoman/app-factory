package com.builder.htmlapp.share.core

/**
 * Cuts a short readable excerpt out of the screen dump: the text around the link,
 * without Facebook's buttons, counters and the URL itself.
 */
object Excerpt {
    const val DEFAULT_MAX = 240

    private val chrome = setOf(
        "like", "comment", "share", "send", "follow", "following", "see more", "see less",
        "write a comment", "view more comments", "most relevant", "all reactions", "reply",
        "public", "sponsored", "suggested for you", "facebook", "more",
        "\u0623\u0639\u062c\u0628\u0646\u064a", "\u062a\u0639\u0644\u064a\u0642", "\u0645\u0634\u0627\u0631\u0643\u0629",
        "\u0625\u0631\u0633\u0627\u0644", "\u0645\u062a\u0627\u0628\u0639\u0629", "\u0623\u062a\u0627\u0628\u0639",
        "\u0634\u0627\u0647\u062f \u0627\u0644\u0645\u0632\u064a\u062f", "\u0639\u0631\u0636 \u0627\u0644\u0645\u0632\u064a\u062f",
        "\u0627\u0643\u062a\u0628 \u062a\u0639\u0644\u064a\u0642\u0627", "\u0627\u0643\u062a\u0628 \u062a\u0639\u0644\u064a\u0642\u0627\u064b",
        "\u0643\u0644 \u0627\u0644\u062a\u0639\u0644\u064a\u0642\u0627\u062a", "\u0627\u0644\u0623\u0643\u062b\u0631 \u0635\u0644\u0629",
        "\u0631\u062f", "\u062d\u0641\u0638", "\u0627\u0644\u0645\u0632\u064a\u062f", "\u062a\u0631\u062c\u0645\u0629",
        "\u0639\u0631\u0636 \u0627\u0644\u062a\u0631\u062c\u0645\u0629"
    )

    private val counterRe = Regex(
        "(?i)^[\\d.,]+\\s*([km]|\u0623\u0644\u0641|\u0645\u0644\u064a\u0648\u0646)?\\s*" +
            "(likes?|comments?|shares?|reactions?|\u062a\u0639\u0644\u064a\u0642|\u062a\u0639\u0644\u064a\u0642\u0627\u062a|" +
            "\u0625\u0639\u062c\u0627\u0628|\u0627\u0639\u062c\u0627\u0628|\u0645\u0634\u0627\u0631\u0643\u0629|\u0645\u0634\u0627\u0631\u0643\u0627\u062a)$"
    )

    private val urlRe = Regex("(?i)(?:https?://|www\\.)\\S+")

    /**
     * Text of the nodes within [before] lines above the link and [after] below it,
     * cleaned and cut at a word boundary near [maxChars]. Empty when nothing usable.
     */
    fun build(
        nodes: List<CapturedNode>,
        linkNodeIndex: Int,
        maxChars: Int = DEFAULT_MAX,
        before: Int = 6,
        after: Int = 3
    ): String {
        if (nodes.isEmpty()) return ""
        val from = (linkNodeIndex - before).coerceAtLeast(0)
        val to = (linkNodeIndex + after).coerceAtMost(nodes.size - 1)
        val parts = ArrayList<String>()
        val seen = HashSet<String>()
        for (i in from..to) {
            val cleaned = tidy(stripUrls(nodes[i].text))
            if (cleaned.length < 2) continue
            if (cleaned.lowercase() in chrome) continue
            if (counterRe.matches(cleaned)) continue
            if (!seen.add(cleaned.lowercase())) continue
            parts.add(cleaned)
        }
        return clip(parts.joinToString(" "), maxChars)
    }

    fun stripUrls(text: String): String = urlRe.replace(text, " ")

    private fun tidy(text: String): String = text.replace('\n', ' ').replace('\t', ' ').trim().replace(Regex("\\s+"), " ")

    /** Cuts at the last space before the limit so a word is never split, then marks the cut. */
    fun clip(text: String, maxChars: Int): String {
        val t = text.trim()
        if (maxChars <= 0) return ""
        if (t.length <= maxChars) return t
        val head = t.substring(0, maxChars - 1)
        val cut = head.lastIndexOf(' ')
        val body = if (cut > maxChars / 3) head.substring(0, cut) else head
        return body.trimEnd() + "\u2026"
    }
}

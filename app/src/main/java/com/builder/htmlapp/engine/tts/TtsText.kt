package com.builder.htmlapp.engine.tts

/**
 * The two text steps every TTS backend needs before it sees a string, in one place.
 *
 * Why here and not inside a backend: the research agent measured both defects on the Egyptian model
 * and they are backend-independent. «الساعة ٧ ونص» came out «الساعة ونص» — the Arabic-Indic digits
 * were dropped silently, while the same number written 7 was spoken. And a whole paragraph in one
 * call drifted by the end, while the same paragraph split into sentences synthesised cleanly
 * (RTF 0.0094).
 *
 * Nothing here touches the voice path that works today: KemeTone's own KemetoneNumbers already maps
 * ٠-٩, and the native layer is left as it is. These are the pieces the new backend will call, with
 * tests that pin the behaviour now so the swap cannot lose it.
 */
object TtsText {

    /** Arabic-Indic ٠-٩ and Persian ۰-۹ to ASCII, so a digit is never silently dropped. */
    fun normalizeDigits(text: String): String {
        if (text.isEmpty()) { return text }
        val out = StringBuilder(text.length)
        for (ch in text) {
            out.append(
                when (ch) {
                    in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
                    in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
                    else -> ch
                }
            )
        }
        return out.toString()
    }

    /**
     * Split text into pieces a voice can take one at a time.
     *
     * Ends a piece at Arabic or Latin sentence punctuation, then falls back to a comma or a space when
     * a piece is still longer than [maxChars]. A single word longer than [maxChars] is returned as its
     * own piece rather than cut: cutting a word produces audio that is not the word.
     */
    fun splitSentences(text: String, maxChars: Int = 180): List<String> {
        val clean = normalizeDigits(text).replace("\r\n", "\n").trim()
        if (clean.isEmpty()) { return emptyList() }
        val want = if (maxChars < 1) 1 else maxChars

        val pieces = ArrayList<String>()
        val buffer = StringBuilder()
        fun flush() {
            val s = buffer.toString().trim()
            buffer.setLength(0)
            if (s.isNotEmpty()) { pieces.add(s) }
        }

        for (ch in clean) {
            buffer.append(ch)
            val sentenceEnd = ch == '.' || ch == '؟' || ch == '!' || ch == '…' || ch == '\n' || ch == '؛'
            if (sentenceEnd) { flush() }
        }
        flush()

        /* A sentence that is still too long is broken at a comma first, then at a space. */
        val out = ArrayList<String>(pieces.size)
        for (p in pieces) {
            if (p.length <= want) { out.add(p); continue }
            var rest = p
            while (rest.length > want) {
                val window = rest.substring(0, want)
                var cut = window.lastIndexOf('،')
                if (cut <= 0) { cut = window.lastIndexOf(' ') }
                if (cut <= 0) { cut = window.lastIndexOf(',') }
                if (cut <= 0) { break }
                out.add(rest.substring(0, cut + 1).trim())
                rest = rest.substring(cut + 1).trim()
            }
            if (rest.isNotEmpty()) { out.add(rest) }
        }
        return out.filter { it.isNotEmpty() }
    }

    /** True when a string has something a voice can say, not only spaces and punctuation. */
    fun speakable(text: String): Boolean = text.any { it.isLetterOrDigit() }
}

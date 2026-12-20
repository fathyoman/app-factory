package com.builder.htmlapp.engine.tts

/**
 * Cleaning what espeak produces into what the model can take, ported from the model's own cleaner.
 *
 * `code/arz_frontend/clean.py` at the pinned commit does this, in this order, and every step is here:
 *  - strip espeak's language-switch markers `(en)` / `(arz)`: they are markup, not phonemes;
 *  - strip the pharyngealization mark, so `sˤ → s` and the emphatic contrast is carried by the backed
 *    vowel that is kept (`صار` → `sɑːr` against `سار` → `saːr`) — lossy on purpose, and the vowels
 *    are why it is safe;
 *  - strip the syllable dot, the combining dental bridge, and espeak's bracket artifacts;
 *  - collapse whitespace;
 *  - fail loud on a digit that survived (espeak is supposed to verbalise them) or on a symbol the
 *    model has no embedding for. Silent garbage is the one outcome that is not allowed.
 *
 * The strict token gate is [TinyVocaTokens]; this only removes what the model never sees.
 */
object TinyVocaClean {

    private val LANG_MARK = Regex("\\((?:en|arz)\\)")

    /** Artifacts remapped away. ʕ and ħ are deliberately absent: they are real phonemes here. */
    private val FIXUPS: Map<Char, String> = mapOf(
        '\u02E4' to "",   // ˤ pharyngealization
        '.' to "",        // syllable-boundary dot
        '\u032A' to "",   // combining bridge below (dental)
        '[' to "", ']' to "", '{' to "", '}' to ""
    )

    private val DIGIT = Regex("[0-9\u0660-\u0669]")

    /**
     * Clean one espeak output. Throws [IllegalArgumentException] when a digit survived or a character
     * is outside the model's table, naming the offender and the input it came from.
     */
    fun clean(ipa: String, source: String = ""): String {
        var s = LANG_MARK.replace(ipa, "")
        val out = StringBuilder(s.length)
        for (ch in s) {
            val fix = FIXUPS[ch]
            if (fix != null) { out.append(fix) } else { out.append(ch) }
        }
        s = out.toString().replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) { return s }
        val digit = DIGIT.find(s)
        if (digit != null) {
            throw IllegalArgumentException("رقم «" + digit.value + "» وصل من غير ما يتنطق" + from(source))
        }
        for (ch in s) {
            if (ch == ' ') { continue }
            val single = ch.toString()
            if (!TinyVocaTokens.isToken(single) && !TinyVocaIds.known(single)) {
                /* A length mark is part of the vowel token beside it, so it is checked there. */
                if (ch != '\u02D0') {
                    throw IllegalArgumentException("الرمز «" + single + "» مش في جدول الموديل" + from(source))
                }
            }
        }
        return s
    }

    private fun from(source: String): String =
        if (source.isEmpty()) "" else " (من «" + source.take(60) + "»)"
}

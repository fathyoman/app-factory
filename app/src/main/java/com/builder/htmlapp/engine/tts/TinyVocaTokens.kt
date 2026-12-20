package com.builder.htmlapp.engine.tts

/**
 * What the Egyptian model accepts as a token, ported from the model's own front end.
 *
 * The vocabulary is small and strict: 25 consonants, 12 vowels (six qualities, short and long), and
 * the two stress marks. Kokoro's wider table lets an English «ɪ ə ʊ ɹ ŋ θ» through, and the model
 * reads those as unknown — so the pipeline gates on this set instead, and so does this port.
 *
 * The rules are the ones in `code/arz_frontend/vocab.py` at the pinned commit:
 *  - a long vowel is `Vː`, and `ː` after a consonant is an error (the front end never emits it);
 *  - a stress mark must come before a vowel of the same word;
 *  - a space is a word boundary and is not a token;
 *  - anything else is an error, not something to pass through quietly.
 *
 * Source: oddadmix/tiny-voca-neural-egyptian-code-switching @ 608ae27657690b44f18559a44f68b743e7c5604e
 */
object TinyVocaTokens {

    val CONSONANTS: List<String> = listOf(
        "b", "t", "d", "k", "ɡ", "q", "ʔ", "f", "v", "p", "s", "z", "ʃ", "ʒ",
        "x", "ɣ", "ħ", "ʕ", "h", "m", "n", "l", "r", "w", "j"
    )

    val VOWELS: List<String> = listOf("a", "aː", "i", "iː", "u", "uː", "e", "eː", "o", "oː", "ɑ", "ɑː")

    val STRESS: List<String> = listOf("ˈ", "ˌ")

    private val vowelChars = setOf('a', 'i', 'u', 'e', 'o', 'ɑ')
    private val stressChars = STRESS.map { it[0] }.toSet()
    private val consonantChars = CONSONANTS.filter { it.length == 1 }.map { it[0] }.toSet()

    /** True when [s] is one whole token the model knows. */
    fun isToken(s: String): Boolean = s in VOWELS || s in CONSONANTS || s in STRESS

    /**
     * Split IPA into the model's tokens, dropping word boundaries. Throws
     * [IllegalArgumentException] on anything the model would read as unknown, with the offending
     * word in the message.
     */
    fun tokens(ipa: String): List<String> {
        val out = ArrayList<String>()
        for (word in ipa.split(" ")) {
            if (word.isEmpty()) { continue }
            var i = 0
            while (i < word.length) {
                val ch = word[i]
                when {
                    ch in stressChars -> {
                        if (i + 1 >= word.length || word[i + 1] !in vowelChars) {
                            throw IllegalArgumentException("علامة نبر مش قبل متحرك في «" + word + "»")
                        }
                        out.add(ch.toString())
                        i++
                    }
                    ch in vowelChars -> {
                        if (i + 1 < word.length && word[i + 1] == 'ː') {
                            out.add("" + ch + "ː")
                            i += 2
                        } else {
                            out.add(ch.toString())
                            i++
                        }
                    }
                    ch in consonantChars -> {
                        if (i + 1 < word.length && word[i + 1] == 'ː') {
                            throw IllegalArgumentException("علامة طول بعد ساكن في «" + word + "»")
                        }
                        out.add(ch.toString())
                        i++
                    }
                    else -> throw IllegalArgumentException("الرمز «" + ch + "» مش توكن في الموديل (في «" + word + "»)")
                }
            }
        }
        return out
    }

    /** The same, but a null instead of a throw, for a caller that wants to try. */
    fun tokensOrNull(ipa: String): List<String>? = try { tokens(ipa) } catch (e: IllegalArgumentException) { null }
}

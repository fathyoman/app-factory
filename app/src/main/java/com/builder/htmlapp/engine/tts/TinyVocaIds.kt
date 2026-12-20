package com.builder.htmlapp.engine.tts

/**
 * Token to id, ported from the model's own text module.
 *
 * `code/tiny_voca/text.py` builds the table as SPECIALS + PUNCTUATION + PHONES, and the id is the
 * index — append-only, because changing the order or removing a symbol invalidates the checkpoint.
 * The lists are reproduced in that order, and the total is 84, which is the `vocab_size` in the
 * model's config.json at the same commit: two independent statements of the same number.
 *
 * The stress marks are not symbols here: the graph takes them as a separate `stress` input (1 for the
 * primary mark, 2 for the secondary), which is why [TinyVocaTokens] returns them and [encode] does not.
 *
 * Source: oddadmix/tiny-voca-neural-egyptian-code-switching @ 608ae27657690b44f18559a44f68b743e7c5604e
 */
object TinyVocaIds {

    const val PAD = 0
    const val BOS = 1
    const val EOS = 2
    const val SP = 3
    const val UNK = 4

    /** Append-only, in the model's order. The index is the id. */
    val SYMBOLS: List<String> = listOf(
        "<pad>", "<bos>", "<eos>", "<sp>", "<unk>", ",", ".",
        "?", "!", ";", ":", "…", "b", "t",
        "d", "k", "ɡ", "q", "ʔ", "f", "v",
        "p", "s", "z", "ʃ", "ʒ", "x", "ɣ",
        "ħ", "ʕ", "h", "m", "n", "l", "r",
        "w", "j", "θ", "ð", "ŋ", "ɹ", "tʃ",
        "dʒ", "ɾ", "a", "aː", "i", "iː", "u",
        "uː", "e", "eː", "o", "oː", "ɑ", "ɑː",
        "ə", "ɐ", "ɚ", "ᵻ", "ɪ", "ɛ", "æ",
        "ʌ", "ɔ", "ɔː", "ʊ", "ɜː", "eɪ", "aɪ",
        "ɔɪ", "oʊ", "aʊ", "iə", "ɑːɹ", "ɔːɹ", "oːɹ",
        "ɪɹ", "ɛɹ", "ʊɹ", "aɪɚ", "aɪə", "əl", "n̩"
    )

    private val ids: Map<String, Int> = SYMBOLS.withIndex().associate { it.value to it.index }

    /** The id of a symbol, or [UNK] when the model has no embedding for it. */
    fun idOf(symbol: String): Int = ids[symbol] ?: UNK

    /** True when the model has a real embedding for this symbol. */
    fun known(symbol: String): Boolean = ids.containsKey(symbol)

    /** The stress value the graph takes for a mark: 1 for the primary mark, 2 for the secondary, 0 for none. */
    fun stressValue(mark: String): Int = when (mark) { "\u02C8" -> 1; "\u02CC" -> 2; else -> 0 }

    /**
     * Encode [tokens] as ids, and the stress array the graph wants beside them. A stress mark sets the
     * stress on the next token, which is how the model reads it; a trailing mark with nothing after it
     * is refused.
     */
    fun encode(tokens: List<String>): Pair<IntArray, IntArray> {
        val idsOut = ArrayList<Int>(tokens.size)
        val stressOut = ArrayList<Int>(tokens.size)
        var pending = 0
        for (t in tokens) {
            val s = stressValue(t)
            if (s != 0) { pending = s; continue }
            if (!known(t)) { throw IllegalArgumentException("الرمز «" + t + "» مش في جدول الموديل") }
            idsOut.add(idOf(t))
            stressOut.add(pending)
            pending = 0
        }
        if (pending != 0) { throw IllegalArgumentException("علامة نبر في الآخر من غير حرف بعدها") }
        return idsOut.toIntArray() to stressOut.toIntArray()
    }
}

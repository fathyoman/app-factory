package com.builder.htmlapp.ocr

import org.json.JSONObject

/**
 * The 642 tokens the recogniser can emit, read from the model's own vocab.json.
 *
 * A token is one Arabic letter plus an optional mark class (bare, fatha, damma, kasra, sukun, the
 * three tanwin, shadda alone and shadda with a vowel), or a single non-Arabic character: digit,
 * Latin letter or punctuation. Id 0 is the CTC blank.
 *
 * The mark classes are the model's own numbering; [mark] turns one back into the combining
 * characters it stands for.
 */
class NanoVocab private constructor(
    private val base: CharArray,
    private val markId: IntArray
) {
    val size: Int get() = base.size

    fun isBlank(id: Int): Boolean = id == 0

    /** The token's letter, or 0 for the blank. */
    fun letter(id: Int): Char = if (id in base.indices) base[id] else ' '

    /** The combining marks that belong after [id]'s letter, empty for a bare letter. */
    fun mark(id: Int): String {
        val m = if (id in markId.indices) markId[id] else 0
        return when (m) {
            1 -> "\u064e"
            2 -> "\u064f"
            3 -> "\u0650"
            4 -> "\u0652"
            5 -> "\u064b"
            6 -> "\u064c"
            7 -> "\u064d"
            8 -> "\u0651"
            9 -> "\u0651\u064e"
            10 -> "\u0651\u064f"
            11 -> "\u0651\u0650"
            12 -> "\u0651\u064b"
            13 -> "\u0651\u064c"
            14 -> "\u0651\u064d"
            else -> ""
        }
    }

    companion object {
        /** Parse the model's vocab.json: {"blank":0,"tokens":["<blank>",["\u0621",0],...]} */
        fun parse(json: String): NanoVocab {
            val tokens = JSONObject(json).getJSONArray("tokens")
            val base = CharArray(tokens.length())
            val marks = IntArray(tokens.length())
            for (i in 0 until tokens.length()) {
                val t = tokens.opt(i)
                when (t) {
                    is org.json.JSONArray -> {
                        base[i] = t.getString(0).firstOrNull() ?: ' '
                        marks[i] = if (t.isNull(1)) 0 else t.getInt(1)
                    }
                    is String -> {
                        // "<blank>" and any single character that needs no mark class.
                        base[i] = if (t == "<blank>") '\u0000' else (t.firstOrNull() ?: ' ')
                        marks[i] = 0
                    }
                    else -> {
                        base[i] = ' '
                        marks[i] = 0
                    }
                }
            }
            return NanoVocab(base, marks)
        }
    }
}

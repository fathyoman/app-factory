package com.builder.htmlapp.ocr

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One line, from a crop of the page to text.
 *
 * The recogniser wants a line 32 pixels high, dark ink on light paper, ink as 1.0, width a multiple
 * of four. It answers one class per frame, left to right across the image, which for Arabic is the
 * reverse of the order the letters are read in, and inside that every run of digits or Latin is
 * reversed again. So decoding is: collapse repeats, drop the blank, reverse the frames, then reverse
 * each run of digits/Latin back the right way.
 *
 * The run rule was checked against the model author's own bidi reconstruction on 30 receipt lines
 * (prices, a date, a percentage, a phone number): the two decodes agreed on all 30. That is why this
 * is the rule here instead of a bidi engine.
 */
object NanoLine {

    const val HEIGHT = 32

    /** A crop prepared for the model: [width] must be a multiple of 4, values are ink in 0..1. */
    class Prepared(val width: Int, val ink: FloatArray)

    /** Resize to [HEIGHT] by bilinear sampling and turn the pixels into ink. */
    fun prepare(crop: GrayPage, height: Int = HEIGHT): Prepared {
        val w = max(8, (crop.width * height.toDouble() / crop.height).roundToInt())
        val width = w + (4 - w % 4) % 4
        val out = FloatArray(height * width)
        for (y in 0 until height) {
            val sy = (y + 0.5) * crop.height / height - 0.5
            val y0 = sy.toInt().coerceIn(0, crop.height - 1)
            val y1 = (y0 + 1).coerceAtMost(crop.height - 1)
            val fy = (sy - y0).coerceIn(0.0, 1.0)
            for (x in 0 until width) {
                val v = if (x < w) {
                    val sx = (x + 0.5) * crop.width / w - 0.5
                    val x0 = sx.toInt().coerceIn(0, crop.width - 1)
                    val x1 = (x0 + 1).coerceAtMost(crop.width - 1)
                    val fx = (sx - x0).coerceIn(0.0, 1.0)
                    val a = crop.at(x0, y0) * (1 - fx) + crop.at(x1, y0) * fx
                    val b = crop.at(x0, y1) * (1 - fx) + crop.at(x1, y1) * fx
                    a * (1 - fy) + b * fy
                } else {
                    255.0 // the padding is paper, so it adds no ink
                }
                out[y * width + x] = ((255.0 - v) / 255.0).toFloat().coerceIn(0f, 1f)
            }
        }
        return Prepared(width, out)
    }

    private fun isLatinOrDigit(c: Char): Boolean =
        (c in '0'..'9') || (c in 'A'..'Z') || (c in 'a'..'z') || (c in '\u0660'..'\u0669')

    private fun isLatinLetter(c: Char): Boolean =
        (c in 'A'..'Z') || (c in 'a'..'z')

    /** A space counts here too: an English line is one run, not one run per word, or the words come
     *  back in the wrong order ("Total 812.00 Sub" for "Sub Total 812.00"). */
    private fun isSeparator(c: Char): Boolean =
        c == ' ' || c == '.' || c == ',' || c == '%' || c == '/' || c == ':' || c == '-' || c == '+' ||
            c == '(' || c == ')' || c == '\u066b' || c == '\u066c'

    /**
     * Frames (one class id per frame, left to right across the image) to text.
     *
     * [frames] may be longer than the line: only [framesUsed] entries belong to it.
     */
    fun decode(frames: IntArray, framesUsed: Int, vocab: NanoVocab): String {
        // 1. CTC: a repeated class is one letter, and the blank separates two of the same letter.
        val seq = ArrayList<Int>()
        var last = 0
        for (i in 0 until framesUsed.coerceAtMost(frames.size)) {
            val id = frames[i]
            if (id != 0 && id != last) seq.add(id)
            last = id
        }
        if (seq.isEmpty()) return ""
        // 2. The frames run across the image; the text runs the other way.
        seq.reverse()
        // 3. Units, so a letter and its mark stay together while runs are reversed.
        val letters = CharArray(seq.size) { vocab.letter(seq[it]) }
        val marks = Array(seq.size) { vocab.mark(seq[it]) }
        // 4. Every run of digits/Latin was reversed by the same flip: put it back.
        val order = IntArray(seq.size) { it }
        var i = 0
        while (i < order.size) {
            if (isLatinOrDigit(letters[i])) {
                var j = i
                while (j + 1 < order.size && (
                    isLatinOrDigit(letters[j + 1]) ||
                        (isSeparator(letters[j + 1]) && j + 2 < order.size && isLatinOrDigit(letters[j + 2]) &&
                            // A space joins two English words; it does not join two numbers, or
                            // "14% 28.70" would come back as one reversed blob.
                            (letters[j + 1] != ' ' || isLatinLetter(letters[j])))
                    )
                ) j++
                var a = i
                var b = j
                while (a < b) {
                    val t = order[a]; order[a] = order[b]; order[b] = t
                    a++; b--
                }
                i = j + 1
            } else {
                i++
            }
        }
        val sb = StringBuilder()
        for (k in order) {
            sb.append(letters[k]).append(marks[k])
        }
        // 5. Canonical order, so a shadda and a vowel compare equal to reference text.
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
    }
}

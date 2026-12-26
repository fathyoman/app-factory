package com.builder.htmlapp.voice

import java.io.ByteArrayOutputStream
import java.util.ArrayDeque

/**
 * آخر ثانية قبل ما الكلام يبدأ.
 *
 * كاشف بداية الكلام بيقرر بعد ما يسمع صوت، والجزء اللي قبله (أول مقطع في «اتصل») بيضيع لو
 * بدأنا التسجيل من لحظة القرار. فبنلف على آخر [maxBytes] بايت طول الوقت، ولما الكلام يبدأ
 * بنلزقهم قدامه. نفس الفكرة موجودة في مشاريع التسجيل المستمر المفتوحة (total_recall بيسميها
 * pre-roll ١.٢ ثانية) لأن من غيرها أول كلمة بتتقطع والمحدّد السمعي بيسمع «صل بماما».
 */
class VoicePreroll(private val maxBytes: Int = 32000) {

    private val chunks = ArrayDeque<ByteArray>()
    private var held = 0

    /** بنحفظ الشانك زي ما هو (مش بننسخه) وبنسقط الأقدم لما نعدّي السقف. */
    fun push(chunk: ByteArray) {
        if (chunk.isEmpty() || maxBytes <= 0) return
        chunks.addLast(chunk)
        held += chunk.size
        while (held > maxBytes && chunks.isNotEmpty()) {
            held -= chunks.removeFirst().size
        }
    }

    /** كل اللي محفوظ، من الأقدم للأحدث، وبعدها بنفضّي. */
    fun flush(): ByteArray {
        val out = ByteArrayOutputStream(held)
        while (chunks.isNotEmpty()) {
            val c = chunks.removeFirst()
            out.write(c, 0, c.size)
        }
        held = 0
        return out.toByteArray()
    }

    fun clear() {
        chunks.clear()
        held = 0
    }

    fun size(): Int = held
}

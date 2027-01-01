package com.builder.htmlapp.nativeui

import java.util.concurrent.atomic.AtomicBoolean

/**
 * بوابة جواب واحد: أول واحد يوصل بيكسب، والباقي بيترمى.
 *
 * ليه: الرد ممكن ييجي من المحرك، أو من حزام المهلة، في نفس اللحظة. من غير البوابة دي الشاشة
 * ممكن تعرض «الرد خد وقت» وتحتها الرد الحقيقي، أو تتنطق مرتين.
 */
class AnswerGate {

    private val done = AtomicBoolean(false)

    /** بيرجّع true لو ده أول جواب (ونفّذ [deliver])، وfalse لو واحد سبقه. */
    fun deliver(deliver: () -> Unit): Boolean {
        if (!done.compareAndSet(false, true)) return false
        deliver()
        return true
    }

    fun isSpent(): Boolean = done.get()
}
